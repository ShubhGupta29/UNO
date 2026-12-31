package com.multiplayer.engine.games.uno;

import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.uno.UnoMessages.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

/** The official UNO rules, server-authoritative. Runs on the lobby's thread, so it has no locks. */
final class UnoGame implements Game {
    private static final int HAND_SIZE = 7;
    private static final int UNO_PENALTY = 2;

    static final class Seat {
        final String id;
        final List<Card> hand = new ArrayList<>();
        int score;

        Seat(String id) {
            this.id = id;
        }
    }

    private final GameContext context;
    private final UnoSettings settings;
    private final Random random;
    private final int targetScore;
    private final boolean positions;
    /** In a game for places: who is out, first to last. They no longer have a seat. */
    private final List<String> places = new ArrayList<>();

    // Package-private so tests can set up exact situations.
    final List<Seat> seats = new ArrayList<>();
    final Deque<Card> drawPile = new ArrayDeque<>();
    final Deque<Card> discardPile = new ArrayDeque<>();
    Phase phase;
    Color color;
    int current;
    int direction;

    private int round;
    private int dealer;
    private Card drawnCard;
    /** Went down to one card without calling UNO; catchable until the next player acts. */
    private String unoCatchable;
    private String drawFourPlayer;
    private boolean drawFourIllegal;

    UnoGame(List<String> playerIds, int targetScore, boolean positions, UnoSettings settings, Random random, GameContext context) {
        for (String id : playerIds) seats.add(new Seat(id));
        this.targetScore = targetScore;
        this.positions = positions;
        this.settings = settings;
        this.random = random;
        this.context = context;
    }

    // ---- rounds ----

    @Override
    public void start() {
        dealer = random.nextInt(seats.size());
        startRound();
    }

    private void startRound() {
        List<Card> deck = Card.deck();
        // An official game never opens on a Wild Draw Four, so shuffle again if it would.
        int opening = seats.size() * HAND_SIZE;
        do {
            Collections.shuffle(deck, random);
        } while (deck.get(opening).value() == Value.WILD_DRAW_FOUR);

        round++;
        direction = 1;
        drawnCard = null;
        unoCatchable = null;
        drawFourPlayer = null;
        discardPile.clear();
        drawPile.clear();
        for (Seat seat : seats) seat.hand.clear();
        for (int i = 0; i < opening; i++) seats.get((dealer + 1 + i) % seats.size()).hand.add(deck.get(i));
        drawPile.addAll(deck.subList(opening + 1, deck.size()));
        open(deck.get(opening));
    }

    /** Turns up the first card and applies its effect to the first player. */
    void open(Card top) {
        discardPile.push(top);
        color = top.color();
        current = dealer;
        context.broadcast(new RoundStarted(round, positions, seats.get(dealer).id, top, color, direction, perSeat(s -> s.hand.size())));
        for (Seat seat : seats) sendHand(seat, List.of());
        switch (top.value()) {
            case WILD -> {
                advance();
                beginTurn(Phase.CHOOSE_COLOR);
            }
            case REVERSE -> { // the dealer goes first, then play runs the other way
                flipDirection();
                beginTurn(Phase.PLAY);
            }
            case SKIP -> {
                advance();
                skipCurrent();
            }
            case DRAW_TWO -> {
                advance();
                give(seats.get(current), 2, DrawReason.DRAW_TWO);
                skipCurrent();
            }
            default -> nextTurn();
        }
    }

    /** This player has no cards left. Returns true when that ends the round; otherwise the rest play on. */
    private boolean goOut(Seat seat) {
        if (!positions) {
            endRound(seat);
            return true;
        }
        places.add(seat.id);
        context.broadcast(new PlayerFinished(seat.id, places.size()));
        unseat(seat);
        if (seats.size() > 1) return false;
        endGame(seats.getFirst());
        return true;
    }

    /** Takes a seat away without changing whose turn it is, unless it was theirs. */
    private void unseat(Seat seat) {
        int index = seats.indexOf(seat);
        seats.remove(index);
        if (index < current) current--;
        if (index <= dealer) dealer--; // may be -1; the next round adds 1 before using it
    }

