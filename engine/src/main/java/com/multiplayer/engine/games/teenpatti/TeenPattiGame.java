package com.multiplayer.engine.games.teenpatti;

import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.teenpatti.TeenPattiMessages.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Teen Patti with play chips that last for one match. The stake is what a blind player pays;
 * a player who has seen their cards pays double. At a cash table players bet real money between themselves:
 * the game deals, keeps the turns and compares hands, and every amount in it is zero. Runs on the lobby's thread, so it has no locks.
 */
final class TeenPattiGame implements Game {
    static final int STARTING_CHIPS = 1000;
    static final int BOOT = 10;
    static final int POT_LIMIT = 2000;
    private static final int HAND_SIZE = 3;
    /** A cash table where nobody deals for this long is over. */
    private static final Duration CASH_IDLE = Duration.ofMinutes(10);

    static final class Seat {
        final String id;
        int chips;
        int bet;
        int handsWon;
        Status status = Status.OUT;
        List<Card> cards = List.of();
        /** Other players who may see these cards: everyone at a show, one player after a side show. */
        final Set<String> shownTo = new HashSet<>();

        Seat(String id) {
            this.id = id;
        }

        boolean active() {
            return status == Status.BLIND || status == Status.SEEN;
        }

        int score() {
            return HandRank.of(cards).score();
        }
    }

    private final GameContext context;
    private final TeenPattiSettings settings;
    private final Random random;
    private final int hands;
    private final boolean cash;
    private final int boot;

    // Package-private so tests can set up exact situations.
    final List<Seat> seats = new ArrayList<>();
    Phase phase;
    int current;
    int stake;
    int pot;

    private int hand;
    private int dealer;
    private String sideShowTarget;
    private HandResult result;
    private long deadline;

    TeenPattiGame(List<String> playerIds, int hands, boolean cash, TeenPattiSettings settings, Random random, GameContext context) {
        for (String id : playerIds) seats.add(new Seat(id));
        if (!cash) seats.forEach(s -> s.chips = STARTING_CHIPS);
        this.hands = hands;
        this.cash = cash;
        this.boot = cash ? 0 : BOOT;
        this.settings = settings;
        this.random = random;
        this.context = context;
    }

    // ---- hands ----

    @Override
    public void start() {
        dealer = random.nextInt(seats.size());
        deal();
    }

    private void deal() {
        hand++;
        pot = 0;
        stake = boot;
        result = null;
        List<Card> deck = Card.deck();
        Collections.shuffle(deck, random);
        for (int i = 0; i < seats.size(); i++) {
            Seat seat = seats.get(i);
            seat.bet = 0;
            seat.shownTo.clear();
            boolean playing = seat.chips >= boot;
            seat.status = playing ? Status.BLIND : Status.OUT;
            seat.cards = playing ? List.copyOf(deck.subList(i * HAND_SIZE, (i + 1) * HAND_SIZE)) : List.of();
            if (playing) pay(seat, boot);
        }
        dealer = nextActive(dealer, 1);
        current = dealer;
        context.broadcast(new HandDealt(hand, seats.get(dealer).id, boot, active().stream().map(s -> s.id).toList()));
        nextTurn();
    }

    private void nextTurn() {
        sideShowTarget = null;
        List<Seat> left = active();
        if (left.size() == 1) {
            endHand(left, EndReason.ALL_PACKED);
            return;
        }
        current = nextActive(current, 1);
        phase = Phase.BETTING;
        setTimer(cash ? settings.cashTurnTime() : settings.turnTime());
        publish();
    }

    /** Everyone still in turns their cards over. caller paid for it and so loses a tie; null when nobody did. */
    private void showdown(EndReason reason, Seat caller) {
        List<Seat> left = active();
        Set<String> everyone = new HashSet<>(seats.stream().map(s -> s.id).toList());
        for (Seat seat : left) seat.shownTo.addAll(everyone);
        int best = left.stream().mapToInt(Seat::score).max().orElseThrow();
        List<Seat> winners = new ArrayList<>(left.stream().filter(s -> s.score() == best).toList());
        if (winners.size() > 1) winners.remove(caller);
        endHand(winners, reason);
    }

    private void endHand(List<Seat> winners, EndReason reason) {
        result = new HandResult(winners.stream().map(s -> s.id).toList(), pot, reason);
        int share = pot / winners.size();
        for (Seat winner : winners) {
            winner.chips += share;
            winner.handsWon++;
        }
        winners.getFirst().chips += pot % winners.size();
        pot = 0;
        sideShowTarget = null;
        phase = Phase.HAND_OVER;
        setTimer(cash ? CASH_IDLE : settings.nextHandDelay());
        context.broadcast(new HandOver(result));
        publish();
    }

