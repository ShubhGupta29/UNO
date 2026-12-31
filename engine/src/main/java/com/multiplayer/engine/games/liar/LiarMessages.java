package com.multiplayer.engine.games.liar;

import java.util.List;
import java.util.Map;

/**
 * The liar game's own messages. On the wire each is {"type": simple name, "data": fields}.
 * The small ones say what just happened; Table then gives each player the whole table as they may see it.
 */
public final class LiarMessages {
    private LiarMessages() {
    }

    // ---- client -> server ----
    /** A few words about your word, never the word itself. Null or blank when you said it aloud. */
    public record GiveClue(String text) {}
    /** Null votes for nobody. A vote cannot be changed. */
    public record Vote(String playerId) {}
    /** Between rounds, host only. genre may be null to keep the one before. */
    public record NextRound(String genre) {}
    /** Between rounds, host only. */
    public record EndGame() {}

    static final List<Class<? extends Record>> ACTIONS =
            List.of(GiveClue.class, Vote.class, NextRound.class, EndGame.class);

    // ---- server -> client ----
    public enum Phase { CLUES, VOTE, RESULT }

    public record RoundBegan(int round, String genre) {}
    /** clue is empty when it was said aloud or skipped. */
    public record ClueGiven(String playerId, String clue) {}
    public record VotingBegan() {}
    /** Never says for whom. */
    public record VoteCast(String playerId) {}
    public record LiarRevealed(Result result) {}
    /** winnerIds has several players on a tie, and nobody if no point was scored. */
    public record LiarOver(List<String> winnerIds, Map<String, Integer> scores) {}

    /** Private. Sent after every change. timerMs is the time left for whatever the table waits for. */
    public record Table(long timerMs, LiarState table) {}

    /** votes maps each voter to their choice. caught is false on a tie, and when the liar left. */
    public record Result(String liarId, String word, String liarWord, Map<String, String> votes,
                         boolean caught, boolean liarLeft) {}

    public record PlayerView(String playerId, int score, List<String> clues, boolean voted) {}

    /**
     * The "game" part of State, and the content of Table. word is the receiving player's own.
     * Nothing here hints that a player might be the liar until result is set.
     */
    public record LiarState(int round, String genre, Phase phase, int clueRound, int clueRounds, String currentPlayerId,
                            List<PlayerView> players, String word, String myVote, Result result) {}
}