    private void endRound(Seat winner) {
        int points = seats.stream().flatMap(s -> s.hand.stream()).mapToInt(c -> c.value().points()).sum();
        winner.score += points;
        unoCatchable = null;
        phase = Phase.ROUND_OVER;
        boolean gameOver = winner.score >= targetScore;
        long nextRoundMs = gameOver ? 0 : settings.nextRoundDelay().toMillis();
        context.broadcast(new RoundOver(winner.id, points, perSeat(s -> s.score),
                perSeat(s -> List.copyOf(s.hand)), nextRoundMs));
        if (gameOver) {
            endGame(winner);
        } else {
            context.setTimer(settings.nextRoundDelay());
        }
    }

    /** winner is the last one left when playing for places, and so comes after everyone who went out. */
    private void endGame(Seat winner) {
        phase = Phase.ROUND_OVER;
        if (positions) places.add(winner.id);
        context.broadcast(new GameOver(positions ? places.getFirst() : winner.id, perSeat(s -> s.score), List.copyOf(places)));
        context.finish();
    }

    // ---- player actions ----

    @Override
    public void onAction(String playerId, Record action) {
        Seat seat = seat(playerId);
        if (seat == null) throw new GameException("NOT_PLAYING", "You are not in this match");
        switch (action) {
            case PlayCard a -> play(seat, a);
            case DrawCard ignored -> {
                requireTurn(seat, Phase.PLAY);
                if (!canDraw(seat)) throw new GameException("MUST_PLAY", "You have a matching card, so you cannot draw");
                draw(seat);
            }
            case PassTurn ignored -> pass(seat);
            case ChooseColor a -> chooseColor(seat, a.color());
            case RespondDrawFour a -> respondDrawFour(seat, a.challenge());
            case CallUno ignored -> callUno(seat);
            case CatchUno a -> catchUno(seat, a.playerId());
            default -> throw new GameException("UNKNOWN_TYPE", "UNO does not know that message");
        }
    }

    private void play(Seat seat, PlayCard action) {
        requireTurn(seat, Phase.PLAY, Phase.PLAY_DRAWN);
        Card card = seat.hand.stream().filter(c -> action.cardId() != null && c.id() == action.cardId()).findFirst()
                .orElseThrow(() -> new GameException("CARD_NOT_IN_HAND", "You do not hold that card"));
        if (phase == Phase.PLAY_DRAWN && card != drawnCard) {
            throw new GameException("ONLY_DRAWN_CARD", "After drawing you may only play the card you drew");
        }
        if (!matches(card)) throw new GameException("CARD_NOT_PLAYABLE", "That card does not match");
        if (card.value().isWild() && action.chosenColor() == null) {
            throw new GameException("COLOR_REQUIRED", "Choose a color for the wild card");
        }

        unoCatchable = null;
        // Legal only without a card of the color in play. Allowed anyway: bluffing is what the challenge is for.
        boolean illegalDrawFour = card.value() == Value.WILD_DRAW_FOUR
                && seat.hand.stream().anyMatch(c -> c.color() == color && c.color() != null);
        seat.hand.remove(card);
        discardPile.push(card);
        color = card.value().isWild() ? action.chosenColor() : card.color();
        context.broadcast(new CardPlayed(seat.id, card, color, seat.hand.size()));
        sendHand(seat, List.of());
        if (seat.hand.size() == 1) {
            if (action.callUno()) context.broadcast(new UnoCalled(seat.id));
            else unoCatchable = seat.id;
        }

        boolean out = seat.hand.isEmpty();
        switch (card.value()) {
            case WILD_DRAW_FOUR -> { // even a final one: a won challenge takes the win back
                drawFourPlayer = seat.id;
                drawFourIllegal = illegalDrawFour;
                advance();
                beginTurn(Phase.RESPOND_DRAW_FOUR);
            }
            case DRAW_TWO -> { // drawn even when it ends the round, so the cards count for points
                advance();
                give(seats.get(current), 2, DrawReason.DRAW_TWO);
                if (!out || !goOut(seat)) skipCurrent();
            }
            case SKIP -> {
                advance();
                if (!out || !goOut(seat)) skipCurrent();
            }
            case REVERSE -> {
                flipDirection();
                advance();
                if (out && goOut(seat)) return;
                if (!out && seats.size() == 2) skipCurrent(); // with two players a Reverse acts as a Skip
                else beginTurn(Phase.PLAY);
            }
            default -> {
                advance();
                if (!out || !goOut(seat)) beginTurn(Phase.PLAY);
            }
        }
    }

