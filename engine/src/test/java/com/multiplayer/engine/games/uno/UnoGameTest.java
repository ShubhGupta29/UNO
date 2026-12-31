package com.multiplayer.engine.games.uno;

import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.uno.UnoMessages.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static com.multiplayer.engine.games.uno.Color.*;
import static com.multiplayer.engine.games.uno.Value.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnoGameTest {
    private static final UnoSettings SETTINGS = new UnoSettings(Duration.ofSeconds(20), Duration.ofSeconds(8));

    private static final class Recorder implements GameContext {
        final List<Record> sent = new ArrayList<>();
        boolean finished;

        @Override public void broadcast(Record message) { sent.add(message); }
        @Override public void send(String playerId, Record message) { }
        @Override public void setTimer(Duration delay) { }
        @Override public String hostId() { return "A"; }
        @Override public void finish() { finished = true; }

        <T> T last(Class<T> type) {
            return sent.stream().filter(type::isInstance).map(type::cast).reduce((a, b) -> b).orElse(null);
        }
    }

    private Recorder out;
    private UnoGame game;
    private int nextId;

    @BeforeEach
    void setUp() {
        nextId = 1000;
    }

    /** A, B, C (and so on) seated; it is A's turn on a red five; everyone holds two blue nines. */
    private void table(int players) {
        table(players, false);
    }

    private void table(int players, boolean positions) {
        out = new Recorder();
        List<String> ids = List.of("A", "B", "C", "D", "E", "F", "G").subList(0, players);
        game = new UnoGame(ids, 500, positions, SETTINGS, new Random(1), out);
        game.start();
        game.seats.forEach(s -> {
            s.hand.clear();
            s.hand.add(card(BLUE, NINE));
            s.hand.add(card(BLUE, NINE));
        });
        game.discardPile.clear();
        game.discardPile.push(card(RED, FIVE));
        game.color = RED;
        game.current = 0;
        game.direction = 1;
        game.phase = Phase.PLAY;
        out.sent.clear();
    }

    private Card card(Color color, Value value) {
        return new Card(nextId++, color, value);
    }

    private Card give(String id, Color color, Value value) {
        Card card = card(color, value);
        hand(id).add(card);
        return card;
    }

    private List<Card> hand(String id) {
        return game.seats.stream().filter(s -> s.id.equals(id)).findFirst().orElseThrow().hand;
    }

    private void play(String id, Card card, Color chosen, boolean uno) {
        game.onAction(id, new PlayCard(card.id(), chosen, uno));
    }

    private void assertTurn(String id, Phase phase) {
        assertThat(game.seats.get(game.current).id).isEqualTo(id);
        assertThat(game.phase).isEqualTo(phase);
    }

    private void assertRefused(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(GameException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    /** Leaves the player only this card, and plays it. */
    private void playLast(String id, Color color, Value value) {
        hand(id).clear();
        play(id, give(id, color, value), BLUE, false);
    }

    @Test
    void playGoesOnUntilEveryoneHasAPlace() {
        table(4, true);
        playLast("A", RED, SEVEN);
        assertThat(out.last(PlayerFinished.class)).isEqualTo(new PlayerFinished("A", 1));
        assertThat(out.finished).isFalse();
        assertTurn("B", Phase.PLAY);
        assertRefused("NOT_PLAYING", () -> game.onAction("A", new DrawCard()));

        playLast("B", RED, SKIP); // C is skipped even though B is gone
        assertTurn("D", Phase.PLAY);
        playLast("D", RED, SIX);
        assertThat(out.finished).isTrue();
        assertThat(out.last(GameOver.class).places()).containsExactly("A", "B", "D", "C");
        assertThat(out.last(GameOver.class).winnerId()).isEqualTo("A");
    }

    @Test
    void aLastActionCardStillWorksWhenPlayingForPlaces() {
        table(4, true);
        playLast("A", RED, REVERSE);
        assertTurn("D", Phase.PLAY);
        playLast("D", RED, DRAW_TWO);
        assertThat(hand("C")).hasSize(4);
        assertTurn("B", Phase.PLAY);

        table(3, true);
        playLast("A", null, WILD_DRAW_FOUR);
        assertThat(out.last(PlayerFinished.class)).as("not out until the challenge is settled").isNull();
        game.onAction("B", new RespondDrawFour(false));
        assertThat(out.last(PlayerFinished.class).playerId()).isEqualTo("A");
        assertThat(hand("B")).hasSize(6);
        assertTurn("C", Phase.PLAY);
    }

    @Test
    void leavingDoesNotDisturbThePlacesAlreadyWon() {
        table(4, true);
        playLast("A", RED, SEVEN);
        game.onPlayerRemoved("A");
        assertTurn("B", Phase.PLAY);
        game.onPlayerRemoved("B");
        assertTurn("C", Phase.PLAY);
        game.onPlayerRemoved("D");
        assertThat(out.last(GameOver.class).places()).containsExactly("A", "C");
    }

    @Test
    void deckIsTheStandard108() {
        List<Card> deck = Card.deck();
        assertThat(deck).hasSize(108);
        assertThat(deck.stream().map(Card::id).distinct()).hasSize(108);
        assertThat(deck.stream().filter(c -> c.value() == ZERO)).hasSize(4);
        assertThat(deck.stream().filter(c -> c.color() == RED)).hasSize(25);
        assertThat(deck.stream().filter(c -> c.value().isWild())).hasSize(8);
    }

    @Test
    void matchesByColorOrValueAndPassesTheTurn() {
        table(3);
        play("A", give("A", RED, ONE), null, false);
        assertTurn("B", Phase.PLAY);
        play("B", give("B", GREEN, ONE), null, false);
        assertTurn("C", Phase.PLAY);
        assertThat(game.color).isEqualTo(GREEN);
    }

    @Test
    void refusesIllegalPlaysWithoutChangingAnything() {
        table(3);
        Card red = give("B", RED, ONE);
        Card wild = give("A", null, WILD);
        assertRefused("NOT_YOUR_TURN", () -> play("B", red, null, false));
        assertRefused("CARD_NOT_IN_HAND", () -> play("A", red, null, false));
        assertRefused("CARD_NOT_PLAYABLE", () -> play("A", hand("A").getFirst(), null, false));
        assertRefused("COLOR_REQUIRED", () -> play("A", wild, null, false));
        assertRefused("WRONG_PHASE", () -> game.onAction("A", new PassTurn()));
        assertThat(hand("A")).hasSize(3);
        assertTurn("A", Phase.PLAY);
        assertThat(out.sent).isEmpty();
    }

    @Test
    void skipReverseAndDrawTwo() {
        table(4);
        play("A", give("A", RED, SKIP), null, false);
        assertTurn("C", Phase.PLAY);
        play("C", give("C", RED, REVERSE), null, false);
        assertTurn("B", Phase.PLAY);
        play("B", give("B", RED, DRAW_TWO), null, false);
        assertThat(hand("A")).hasSize(4);
        assertTurn("D", Phase.PLAY);
    }

    @Test
    void drawnPlayableCardMayBePlayedOrKept() {
        table(3);
        Card red = card(RED, TWO);
        game.drawPile.push(red);
        game.onAction("A", new DrawCard());
        assertTurn("A", Phase.PLAY_DRAWN);
        Card other = give("A", RED, THREE);
        assertRefused("ONLY_DRAWN_CARD", () -> play("A", other, null, false));
        assertRefused("WRONG_PHASE", () -> game.onAction("A", new DrawCard()));
        game.onAction("A", new PassTurn());
        assertTurn("B", Phase.PLAY);
    }

    @Test
    void drawingNeedsAHandWithoutAMatch() {
        table(3);
        give("A", null, WILD);
        assertThat(game.stateFor("A").canDraw()).as("a wild may be saved").isTrue();
        give("A", RED, ONE);
        assertThat(game.stateFor("A").canDraw()).isFalse();
        assertRefused("MUST_PLAY", () -> game.onAction("A", new DrawCard()));
        game.onTimer();
        assertThat(game.seats.get(game.current).id).as("a timeout still draws").isEqualTo("B");
    }

    @Test
    void drawnUnplayableCardEndsTheTurn() {
        table(3);
        game.drawPile.push(card(GREEN, TWO));
        game.onAction("A", new DrawCard());
        assertTurn("B", Phase.PLAY);
    }

    @Test
    void acceptedDrawFourCostsFourAndTheTurn() {
        table(3);
        play("A", give("A", null, WILD_DRAW_FOUR), GREEN, false);
        assertTurn("B", Phase.RESPOND_DRAW_FOUR);
        game.onAction("B", new RespondDrawFour(false));
        assertThat(hand("B")).hasSize(6);
        assertThat(game.color).isEqualTo(GREEN);
        assertTurn("C", Phase.PLAY);
    }

    @Test
    void challengingALegalDrawFourCostsSix() {
        table(3);
        play("A", give("A", null, WILD_DRAW_FOUR), GREEN, false);
        game.onAction("B", new RespondDrawFour(true));
        assertThat(hand("B")).hasSize(8);
        assertTurn("C", Phase.PLAY);
    }

    @Test
    void challengingABluffPunishesTheBlufferAndKeepsTheTurn() {
        table(3);
        give("A", RED, ONE);
        play("A", give("A", null, WILD_DRAW_FOUR), GREEN, false);
        game.onAction("B", new RespondDrawFour(true));
        assertThat(hand("A")).hasSize(7);
        assertThat(hand("B")).hasSize(2);
        assertTurn("B", Phase.PLAY);
    }

    @Test
    void forgettingUnoCanBeCaughtUntilTheNextPlayerActs() {
        table(3);
        hand("A").removeFirst();
        play("A", give("A", RED, ONE), null, false);
        assertRefused("NOTHING_TO_CATCH", () -> game.onAction("A", new CatchUno("A")));
        game.onAction("C", new CatchUno("A"));
        assertThat(hand("A")).hasSize(3);
        assertRefused("NOTHING_TO_CATCH", () -> game.onAction("B", new CatchUno("A")));

        table(3);
        hand("A").removeFirst();
        play("A", give("A", RED, ONE), null, false);
        play("B", give("B", RED, TWO), null, false);
        assertRefused("NOTHING_TO_CATCH", () -> game.onAction("C", new CatchUno("A")));
    }

    @Test
    void callingUnoWithThePlayOrRightAfterIsSafe() {
        table(3);
        hand("A").removeFirst();
        play("A", give("A", RED, ONE), null, true);
        assertThat(out.last(UnoCalled.class).playerId()).isEqualTo("A");
        assertRefused("NOTHING_TO_CATCH", () -> game.onAction("B", new CatchUno("A")));

        table(3);
        hand("A").removeFirst();
        play("A", give("A", RED, ONE), null, false);
        game.onAction("A", new CallUno());
        assertRefused("NOTHING_TO_CATCH", () -> game.onAction("B", new CatchUno("A")));
    }

    @Test
    void finalDrawTwoIsDrawnBeforeScoring() {
        table(3);
        hand("A").clear();
        game.drawPile.push(card(null, WILD));
        game.drawPile.push(card(RED, SKIP));
        play("A", give("A", RED, DRAW_TWO), null, false);
        RoundOver over = out.last(RoundOver.class);
        assertThat(over.winnerId()).isEqualTo("A");
        assertThat(over.points()).isEqualTo(4 * 9 + 50 + 20);
        assertThat(game.phase).isEqualTo(Phase.ROUND_OVER);
    }

    @Test
    void finalDrawFourWinsOnlyAfterTheResponse() {
        table(3);
        hand("A").clear();
        play("A", give("A", null, WILD_DRAW_FOUR), GREEN, false);
        assertThat(out.last(RoundOver.class)).isNull();
        game.onAction("B", new RespondDrawFour(false));
        assertThat(out.last(RoundOver.class).winnerId()).isEqualTo("A");
        assertThat(hand("B")).hasSize(6);
    }

    @Test
    void reachingTheTargetEndsTheMatch() {
        table(3);
        game.seats.getFirst().score = 480;
        hand("A").clear();
        play("A", give("A", RED, ONE), null, false);
        assertThat(out.last(GameOver.class).winnerId()).isEqualTo("A");
        assertThat(out.finished).isTrue();
    }

    @Test
    void openingCardEffects() {
        table(4);
        game.seats.forEach(s -> s.hand.clear());
        // dealer is wherever start() put it; look at who ends up on turn relative to it
        for (Value value : List.of(ONE, SKIP, REVERSE, DRAW_TWO)) {
            game.direction = 1;
            out.sent.clear();
            game.open(card(RED, value));
            int dealer = game.seats.stream().map(s -> s.id).toList().indexOf(out.last(RoundStarted.class).dealerId());
            int steps = switch (value) { case ONE -> 1; case REVERSE -> 0; default -> 2; };
            assertThat(game.current).as(value.name()).isEqualTo((dealer + steps) % 4);
            assertThat(game.direction).isEqualTo(value == REVERSE ? -1 : 1);
        }
        game.direction = 1;
        game.open(card(null, WILD));
        assertThat(game.phase).isEqualTo(Phase.CHOOSE_COLOR);
        game.onAction(game.seats.get(game.current).id, new ChooseColor(BLUE));
        assertThat(game.color).isEqualTo(BLUE);
        assertThat(game.phase).isEqualTo(Phase.PLAY);
    }

    @Test
    void discardPileIsReshuffledWhenTheDrawPileRunsOut() {
        table(3);
        game.drawPile.clear();
        game.discardPile.addLast(card(GREEN, ONE));
        game.discardPile.addLast(card(GREEN, TWO));
        game.onAction("A", new DrawCard());
        assertThat(out.last(DeckReshuffled.class).drawPileCount()).isEqualTo(2);
        assertThat(game.discardPile).hasSize(1);
        assertThat(hand("A")).hasSize(3);
    }

    @Test
    void currentPlayerLeavingPassesTheTurnInEitherDirection() {
        table(4);
        game.current = 1;
        game.onPlayerRemoved("B");
        assertTurn("C", Phase.PLAY);
        table(4);
        game.current = 1;
        game.direction = -1;
        game.onPlayerRemoved("B");
        assertTurn("A", Phase.PLAY);
        table(4);
        game.current = 0;
        game.direction = -1;
        game.onPlayerRemoved("A");
        assertTurn("D", Phase.PLAY);
    }

    @Test
    void lastPlayerStandingWins() {
        table(3);
        game.onPlayerRemoved("A");
        assertThat(out.finished).isFalse();
        game.onPlayerRemoved("C");
        assertThat(out.last(GameOver.class).winnerId()).isEqualTo("B");
    }

    /** Random play, timeouts, catches and departures: no card may ever appear, vanish or duplicate. */
    @ParameterizedTest
    @ValueSource(ints = {3, 4, 5, 6, 7})
    void randomMatchesAlwaysFinishWithAll108CardsAccountedFor(int players) {
        for (int seed = 0; seed < 200; seed++) {
            Random random = new Random(seed * 31L + players);
            Recorder recorder = new Recorder();
            List<String> ids = List.of("A", "B", "C", "D", "E", "F", "G").subList(0, players);
            UnoGame g = new UnoGame(ids, 200, seed % 2 == 1, SETTINGS, random, recorder);
            g.start();
            int steps = 0;
            while (!recorder.finished) {
                assertThat(++steps).as("seed %d stuck", seed).isLessThan(50_000);
                step(g, random);
                Set<Integer> seen = new HashSet<>();
                int total = 0;
                for (UnoGame.Seat s : g.seats) for (Card c : s.hand) { seen.add(c.id()); total++; }
                for (Card c : g.drawPile) { seen.add(c.id()); total++; }
                for (Card c : g.discardPile) { seen.add(c.id()); total++; }
                assertThat(total).as("seed %d", seed).isEqualTo(108);
                assertThat(seen).hasSize(108);
            }
        }
    }

    private void step(UnoGame g, Random random) {
        String id = g.phase == Phase.ROUND_OVER ? null : g.seats.get(g.current).id;
        int roll = random.nextInt(1000);
        if (id == null || roll < 30) {
            g.onTimer();
            return;
        }
        if (roll < 31) {
            g.onPlayerRemoved(g.seats.get(random.nextInt(g.seats.size())).id);
            return;
        }
        UnoState state = g.stateFor(id);
        if (state.unoCatchableId() != null && random.nextBoolean()) {
            String catcher = g.seats.stream().map(s -> s.id).filter(s -> !s.equals(state.unoCatchableId())).findFirst().orElseThrow();
            g.onAction(catcher, new CatchUno(state.unoCatchableId()));
            return;
        }
        Color any = Color.values()[random.nextInt(4)];
        switch (g.phase) {
            case CHOOSE_COLOR -> g.onAction(id, new ChooseColor(any));
            case RESPOND_DRAW_FOUR -> g.onAction(id, new RespondDrawFour(random.nextBoolean()));
            default -> {
                List<Integer> playable = state.playableCardIds();
                if (!playable.isEmpty()) {
                    g.onAction(id, new PlayCard(playable.get(random.nextInt(playable.size())), any, random.nextBoolean()));
                } else {
                    g.onAction(id, new DrawCard());
                }
            }
        }
    }
}
