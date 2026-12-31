package com.multiplayer.engine.games.liar;

import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.liar.LiarMessages.*;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;
import java.util.Set;

/**
 * Everyone gets the same secret word except one, who gets a similar one and is not told.
 * Players give clues in turn, then vote for the liar. Runs on the lobby's thread, so it has no locks.
 */
final class LiarGame implements Game {
    static final String ANY = "";
    static final int CLUE_ROUNDS = 2;
    static final int RIGHT_VOTE = 1;
    static final int LIAR_ESCAPES = 2;
    private static final int FEWEST = 3;
    private static final int CLUE_MAX_LENGTH = 60;
    /** A table where the host starts no new round for this long is over. */
    private static final Duration IDLE = Duration.ofMinutes(10);

    static final class Seat {
        final String id;
        final List<String> clues = new ArrayList<>();
        int score;
        boolean voted;
        String vote;

        Seat(String id) {
            this.id = id;
        }
    }

    private final GameContext context;
    private final LiarSettings settings;
    private final Random random;
    private final Map<String, List<List<String>>> words;
    private final Set<List<String>> used = new HashSet<>();

    // Package-private so tests can look behind the curtain.
    /** In speaking order; whoever spoke first goes last in the next round. */
    final List<Seat> seats = new ArrayList<>();
    Seat liar;
    String word;
    String liarWord;
    Phase phase;

    private int round;
    /** What the host asked for, which may be ANY, and what this round drew. */
    private String chosenGenre;
    private String genre;
    private Seat speaker;
    private Result result;
    private long deadline;

    LiarGame(List<String> playerIds, String genre, Map<String, List<List<String>>> words, LiarSettings settings,
             Random random, GameContext context) {
        for (String id : playerIds) seats.add(new Seat(id));
        this.words = words;
        this.settings = settings;
        this.random = random;
        this.context = context;
        chooseGenre(genre);
    }

    // ---- rounds ----

    @Override
    public void start() {
        Collections.rotate(seats, random.nextInt(seats.size()));
        startRound();
    }

    private void chooseGenre(String wanted) {
        if (!wanted.equals(ANY) && !words.containsKey(wanted)) throw new GameException("BAD_OPTIONS", "No such genre: " + wanted);
        chosenGenre = wanted;
    }

    private void startRound() {
        round++;
        result = null;
        genre = chosenGenre.equals(ANY) ? List.copyOf(words.keySet()).get(random.nextInt(words.size())) : chosenGenre;
        List<List<String>> fresh = words.get(genre).stream().filter(p -> !used.contains(p)).toList();
        if (fresh.isEmpty()) {
            fresh = words.get(genre);
            used.removeAll(fresh);
        }
        List<String> pair = fresh.get(random.nextInt(fresh.size()));
        used.add(pair);
        int side = random.nextInt(2);
        word = pair.get(side);
        liarWord = pair.get(1 - side);
        liar = seats.get(random.nextInt(seats.size()));
        for (Seat seat : seats) {
            seat.clues.clear();
            clearVote(seat);
        }
        context.broadcast(new RoundBegan(round, genre));
        nextSpeaker();
    }

    /** The first in order who is a clue behind; when nobody is, it is time to vote. */
    private void nextSpeaker() {
        int fewest = seats.stream().mapToInt(s -> s.clues.size()).min().orElseThrow();
        if (fewest == CLUE_ROUNDS) {
            speaker = null;
            phase = Phase.VOTE;
            setTimer(settings.voteTime());
            context.broadcast(new VotingBegan());
        } else {
            speaker = seats.stream().filter(s -> s.clues.size() == fewest).findFirst().orElseThrow();
            phase = Phase.CLUES;
            setTimer(settings.clueTime());
        }
        publish();
    }

    private void reveal(boolean liarLeft) {
        Map<String, String> votes = new LinkedHashMap<>();
        Map<String, Integer> tally = new LinkedHashMap<>();
        for (Seat seat : seats) {
            if (seat.vote == null) continue;
            votes.put(seat.id, seat.vote);
            tally.merge(seat.vote, 1, Integer::sum);
        }
        int against = tally.getOrDefault(liar.id, 0);
        boolean caught = !liarLeft && against > 0
                && tally.entrySet().stream().allMatch(e -> e.getKey().equals(liar.id) || e.getValue() < against);
        if (!liarLeft) {
            for (Seat seat : seats) if (liar.id.equals(seat.vote)) seat.score += RIGHT_VOTE;
            if (!caught) liar.score += LIAR_ESCAPES;
        }
        speaker = null;
        phase = Phase.RESULT;
        result = new Result(liar.id, word, liarWord, votes, caught, liarLeft);
        setTimer(IDLE);
        context.broadcast(new LiarRevealed(result));
        publish();
    }

    private void endMatch() {
        Map<String, Integer> scores = new LinkedHashMap<>();
        for (Seat seat : seats) scores.put(seat.id, seat.score);
        int most = seats.stream().mapToInt(s -> s.score).max().orElseThrow();
        context.broadcast(new LiarOver(
                seats.stream().filter(s -> most > 0 && s.score == most).map(s -> s.id).toList(), scores));
        context.finish();
    }

    // ---- player actions ----