    private void endMatch() {
        int most = seats.stream().mapToInt(s -> s.chips).max().orElseThrow();
        Map<String, Integer> chips = new LinkedHashMap<>();
        Map<String, Integer> handsWon = new LinkedHashMap<>();
        for (Seat seat : seats) {
            chips.put(seat.id, seat.chips);
            handsWon.put(seat.id, seat.handsWon);
        }
        context.broadcast(new TeenPattiOver(cash ? List.of()
                : seats.stream().filter(s -> s.chips == most).map(s -> s.id).toList(), chips, handsWon));
        context.finish();
    }

    // ---- player actions ----

    @Override
    public void onAction(String playerId, Record action) {
        Seat seat = seat(playerId);
        if (seat == null) throw new GameException("NOT_PLAYING", "You are not in this match");
        switch (action) {
            case SeeCards ignored -> see(seat);
            case Bet a -> bet(seat, a.raise());
            case Pack ignored -> {
                requireTurn(seat);
                pack(seat);
            }
            case Show ignored -> show(seat);
            case AskSideShow ignored -> askSideShow(seat);
            case AnswerSideShow a -> answerSideShow(seat, a.accept());
            case DealNextHand ignored -> {
                requireCashHost(seat);
                deal();
            }
            case EndGame ignored -> {
                requireCashHost(seat);
                endMatch();
            }
            default -> throw new GameException("UNKNOWN_TYPE", "Teen Patti does not know that message");
        }
    }

    private void requireCashHost(Seat seat) {
        if (!cash || phase != Phase.HAND_OVER) throw new GameException("CANNOT_DEAL", "You cannot do that now");
        if (!seat.id.equals(context.hostId())) throw new GameException("NOT_HOST", "Only the host deals");
    }

    private void see(Seat seat) {
        if (phase == Phase.HAND_OVER || seat.status != Status.BLIND) {
            throw new GameException("CANNOT_SEE", "You have no hidden cards to look at");
        }
        seat.status = Status.SEEN;
        context.broadcast(new CardsSeen(seat.id));
        publish();
    }

    private void bet(Seat seat, boolean raise) {
        Options options = requireTurn(seat);
        if (raise && options.raise() == null) throw new GameException("NOT_ENOUGH_CHIPS", "You cannot afford to raise");
        int amount = raise ? options.raise() : options.bet();
        pay(seat, amount);
        if (raise) stake *= 2;
        context.broadcast(new BetPlaced(seat.id, amount, seat.status == Status.BLIND, raise, options.allIn()));
        if (options.allIn()) showdown(EndReason.ALL_IN, null);
        else if (pot >= POT_LIMIT) showdown(EndReason.POT_LIMIT, null);
        else nextTurn();
    }

    private void pack(Seat seat) {
        seat.status = Status.PACKED;
        context.broadcast(new PlayerPacked(seat.id));
        nextTurn();
    }

    private void show(Seat seat) {
        Options options = requireTurn(seat);
        if (options.show() == null) {
            throw new GameException("CANNOT_SHOW", "A show needs two players left, and not one seen against one blind");
        }
        pay(seat, options.show());
        context.broadcast(new ShowCalled(seat.id, options.show()));
        showdown(EndReason.SHOW, seat);
    }

    private void askSideShow(Seat seat) {
        Options options = requireTurn(seat);
        if (options.sideShow() == null) {
            throw new GameException("CANNOT_SIDE_SHOW", "You and the player before you must both have seen your cards");
        }
        pay(seat, options.sideShow());
        context.broadcast(new SideShowAsked(seat.id, options.sideShowId(), options.sideShow()));
        if (pot >= POT_LIMIT) {
            showdown(EndReason.POT_LIMIT, null);
            return;
        }
        sideShowTarget = options.sideShowId();
        phase = Phase.SIDE_SHOW;
        setTimer(settings.sideShowTime());
        publish();
    }

    private void answerSideShow(Seat target, Boolean accept) {
        if (phase != Phase.SIDE_SHOW || !target.id.equals(sideShowTarget)) {
            throw new GameException("NOT_ASKED", "Nobody asked you for a side show");
        }
        if (accept == null) throw new GameException("BAD_MESSAGE", "accept must be true or false");
        Seat asker = seats.get(current);
        Seat loser = null;
        if (accept) {
            asker.shownTo.add(target.id);
            target.shownTo.add(asker.id);
            loser = asker.score() > target.score() ? target : asker; // whoever asks loses a tie
            loser.status = Status.PACKED;
        }
        context.broadcast(new SideShowAnswered(asker.id, target.id, accept, loser == null ? null : loser.id));
        nextTurn();
    }

    // ---- lobby events ----

