package com.multiplayer.engine.games.teenpatti;

import java.util.List;
import java.util.Map;

/**
 * Teen Patti's own messages. On the wire each is {"type": simple name, "data": fields}.
 * At a cash table the money is real and never enters the game, so every amount is 0.
 * The small ones say what just happened; Table then gives each player the whole table as they may see it.
 */
public final class TeenPattiMessages {
    private TeenPattiMessages() {
    }

    // ---- client -> server ----
    /** Look at your cards. Allowed at any time in a hand, not only on your turn. */
    public record SeeCards() {}
    /** raise doubles the stake. Without enough chips for the plain bet, puts in the rest and everyone shows. */
    public record Bet(boolean raise) {}
    public record Pack() {}
    /** With two players left: pay, and compare cards. */
    public record Show() {}
    /** Pay, and ask the player before you to compare in private. */
    public record AskSideShow() {}
    public record AnswerSideShow(Boolean accept) {}

    /** At a cash table, between hands. Only the host may. */
    public record DealNextHand() {}
    public record EndGame() {}

    static final List<Class<? extends Record>> ACTIONS = List.of(SeeCards.class, Bet.class, Pack.class, Show.class,
            AskSideShow.class, AnswerSideShow.class, DealNextHand.class, EndGame.class);

    // ---- server -> client ----
    public enum Phase { BETTING, SIDE_SHOW, HAND_OVER }

    /** OUT means too few chips for the boot. */
    public enum Status { BLIND, SEEN, PACKED, OUT }

    public enum EndReason { ALL_PACKED, SHOW, ALL_IN, POT_LIMIT }

    public record HandDealt(int hand, String dealerId, int boot, List<String> playerIds) {}
    public record CardsSeen(String playerId) {}
    public record BetPlaced(String playerId, int amount, boolean blind, boolean raised, boolean allIn) {}
    public record PlayerPacked(String playerId) {}
    public record ShowCalled(String playerId, int amount) {}
    public record SideShowAsked(String playerId, String targetId, int amount) {}
    /** packedId is the loser, or null when it was refused. */
    public record SideShowAnswered(String playerId, String targetId, boolean accepted, String packedId) {}
    public record HandOver(HandResult result) {}
    /** winnerIds has several players on a tie, and nobody at a cash table: only the players know who is up. */
    public record TeenPattiOver(List<String> winnerIds, Map<String, Integer> chips, Map<String, Integer> handsWon) {}

    /** Private. Sent after every change. timerMs is the time left for whatever the table waits for. */
    public record Table(long timerMs, TeenPattiState table) {}

    public record HandResult(List<String> winnerIds, int pot, EndReason reason) {}

    /** cards and handType are null while the receiving player may not see them. */
    public record PlayerView(String playerId, int chips, int bet, int handsWon, Status status,
                             List<Card> cards, HandRank.Type handType) {}

    /** What you may do on your turn, with the price. raise, show and sideShow are null when not allowed. */
    public record Options(int bet, boolean allIn, Integer raise, Integer show, Integer sideShow, String sideShowId) {}

    public record SideShowRequest(String playerId, String targetId) {}

    /** The "game" part of State, and the content of Table. options is null when it is not your turn. */
    public record TeenPattiState(boolean cash, int hand, int hands, Phase phase, String dealerId, String currentPlayerId, int boot,
                                 int stake, int pot, int potLimit, List<PlayerView> players, Options options,
                                 SideShowRequest sideShow, HandResult result) {}
}
