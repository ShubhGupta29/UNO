package com.multiplayer.engine.games.liar;

import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.liar.LiarGame.Seat;
import com.multiplayer.engine.games.liar.LiarMessages.*;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LiarGameTest {
    private final List<Record> all = new ArrayList<>();
    private final List<Record> privately = new ArrayList<>();
    private String host = "A";
    private boolean finished;
    private LiarGame game;

    private void table(int players, String genre, long seed) {
        game = new LiarGame(List.of("A", "B", "C", "D", "E", "F", "G").subList(0, players), genre, LiarDefinition.WORDS,
                new LiarSettings(Duration.ofSeconds(60), Duration.ofSeconds(120)), new Random(seed), new GameContext() {
            @Override public void broadcast(Record message) { all.add(message); }
            @Override public void send(String playerId, Record message) { privately.add(message); }
            @Override public void setTimer(Duration delay) { }
            @Override public String hostId() { return host; }
            @Override public void finish() { finished = true; }
        });
        game.start();
    }

    private void allClues() {
        while (game.phase == Phase.CLUES) game.onAction(speaker(), new GiveClue("hmm"));
    }

    private String speaker() {
        return game.stateFor("A").currentPlayerId();
    }

    private List<String> honest() {
        return game.seats.stream().filter(s -> s != game.liar).map(s -> s.id).toList();
    }

    private void vote(String from, String against) {
        game.onAction(from, new Vote(against));
    }

    private int score(String id) {
        return game.seats.stream().filter(s -> s.id.equals(id)).findFirst().map(s -> s.score).orElseThrow();
    }

    private void refused(String code, Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(GameException.class, e -> assertThat(e.code()).isEqualTo(code));
    }

    @Test
    void sixOfSevenShareAWordAndNobodyIsToldWhoDoesNot() {
        Set<String> liars = new HashSet<>();
        for (int seed = 0; seed < 100; seed++) {
            all.clear();
            privately.clear();
            table(7, "Sports", seed);
            liars.add(game.liar.id);
            List<String> held = game.seats.stream().map(s -> game.stateFor(s.id).word()).toList();
            assertThat(held.stream().filter(game.word::equals)).hasSize(6);
            assertThat(held.stream().filter(game.liarWord::equals)).hasSize(1);
            assertThat(LiarDefinition.WORDS.get("Sports")).anyMatch(p -> p.contains(game.word) && p.contains(game.liarWord));
            allClues();
            assertThat(all).noneMatch(LiarRevealed.class::isInstance);
            assertThat(privately).extracting(m -> ((Table) m).table().result()).containsOnlyNulls();
        }
        assertThat(liars).as("anyone can be the liar").hasSize(7);
    }

    @Test
    void everyoneSpeaksTwiceInTurnThenVotes() {
        table(4, LiarGame.ANY, 1);
        String first = speaker();
        refused("NOT_YOUR_TURN", () -> game.onAction(first.equals("A") ? "B" : "A", new GiveClue("x")));
        refused("NOT_VOTING", () -> vote("A", "B"));
        List<String> order = new ArrayList<>();
        while (game.phase == Phase.CLUES) {
            order.add(speaker());
            game.onAction(speaker(), new GiveClue(null)); // said aloud
        }
        assertThat(order).hasSize(8);
        assertThat(order.subList(0, 4)).doesNotHaveDuplicates().isEqualTo(order.subList(4, 8));
        assertThat(game.phase).isEqualTo(Phase.VOTE);
    }

    @Test
    void theWordItselfIsNeverAClue() {
        assertThat(LiarGame.gives("it is CRICKET!", "Cricket")).isTrue();
        assertThat(LiarGame.gives("c r i c k e t", "Cricket")).isTrue();
        assertThat(LiarGame.gives("near lanka", "Sri Lanka")).isTrue();
        assertThat(LiarGame.gives("a pen, obviously", "Pen")).isTrue();
        assertThat(LiarGame.gives("open and expensive", "Pen")).as("short words only count whole").isFalse();
        assertThat(LiarGame.gives("bat and ball", "Cricket")).isFalse();

        table(3, "Sports", 1);
        String word = game.stateFor(speaker()).word();
        refused("WORD_IN_CLUE", () -> game.onAction(speaker(), new GiveClue("I love " + word)));
        refused("BAD_CLUE", () -> game.onAction(speaker(), new GiveClue("x".repeat(61))));
    }

    @Test
    void aCaughtLiarScoresNothingAndGoodGuessesScore() {
        table(4, "Food", 3);
        allClues();
        String liar = game.liar.id;
        List<String> others = honest();
        refused("BAD_VOTE", () -> vote(liar, liar));
        refused("BAD_VOTE", () -> vote(liar, "Z"));
        vote(others.get(0), liar);
        refused("ALREADY_VOTED", () -> vote(others.get(0), others.get(1)));
        vote(others.get(1), liar);
        vote(others.get(2), others.get(0));
        assertThat(game.stateFor(liar).result()).isNull();
        vote(liar, others.get(0)); // two each, so a tie
        assertThat(game.stateFor("A").result().caught()).isFalse();
        assertThat(score(liar)).isEqualTo(LiarGame.LIAR_ESCAPES);
        assertThat(score(others.get(0))).isEqualTo(LiarGame.RIGHT_VOTE);

        refused("NOT_HOST", () -> game.onAction("B", new NextRound(null)));
        refused("BAD_OPTIONS", () -> game.onAction("A", new NextRound("Nonsense")));
        game.onAction("A", new NextRound("Animals"));
        assertThat(game.stateFor("A").genre()).isEqualTo("Animals");
        refused("ROUND_RUNNING", () -> game.onAction("A", new EndGame()));
        allClues();
        String second = game.liar.id;
        int before = score(second);
        for (String id : honest()) vote(id, second);
        vote(second, null);
        assertThat(game.stateFor("A").result().caught()).isTrue();
        assertThat(score(second)).isEqualTo(before);
        game.onAction("A", new EndGame());
        assertThat(finished).isTrue();
        assertThat(((LiarOver) all.getLast()).winnerIds()).isNotEmpty();
    }

    @Test
    void leavingNeverStallsARound() {
        for (int seed = 0; seed < 300; seed++) {
            finished = false;
            Random random = new Random(seed);
            table(7, LiarGame.ANY, seed);
            for (int step = 0; !finished; step++) {
                assertThat(step).as("seed %d stuck", seed).isLessThan(2000);
                Seat any = game.seats.get(random.nextInt(game.seats.size()));
                host = any.id;
                if (random.nextInt(25) == 0) game.onPlayerRemoved(any.id);
                else if (random.nextInt(25) == 0) game.onTimer();
                else if (game.phase == Phase.RESULT) game.onAction(any.id, new NextRound(null));
                else if (game.phase == Phase.CLUES) game.onAction(speaker(), new GiveClue(null));
                else if (!any.voted) {
                    String target = game.seats.get(random.nextInt(game.seats.size())).id;
                    vote(any.id, target.equals(any.id) ? null : target);
                }
            }
        }
    }

    @Test
    void theLiarLeavingEndsTheRoundWithoutPoints() {
        table(4, "Jobs", 2);
        game.onPlayerRemoved(game.liar.id);
        assertThat(game.phase).isEqualTo(Phase.RESULT);
        assertThat(game.stateFor(game.seats.getFirst().id).result().liarLeft()).isTrue();
        assertThat(game.seats).allMatch(s -> s.score == 0);
    }

    @Test
    void everyWordPairIsUsable() {
        assertThat(LiarDefinition.WORDS).hasSizeGreaterThanOrEqualTo(5);
        LiarDefinition.WORDS.forEach((genre, pairs) -> {
            assertThat(pairs).as(genre).hasSizeGreaterThanOrEqualTo(10).allMatch(p -> p.size() == 2);
            assertThat(pairs.stream().flatMap(List::stream).toList()).as(genre).doesNotHaveDuplicates();
        });
    }

    @Test
    void wordsDoNotRepeatUntilAGenreRunsOut() {
        table(3, "Countries", 5);
        Set<String> seen = new HashSet<>();
        int pairs = LiarDefinition.WORDS.get("Countries").size();
        for (int i = 0; i < pairs; i++) {
            assertThat(seen.add(game.word) && seen.add(game.liarWord)).isTrue();
            allClues();
            game.onTimer();
            game.onAction("A", new NextRound(null));
        }
        assertThat(seen).contains(game.word);
    }
}
