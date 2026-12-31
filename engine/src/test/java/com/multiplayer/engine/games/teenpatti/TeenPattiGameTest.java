package com.multiplayer.engine.games.teenpatti;

import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.teenpatti.Card.Suit;
import com.multiplayer.engine.games.teenpatti.HandRank.Type;
import com.multiplayer.engine.games.teenpatti.TeenPattiMessages.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static com.multiplayer.engine.games.teenpatti.TeenPattiGame.*;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TeenPattiGameTest {
    private static final TeenPattiSettings SETTINGS =
            new TeenPattiSettings(Duration.ofSeconds(25), Duration.ofMinutes(2), Duration.ofSeconds(12), Duration.ofSeconds(8));

    private final List<Record> sent = new ArrayList<>();
    private boolean finished;
    private boolean cash;
    private TeenPattiGame game;

    /** "AS KH 2C" and so on. */
    private static List<Card> cards(String text) {
        return List.of(text.split(" ")).stream().map(c -> new Card("  23456789TJQKA".indexOf(c.charAt(0)),
                Suit.values()["SHCD".indexOf(c.charAt(1))])).toList();
    }

    private static HandRank rank(String text) {
        return HandRank.of(cards(text));
    }

    /** A, B, C... seated with these cards; it is A's turn; everyone is blind and has paid the boot. */
    private void table(int hands, long seed, String... hold) {
        game = new TeenPattiGame(List.of("A", "B", "C", "D", "E", "F").subList(0, hold.length), hands, cash, SETTINGS,
                new Random(seed), new GameContext() {
            @Override public void broadcast(Record message) { sent.add(message); }
            @Override public void send(String playerId, Record message) { }
            @Override public void setTimer(Duration delay) { }
            @Override public String hostId() { return "A"; }
            @Override public void finish() { finished = true; }
        });
        game.start();
        for (int i = 0; i < hold.length; i++) game.seats.get(i).cards = cards(hold[i]);
        game.current = 0;
    }

    private void see(String... ids) {
        for (String id : ids) game.onAction(id, new SeeCards());
    }

    private void refused(String id, Record action, String code) {
        int pot = game.pot;
        assertThatThrownBy(() -> game.onAction(id, action)).isInstanceOf(GameException.class)
                .extracting(e -> ((GameException) e).code()).isEqualTo(code);
        assertThat(game.pot).isEqualTo(pot);
    }

    private String turn() {
        return game.seats.get(game.current).id;
    }

    private HandResult result() {
        return game.stateFor("A").result();
    }

    private TeenPattiOver over() {
        return (TeenPattiOver) sent.getLast();
    }

    private int allChips() {
        return game.pot + game.seats.stream().mapToInt(s -> s.chips).sum();
    }

    @Test
    void aCashTableDealsAndComparesButNeverTouchesMoney() {
        cash = true;
        table(1, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C");
        assertThat(game.stateFor("A").options().raise()).isNull();
        for (int i = 0; i < 300; i++) game.onAction(turn(), new Bet(false));
        assertThat(game.phase).as("no pot limit, nobody runs out").isEqualTo(Phase.BETTING);
        assertThat(game.computerMove("A")).as("never bets for someone who is away").isEqualTo(new Pack());
        refused("A", new DealNextHand(), "CANNOT_DEAL");
        game.onAction("A", new Pack());
        see("B", "C");
        game.onAction("B", new Show());
        assertThat(result().winnerIds()).containsExactly("B");
        assertThat(allChips()).isZero();

        refused("B", new DealNextHand(), "NOT_HOST");
        game.onAction("A", new DealNextHand());
        assertThat(game.stateFor("A").hand()).as("goes on past the chosen number of hands").isEqualTo(2);
        while (game.phase == Phase.BETTING) game.onAction(turn(), new Pack());
        game.onAction("A", new EndGame());
        assertThat(finished).isTrue();
        TeenPattiOver over = over();
        assertThat(over.winnerIds()).isEmpty();
        assertThat(over.handsWon().values().stream().mapToInt(n -> n).sum()).isEqualTo(2);
    }

    @Test
    void handsRankInTheTraditionalOrder() {
        List<String> weakestFirst = List.of("5S 3H 2C", "KS QH TC", "AS 3H 4C", "AS KH JC", "2S 2H 3C", "2S 2H AC",
                "3S 3H 2C", "AS AH KC", "5S 3S 2S", "AS KS JS", "4S 3H 2C", "KS QH JC", "AS 2H 3C", "AS KH QC",
                "4S 3S 2S", "AH 2H 3H", "AS KS QS", "2S 2H 2C", "AS AH AC");
        for (int i = 1; i < weakestFirst.size(); i++) {
            assertThat(rank(weakestFirst.get(i)).score()).as(weakestFirst.get(i) + " beats " + weakestFirst.get(i - 1))
                    .isGreaterThan(rank(weakestFirst.get(i - 1)).score());
        }
        assertThat(rank("3C 2S AH")).as("suits and order do not matter").isEqualTo(rank("AS 2H 3C"));
    }

    @Test
    void everyPossibleHandFallsInTheRightClass() {
        Map<Type, Integer> counts = new EnumMap<>(Type.class);
        List<Card> deck = Card.deck();
        for (int a = 0; a < 52; a++) for (int b = a + 1; b < 52; b++) for (int c = b + 1; c < 52; c++) {
            counts.merge(HandRank.of(List.of(deck.get(a), deck.get(b), deck.get(c))).type(), 1, Integer::sum);
        }
        assertThat(counts).isEqualTo(Map.of(Type.TRAIL, 52, Type.PURE_SEQUENCE, 48, Type.SEQUENCE, 720,
                Type.COLOR, 1096, Type.PAIR, 3744, Type.HIGH_CARD, 16440));
    }

    @Test
    void seenPlayersPayDoubleAndRaisesDoubleTheStake() {
        table(5, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C");
        assertThat(game.pot).isEqualTo(3 * BOOT);
        game.onAction("A", new Bet(false));
        assertThat(game.seats.get(0).bet).isEqualTo(BOOT + 10);
        see("B");
        game.onAction("B", new Bet(false));
        assertThat(game.seats.get(1).bet).isEqualTo(BOOT + 20);
        assertThat(game.stake).isEqualTo(10);
        game.onAction("C", new Bet(true));
        assertThat(game.stake).isEqualTo(20);
        assertThat(game.stateFor("A").options()).isEqualTo(new Options(20, false, 40, null, null, null));
        see("A");
        assertThat(game.stateFor("A").options().bet()).isEqualTo(40);
        refused("B", new Bet(false), "NOT_YOUR_TURN");
        refused("A", new SeeCards(), "CANNOT_SEE");
        assertThat(allChips()).isEqualTo(3 * STARTING_CHIPS);
    }

    @Test
    void cardsStayHiddenUntilTheirOwnerLooksAndFromEveryoneElse() {
        table(5, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C");
        assertThat(game.stateFor("A").players()).allMatch(p -> p.cards() == null && p.handType() == null);
        see("A");
        assertThat(game.stateFor("A").players().get(0).cards()).isEqualTo(cards("AS KH JC"));
        assertThat(game.stateFor("B").players()).allMatch(p -> p.cards() == null && p.handType() == null);
        game.onAction("A", new Pack());
        game.onAction("B", new Pack());
        assertThat(result()).isEqualTo(new HandResult(List.of("C"), 30, EndReason.ALL_PACKED));
        assertThat(game.stateFor("A").players().get(2).cards()).as("a winner by packing need not show").isNull();
    }

    @Test
    void aShowComparesTheLastTwoAndTheCallerLosesATie() {
        table(5, 1, "AS KH JC", "AH KS JD");
        see("A");
        refused("A", new Show(), "CANNOT_SHOW"); // B is still blind
        game.onAction("A", new Bet(false));
        game.onAction("B", new Show()); // a blind player may
        assertThat(result()).isEqualTo(new HandResult(List.of("A"), 20 + 20 + 10, EndReason.SHOW));
        assertThat(game.stateFor("A").players()).allMatch(p -> p.cards() != null);
        assertThat(allChips()).isEqualTo(2 * STARTING_CHIPS);
    }

    @Test
    void aSideShowPacksTheWeakerHandInPrivate() {
        table(5, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C");
        refused("A", new Show(), "CANNOT_SHOW");
        see("A", "B");
        game.onAction("A", new Bet(false));
        assertThat(game.stateFor("B").options().sideShowId()).isEqualTo("A");
        game.onAction("B", new AskSideShow());
        refused("C", new AnswerSideShow(true), "NOT_ASKED");
        refused("B", new Bet(false), "NOT_YOUR_TURN");
        game.onAction("A", new AnswerSideShow(true));
        assertThat(game.seats.get(0).status).isEqualTo(Status.PACKED);
        assertThat(turn()).isEqualTo("C");
        assertThat(game.stateFor("A").players().get(1).cards()).isNotNull();
        assertThat(game.stateFor("C").players()).allMatch(p -> p.cards() == null);
    }

    @Test
    void aRefusedOrUnansweredSideShowJustMovesOn() {
        table(5, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C");
        see("A", "B", "C");
        refused("A", new AnswerSideShow(true), "NOT_ASKED");
        game.onAction("A", new AskSideShow()); // asks C, the player before A
        game.onAction("C", new AnswerSideShow(false));
        assertThat(turn()).isEqualTo("B");
        game.onAction("B", new AskSideShow());
        game.onTimer();
        assertThat(turn()).isEqualTo("C");
        assertThat(game.seats).allMatch(Seat::active);
    }

    @Test
    void aPlayerShortOfChipsGoesAllInAndEveryoneShows() {
        table(5, 1, "AS AH AC", "2S 2H 3C", "5S 3H 2C");
        game.seats.get(0).chips = 7;
        assertThat(game.stateFor("A").options()).isEqualTo(new Options(7, true, null, null, null, null));
        refused("A", new Bet(true), "NOT_ENOUGH_CHIPS");
        game.onAction("A", new Bet(false));
        assertThat(result()).isEqualTo(new HandResult(List.of("A"), 37, EndReason.ALL_IN));
        assertThat(game.seats.get(0).chips).isEqualTo(37);
    }

    @Test
    void thePotLimitForcesAShowAndEqualHandsShareIt() {
        table(5, 1, "AS KH JC", "AH KS JD", "5S 3H 2C");
        game.pot = POT_LIMIT - 5;
        game.onAction("A", new Bet(false));
        assertThat(result()).isEqualTo(new HandResult(List.of("A", "B"), POT_LIMIT + 5, EndReason.POT_LIMIT));
        assertThat(game.seats.get(0).chips - game.seats.get(1).chips).as("the odd chip, less A's bet").isEqualTo(1 - 10);
    }

    @Test
    void runningOutOfTimePacks() {
        table(1, 1, "AS KH JC", "2S 2H 3C");
        game.onTimer();
        assertThat(result().winnerIds()).containsExactly("B");
        game.onTimer();
        assertThat(finished).isTrue();
        assertThat(sent.getLast()).isEqualTo(new TeenPattiOver(List.of("B"), Map.of("A", 990, "B", 1010), over().handsWon()));
    }

    @Test
    void aPlayerWithoutTheBootSitsOut() {
        table(5, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C");
        game.seats.get(2).chips = BOOT - 1;
        game.onAction("A", new Pack());
        game.onAction("B", new Pack());
        game.seats.get(2).chips = BOOT - 1;
        game.onTimer();
        assertThat(game.seats.get(2).status).isEqualTo(Status.OUT);
        refused("C", new SeeCards(), "CANNOT_SEE");
        assertThat(game.pot).isEqualTo(2 * BOOT);
        assertThat(finished).isFalse();
    }

    @Test
    void leavingKeepsThePotAndPassesTheTurn() {
        table(5, 1, "AS KH JC", "2S 2H 3C", "5S 3H 2C", "9S 3D 2D");
        game.onPlayerRemoved("A");
        assertThat(turn()).isEqualTo("B");
        assertThat(game.pot).isEqualTo(4 * BOOT);
        see("B", "C");
        game.onAction("B", new Bet(false));
        game.onAction("C", new AskSideShow());
        game.onPlayerRemoved("B"); // the one who was asked
        assertThat(turn()).isEqualTo("D");
        game.onPlayerRemoved("D");
        assertThat(finished).isTrue();
        assertThat(((TeenPattiOver) sent.getLast()).winnerIds()).containsExactly("C");
    }

    @Test
    void computersFinishManyMatchesWithoutLosingAChip() {
        for (int seed = 0; seed < 300; seed++) {
            Random random = new Random(seed);
            finished = false;
            sent.clear();
            String[] hold = new String[2 + seed % 5];
            java.util.Arrays.fill(hold, "AS KH JC");
            table(12, seed, hold);
            int total = allChips();
            for (int step = 0; !finished; step++) {
                assertThat(step).as("seed %d never ends", seed).isLessThan(5000);
                boolean moved = false;
                for (Seat seat : List.copyOf(game.seats)) {
                    Record move = finished ? null : game.computerMove(seat.id);
                    if (move == null) continue;
                    game.onAction(seat.id, move); // throws if it was not legal
                    moved = true;
                }
                if (!moved && !finished) game.onTimer();
                if (seed % 3 == 0 && !finished && random.nextInt(60) == 0) {
                    Seat leaver = game.seats.get(random.nextInt(game.seats.size()));
                    int pot = game.pot;
                    game.onPlayerRemoved(leaver.id);
                    total -= leaver.chips;
                    assertThat(pot).isNotNegative();
                }
                assertThat(allChips() - (finished && game.seats.size() == 1 ? game.pot : 0)).isEqualTo(total);
                assertThat(game.seats).allMatch(s -> s.chips >= 0);
            }
        }
    }
}