    private void draw(Seat seat) {
        unoCatchable = null;
        List<Card> drawn = give(seat, 1, DrawReason.TURN);
        if (!drawn.isEmpty() && matches(drawn.getFirst())) {
            drawnCard = drawn.getFirst();
            beginTurn(Phase.PLAY_DRAWN);
        } else {
            endTurnWithoutPlaying(seat);
        }
    }

    private void pass(Seat seat) {
        requireTurn(seat, Phase.PLAY_DRAWN);
        endTurnWithoutPlaying(seat);
    }

    private void endTurnWithoutPlaying(Seat seat) {
        context.broadcast(new TurnPassed(seat.id));
        nextTurn();
    }

    private void chooseColor(Seat seat, Color chosen) {
        requireTurn(seat, Phase.CHOOSE_COLOR);
        if (chosen == null) throw new GameException("COLOR_REQUIRED", "Choose a color");
        color = chosen;
        context.broadcast(new ColorChosen(seat.id, chosen));
        beginTurn(Phase.PLAY);
    }

    private void respondDrawFour(Seat seat, Boolean challenge) {
        requireTurn(seat, Phase.RESPOND_DRAW_FOUR);
        if (challenge == null) throw new GameException("BAD_MESSAGE", "challenge must be true or false");
        unoCatchable = null;
        Seat offender = seat(drawFourPlayer);
        drawFourPlayer = null;
        if (challenge) context.broadcast(new ChallengeResult(seat.id, offender.id, drawFourIllegal));
        if (challenge && drawFourIllegal) {
            give(offender, 4, DrawReason.CHALLENGE_WON);
            beginTurn(Phase.PLAY);
            return;
        }
        give(seat, challenge ? 6 : 4, challenge ? DrawReason.CHALLENGE_LOST : DrawReason.DRAW_FOUR);
        if (!offender.hand.isEmpty() || !goOut(offender)) skipCurrent();
    }

    private void callUno(Seat seat) {
        if (!seat.id.equals(unoCatchable)) throw new GameException("CANNOT_CALL_UNO", "You have no UNO to call");
        unoCatchable = null;
        context.broadcast(new UnoCalled(seat.id));
    }

    private void catchUno(Seat catcher, String targetId) {
        if (targetId == null || !targetId.equals(unoCatchable) || catcher.id.equals(targetId)) {
            throw new GameException("NOTHING_TO_CATCH", "That player cannot be caught");
        }
        unoCatchable = null;
        context.broadcast(new UnoCaught(targetId, catcher.id));
        give(seat(targetId), UNO_PENALTY, DrawReason.UNO_PENALTY);
    }

    // ---- lobby events ----

    /** Plays the most passive legal move for a player who ran out of time, or starts the next round. */
    @Override
    public void onTimer() {
        if (phase == Phase.ROUND_OVER) {
            dealer = (dealer + 1) % seats.size();
            startRound();
            return;
        }
        Seat seat = seats.get(current);
        switch (phase) {
            case CHOOSE_COLOR -> chooseColor(seat, Color.values()[random.nextInt(Color.values().length)]);
            case PLAY -> {
                draw(seat);
                if (phase == Phase.PLAY_DRAWN && seats.get(current) == seat) pass(seat);
            }
            case PLAY_DRAWN -> pass(seat);
            case RESPOND_DRAW_FOUR -> respondDrawFour(seat, false);
            default -> throw new IllegalStateException("Timer in " + phase);
        }
    }

    @Override
    public void onPlayerRemoved(String playerId) {
        Seat leaver = seat(playerId);
        if (leaver == null) return;
        int index = seats.indexOf(leaver);
        boolean wasCurrent = index == current;
        unseat(leaver);
        leaver.hand.forEach(drawPile::addLast); // back under the draw pile
        if (playerId.equals(unoCatchable)) unoCatchable = null;

        if (seats.size() == 1) {
            endGame(seats.getFirst());
            return;
        }
        if (wasCurrent) current = Math.floorMod(direction == 1 ? index : index - 1, seats.size());
        if (phase == Phase.ROUND_OVER) return;

        if (phase == Phase.RESPOND_DRAW_FOUR && (wasCurrent || playerId.equals(drawFourPlayer))) {
            // Either side leaving cancels the penalty.
            Seat offender = seat(drawFourPlayer);
            drawFourPlayer = null;
            if (offender == null || !offender.hand.isEmpty() || !goOut(offender)) beginTurn(Phase.PLAY);
        } else if (wasCurrent) {
            beginTurn(phase == Phase.CHOOSE_COLOR ? Phase.CHOOSE_COLOR : Phase.PLAY);
        }
    }