    @Override
    public void onAction(String playerId, Record action) {
        Seat seat = seat(playerId);
        if (seat == null) throw new GameException("NOT_PLAYING", "You are not in this match");
        switch (action) {
            case GiveClue a -> {
                if (seat != speaker) throw new GameException("NOT_YOUR_TURN", "It is not your turn");
                giveClue(checkedClue(seat, a.text()));
            }
            case Vote a -> vote(seat, a.playerId());
            case NextRound a -> {
                requireHost(seat);
                if (a.genre() != null) chooseGenre(a.genre());
                Collections.rotate(seats, -1);
                startRound();
            }
            case EndGame ignored -> {
                requireHost(seat);
                endMatch();
            }
            default -> throw new GameException("UNKNOWN_TYPE", "The liar game does not know that message");
        }
    }

    private String checkedClue(Seat seat, String text) {
        String clue = text == null ? "" : text.strip();
        if (clue.length() > CLUE_MAX_LENGTH) {
            throw new GameException("BAD_CLUE", "A clue can be " + CLUE_MAX_LENGTH + " characters at most");
        }
        if (gives(clue, wordOf(seat))) throw new GameException("WORD_IN_CLUE", "You cannot say the word itself");
        return clue;
    }

    /** Whether the clue has the word in it, however it is spaced, or any longer part of it, like "Lanka". */
    static boolean gives(String clue, String word) {
        String squashed = letters(clue);
        return squashed.contains(letters(word)) && letters(word).length() > 3
                || Arrays.stream(word.split("[^\\p{L}\\p{N}]+")).filter(part -> part.length() > 3)
                        .anyMatch(part -> squashed.contains(letters(part)))
                || Arrays.stream(clue.split("[^\\p{L}\\p{N}]+")).anyMatch(part -> letters(part).equals(letters(word)));
    }

    private static String letters(String text) {
        return text.toLowerCase(Locale.ROOT).replaceAll("[^\\p{L}\\p{N}]", "");
    }

    private void giveClue(String clue) {
        speaker.clues.add(clue);
        context.broadcast(new ClueGiven(speaker.id, clue));
        nextSpeaker();
    }

    private void vote(Seat seat, String targetId) {
        if (phase != Phase.VOTE) throw new GameException("NOT_VOTING", "It is not time to vote");
        if (seat.voted) throw new GameException("ALREADY_VOTED", "You have already voted");
        if (targetId != null && (seat(targetId) == null || targetId.equals(seat.id))) {
            throw new GameException("BAD_VOTE", "Vote for another player at this table");
        }
        seat.voted = true;
        seat.vote = targetId;
        context.broadcast(new VoteCast(seat.id));
        revealWhenAllVoted();
    }

    private void revealWhenAllVoted() {
        if (seats.stream().allMatch(s -> s.voted)) reveal(false);
        else publish();
    }

    private void requireHost(Seat seat) {
        if (phase != Phase.RESULT) throw new GameException("ROUND_RUNNING", "This round is not over");
        if (!seat.id.equals(context.hostId())) throw new GameException("NOT_HOST", "Only the host can do that");
    }

    // ---- lobby events ----

    @Override
    public void onTimer() {
        switch (phase) {
            case CLUES -> giveClue("");
            case VOTE -> reveal(false);
            case RESULT -> endMatch();
        }
    }

    @Override
    public void onPlayerRemoved(String playerId) {
        Seat leaver = seat(playerId);
        if (leaver == null) return;
        seats.remove(leaver);
        if (seats.size() < FEWEST) {
            endMatch();
        } else if (phase == Phase.RESULT) {
            publish();
        } else if (leaver == liar) {
            reveal(true); // nobody left to find
        } else if (phase == Phase.VOTE) {
            for (Seat seat : seats) if (playerId.equals(seat.vote)) clearVote(seat); // they may choose again
            revealWhenAllVoted();
        } else if (leaver == speaker) {
            nextSpeaker();
        } else {
            publish();
        }
    }

    @Override
    public LiarState stateFor(String playerId) {
        Seat me = seat(playerId);
        int clueRound = Math.min(CLUE_ROUNDS, 1 + seats.stream().mapToInt(s -> s.clues.size()).min().orElse(0));
        return new LiarState(round, genre, phase, clueRound, CLUE_ROUNDS, speaker == null ? null : speaker.id,
                seats.stream().map(s -> new PlayerView(s.id, s.score, List.copyOf(s.clues), s.voted)).toList(),
                me == null ? null : wordOf(me), me == null ? null : me.vote, result);
    }

    /** Only ever stands in for someone who is away: says nothing and votes for nobody. */
    @Override
    public Record computerMove(String playerId) {
        Seat seat = seat(playerId);
        if (seat == null) return null;
        if (seat == speaker) return new GiveClue(null);
        return phase == Phase.VOTE && !seat.voted ? new Vote(null) : null;
    }

    // ---- helpers ----

    private String wordOf(Seat seat) {
        return seat == liar ? liarWord : word;
    }

    private static void clearVote(Seat seat) {
        seat.voted = false;
        seat.vote = null;
    }

    private void setTimer(Duration delay) {
        deadline = System.nanoTime() + delay.toNanos();
        context.setTimer(delay);
    }

    private void publish() {
        long timerMs = Math.max(0, (deadline - System.nanoTime()) / 1_000_000);
        for (Seat seat : seats) context.send(seat.id, new Table(timerMs, stateFor(seat.id)));
    }

    private Seat seat(String playerId) {
        return seats.stream().filter(s -> s.id.equals(playerId)).findFirst().orElse(null);
    }
}