    @Override
    public void onTimer() {
        switch (phase) {
            case BETTING -> pack(seats.get(current));
            case SIDE_SHOW -> answerSideShow(seat(sideShowTarget), false);
            case HAND_OVER -> {
                if (cash || hand >= hands || seats.stream().filter(s -> s.chips >= BOOT).count() < 2) endMatch();
                else deal();
            }
        }
    }

    /** What the leaver has bet stays in the pot; the rest of their chips leave with them. */
    @Override
    public void onPlayerRemoved(String playerId) {
        Seat leaver = seat(playerId);
        if (leaver == null) return;
        int index = seats.indexOf(leaver);
        boolean turnEnds = index == current || playerId.equals(sideShowTarget);
        seats.remove(index);
        // Either may become -1, which is fine: the next step forward lands on the seat after the leaver.
        if (index <= current) current--;
        if (index <= dealer) dealer--;

        if (seats.size() == 1) {
            seats.getFirst().chips += pot;
            endMatch();
        } else if (phase == Phase.HAND_OVER) {
            publish();
        } else if (active().size() == 1) {
            endHand(active(), EndReason.ALL_PACKED);
        } else if (turnEnds) {
            nextTurn();
        } else {
            publish();
        }
    }

    @Override
    public TeenPattiState stateFor(String playerId) {
        boolean over = phase == Phase.HAND_OVER;
        Seat me = seat(playerId);
        boolean myTurn = me != null && phase == Phase.BETTING && seats.get(current) == me;
        return new TeenPattiState(cash, hand, hands, phase, dealer < 0 ? null : seats.get(dealer).id,
                over ? null : seats.get(current).id, boot, stake, pot, POT_LIMIT,
                seats.stream().map(s -> view(s, playerId)).toList(), myTurn ? options(me) : null,
                phase == Phase.SIDE_SHOW ? new SideShowRequest(seats.get(current).id, sideShowTarget) : null, result);
    }

    @Override
    public Record computerMove(String playerId) {
        TeenPattiState state = stateFor(playerId);
        if (!cash) return TeenPattiComputer.move(playerId, state, random);
        // Standing in for someone who is away: never spends their money.
        if (state.options() != null) return new Pack();
        return playerId.equals(sideShowTarget) ? new AnswerSideShow(false) : null;
    }

    // ---- helpers ----

    private PlayerView view(Seat seat, String viewerId) {
        boolean mine = seat.id.equals(viewerId) && (seat.status == Status.SEEN || phase == Phase.HAND_OVER);
        boolean visible = !seat.cards.isEmpty() && (mine || seat.shownTo.contains(viewerId));
        return new PlayerView(seat.id, seat.chips, seat.bet, seat.handsWon, seat.status, visible ? seat.cards : null,
                visible ? HandRank.of(seat.cards).type() : null);
    }

    private Options options(Seat seat) {
        int price = seat.status == Status.SEEN ? stake * 2 : stake;
        boolean canPay = seat.chips >= price;
        Seat before = seats.get(nextActive(current, -1));
        boolean twoLeft = active().size() == 2;
        // A seen player may not force a show on a blind one.
        boolean canShow = canPay && twoLeft && (seat.status == Status.BLIND || before.status == Status.SEEN);
        boolean canSideShow = canPay && !twoLeft && seat.status == Status.SEEN && before.status == Status.SEEN;
        return new Options(Math.min(price, seat.chips), !canPay, !cash && seat.chips >= price * 2 ? price * 2 : null,
                canShow ? price : null, canSideShow ? price : null, canSideShow ? before.id : null);
    }

    private Options requireTurn(Seat seat) {
        if (phase != Phase.BETTING || seats.get(current) != seat) {
            throw new GameException("NOT_YOUR_TURN", "It is not your turn");
        }
        return options(seat);
    }

    private void pay(Seat seat, int amount) {
        seat.chips -= amount;
        seat.bet += amount;
        pot += amount;
    }

    private void setTimer(Duration delay) {
        deadline = System.nanoTime() + delay.toNanos();
        context.setTimer(delay);
    }

    private void publish() {
        long timerMs = Math.max(0, (deadline - System.nanoTime()) / 1_000_000);
        for (Seat seat : seats) context.send(seat.id, new Table(timerMs, stateFor(seat.id)));
    }

    private int nextActive(int from, int step) {
        int index = from;
        do {
            index = Math.floorMod(index + step, seats.size());
        } while (!seats.get(index).active());
        return index;
    }

    private List<Seat> active() {
        return seats.stream().filter(Seat::active).toList();
    }

    private Seat seat(String playerId) {
        return seats.stream().filter(s -> s.id.equals(playerId)).findFirst().orElse(null);
    }
}
