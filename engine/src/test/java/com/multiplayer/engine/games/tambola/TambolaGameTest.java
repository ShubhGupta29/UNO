package com.multiplayer.engine.games.tambola;

import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.tambola.TambolaMessages.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TambolaGameTest {
    private static final TambolaSettings SETTINGS = new TambolaSettings(Duration.ofSeconds(20));

    private final List<Record> all = new ArrayList<>();
    private final List<Record> toA = new ArrayList<>();
    private Duration timer;
    private String host = "A";
    private boolean finished;
    private TambolaGame game;

    @BeforeEach
    void setUp() {
        game = new TambolaGame(List.of("A", "B", "C"), SETTINGS, new Random(7), new GameContext() {
            @Override public void broadcast(Record message) { all.add(message); }
            @Override public void send(String playerId, Record message) { if (playerId.equals("A")) toA.add(message); }
            @Override public void setTimer(Duration delay) { timer = delay; }
            @Override public String hostId() { return host; }
            @Override public void finish() { finished = true; }
        });
        game.start();
    }

    private Ticket ticket(String id) {
        return game.seats.get(id).ticket;
    }

    /** Moves these numbers to the front of the queue, calls them, and marks them for the player. */
    private void callAndMark(String id, List<Integer> numbers) {
        for (int n : numbers) {
            if (!game.order.subList(0, game.called).contains(n)) {
                game.order.remove((Integer) n);
                game.order.add(game.called, n);
                call();
            }
            game.onAction(id, new MarkNumber(n));
        }
    }

    private void call() {
        game.onAction(host, new CallNumber());
    }

    private void claim(String id, Prize prize) {
        game.onAction(id, new ClaimPrize(prize));
    }

    private void assertRefused(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(GameException.class,
                e -> assertThat(e.code()).isEqualTo(code));
    }

    private <T> T last(List<Record> from, Class<T> type) {
        return from.stream().filter(type::isInstance).map(type::cast).reduce((a, b) -> b).orElse(null);
    }

    @Test
    void ticketsAlwaysFollowTheLayoutRules() {
        Random random = new Random(1);
        for (int i = 0; i < 5000; i++) {
            Ticket ticket = Ticket.random(random);
            assertThat(new HashSet<>(ticket.numbers())).hasSize(15);
            for (int row = 0; row < 3; row++) assertThat(ticket.row(row)).hasSize(5);
            for (int column = 0; column < 9; column++) {
                int c = column;
                List<Integer> down = ticket.rows().stream().map(r -> r.get(c)).filter(n -> n != 0).toList();
                assertThat(down).isNotEmpty().isSorted();
                assertThat(down).allMatch(n -> Math.min(n / 10, 8) == c);
            }
        }
    }

    @Test
    void every90NumbersAreCalledOnceThenLastClaimsClose() {
        for (int i = 0; i < 90; i++) {
            assertThat(timer).as("nothing is called without the host").isNull();
            call();
        }
        assertRefused("ALL_CALLED", this::call);
        assertThat(all.stream().filter(NumberCalled.class::isInstance).map(m -> ((NumberCalled) m).number()).distinct()).hasSize(90);
        assertThat(last(all, LastClaims.class)).isNotNull();
        assertThat(timer).isEqualTo(SETTINGS.lastClaimsTime());
        assertThat(finished).isFalse();
        game.onTimer();
        assertThat(finished).isTrue();
        assertThat(last(all, TambolaOver.class).winnerIds()).as("nobody claimed").isEmpty();
    }

    @Test
    void onlyTheHostCallsNumbersAndTheJobMovesWithTheHost() {
        assertRefused("NOT_HOST", () -> game.onAction("B", new CallNumber()));
        assertThat(game.called).isZero();
        host = "B";
        call();
        assertThat(game.called).isEqualTo(1);
        assertRefused("NOT_HOST", () -> game.onAction("A", new CallNumber()));
    }

    @Test
    void onlyCalledNumbersOnYourOwnTicketCanBeMarked() {
        int mine = ticket("A").numbers().getFirst();
        assertRefused("NOT_CALLED", () -> game.onAction("A", new MarkNumber(mine)));
        int foreign = 1;
        while (ticket("A").numbers().contains(foreign)) foreign++;
        int notMine = foreign;
        assertRefused("NOT_ON_TICKET", () -> game.onAction("A", new MarkNumber(notMine)));
        assertRefused("NOT_ON_TICKET", () -> game.onAction("A", new MarkNumber(null)));
        callAndMark("A", List.of(mine));
        assertThat(last(toA, Marked.class).marked()).containsExactly(mine);
    }

    @Test
    void aCalledButUnmarkedLineCannotBeClaimed() {
        List<Integer> top = ticket("A").row(0);
        callAndMark("A", top.subList(0, 4));
        game.order.remove(top.get(4));
        game.order.add(game.called, top.get(4));
        call();
        assertRefused("NOT_COMPLETE", () -> claim("A", Prize.TOP_LINE));
        callAndMark("A", top);
        assertThat(last(toA, Marked.class).claimable()).contains(Prize.TOP_LINE, Prize.EARLY_FIVE);
        claim("A", Prize.TOP_LINE);
        assertThat(last(all, PrizeWon.class).scores()).containsEntry("A", 15);
    }

    @Test
    void eachPrizeGoesToTheFirstClaimOnly() {
        callAndMark("A", ticket("A").row(1));
        callAndMark("B", ticket("B").row(1));
        claim("B", Prize.EARLY_FIVE);
        assertRefused("PRIZE_TAKEN", () -> claim("A", Prize.EARLY_FIVE));
        claim("A", Prize.MIDDLE_LINE);
        assertThat(last(all, PrizeWon.class).scores()).containsEntry("A", 15).containsEntry("B", 10);
        assertThat(game.stateFor("C").marked()).isEmpty();
    }

    @Test
    void cornersAreTheOuterNumbersOfTheTopAndBottomRows() {
        List<Integer> top = ticket("A").row(0);
        List<Integer> bottom = ticket("A").row(2);
        callAndMark("A", List.of(top.getFirst(), top.getLast(), bottom.getFirst()));
        assertRefused("NOT_COMPLETE", () -> claim("A", Prize.FOUR_CORNERS));
        callAndMark("A", List.of(bottom.getLast()));
        claim("A", Prize.FOUR_CORNERS);
    }

    @Test
    void fullHouseEndsTheGame() {
        callAndMark("A", ticket("A").row(0));
        claim("A", Prize.TOP_LINE);
        callAndMark("B", ticket("B").numbers());
        claim("B", Prize.FULL_HOUSE);
        assertThat(finished).isTrue();
        TambolaOver over = last(all, TambolaOver.class);
        assertThat(over.winnerIds()).containsExactly("B");
        assertThat(over.scores()).containsEntry("A", 15).containsEntry("B", 30).containsEntry("C", 0);
    }

    @Test
    void aLeaversPrizeStaysTakenAndTheLastPlayerEndsTheGame() {
        callAndMark("A", ticket("A").row(0));
        callAndMark("B", ticket("B").row(0));
        claim("A", Prize.EARLY_FIVE);
        game.onPlayerRemoved("A");
        assertRefused("PRIZE_TAKEN", () -> claim("B", Prize.EARLY_FIVE));
        assertThat(finished).isFalse();
        game.onPlayerRemoved("C");
        assertThat(finished).isTrue();
    }
}