    @Override
    public UnoState stateFor(String playerId) {
        Seat seat = seat(playerId);
        boolean theirTurn = seat != null && phase != Phase.ROUND_OVER && seats.get(current) == seat;
        return new UnoState(round, phase, phase == Phase.ROUND_OVER ? null : seats.get(current).id, direction,
                discardPile.peek(), color, drawPile.size(), unoCatchable, targetScore, positions, List.copyOf(places),
                seats.stream().map(s -> new PlayerState(s.id, s.hand.size(), s.score)).toList(),
                seat == null ? List.of() : List.copyOf(seat.hand),
                theirTurn ? playable(seat) : List.of(), theirTurn && canDraw(seat));
    }

    @Override
    public Record computerMove(String playerId) {
        UnoState state = stateFor(playerId);
        return playerId.equals(state.currentPlayerId()) ? UnoComputer.move(playerId, state, random) : null;
    }

    // ---- turn mechanics ----

    private void advance() {
        current = Math.floorMod(current + direction, seats.size());
    }

    private void nextTurn() {
        advance();
        beginTurn(Phase.PLAY);
    }

    private void skipCurrent() {
        context.broadcast(new PlayerSkipped(seats.get(current).id));
        nextTurn();
    }

    private void flipDirection() {
        direction = -direction;
        context.broadcast(new DirectionChanged(direction));
    }

    private void beginTurn(Phase next) {
        phase = next;
        if (next != Phase.PLAY_DRAWN) drawnCard = null;
        Seat seat = seats.get(current);
        context.setTimer(settings.turnTime());
        context.broadcast(new TurnStarted(seat.id, next, settings.turnTime().toMillis()));
        context.send(seat.id, new YourTurn(next, playable(seat), canDraw(seat)));
    }

    private List<Integer> playable(Seat seat) {
        return switch (phase) {
            case PLAY -> seat.hand.stream().filter(this::matches).map(Card::id).toList();
            case PLAY_DRAWN -> List.of(drawnCard.id());
            default -> List.of();
        };
    }

    /** House rule: drawing is only for a player with no matching card. Wilds may be saved, so they do not count. */
    private boolean canDraw(Seat seat) {
        return phase == Phase.PLAY && seat.hand.stream().noneMatch(c -> !c.value().isWild() && matches(c));
    }

    private boolean matches(Card card) {
        return card.value().isWild() || card.color() == color || card.value() == discardPile.element().value();
    }

    /** Deals up to count cards; fewer only when every card is already in players' hands. */
    private List<Card> give(Seat seat, int count, DrawReason reason) {
        List<Card> drawn = new ArrayList<>();
        while (drawn.size() < count) {
            if (drawPile.isEmpty()) reshuffle();
            if (drawPile.isEmpty()) break;
            drawn.add(drawPile.pop());
        }
        seat.hand.addAll(drawn);
        if (seat.id.equals(unoCatchable) && seat.hand.size() > 1) unoCatchable = null;
        context.broadcast(new CardsDrawn(seat.id, drawn.size(), reason, seat.hand.size()));
        sendHand(seat, drawn);
        return drawn;
    }

    private void reshuffle() {
        if (discardPile.size() < 2) return;
        Card top = discardPile.pop();
        List<Card> cards = new ArrayList<>(discardPile);
        Collections.shuffle(cards, random);
        discardPile.clear();
        discardPile.push(top);
        drawPile.addAll(cards);
        context.broadcast(new DeckReshuffled(drawPile.size()));
    }

    private void sendHand(Seat seat, List<Card> drawn) {
        context.send(seat.id, new Hand(List.copyOf(seat.hand), List.copyOf(drawn)));
    }

    private void requireTurn(Seat seat, Phase... allowed) {
        if (phase == Phase.ROUND_OVER || seats.get(current) != seat) {
            throw new GameException("NOT_YOUR_TURN", "It is not your turn");
        }
        if (!List.of(allowed).contains(phase)) {
            throw new GameException("WRONG_PHASE", "You cannot do that now, expected an action for " + phase);
        }
    }

    private Seat seat(String playerId) {
        return seats.stream().filter(s -> s.id.equals(playerId)).findFirst().orElse(null);
    }

    private <T> Map<String, T> perSeat(Function<Seat, T> value) {
        Map<String, T> result = new LinkedHashMap<>();
        for (Seat seat : seats) result.put(seat.id, value.apply(seat));
        return result;
    }
}
