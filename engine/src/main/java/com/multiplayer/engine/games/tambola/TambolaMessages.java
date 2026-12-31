package com.multiplayer.engine.games.tambola;

import java.util.List;
import java.util.Map;

/** Tambola's own messages. On the wire each is {"type": simple name, "data": fields}. */
public final class TambolaMessages {
    private TambolaMessages() {
    }

    // ---- client -> server ----
    /** Rolls out the next number. Only the host may. */
    public record CallNumber() {}
    /** Crosses a called number off your ticket. */
    public record MarkNumber(Integer number) {}
    public record ClaimPrize(Prize prize) {}

    static final List<Class<? extends Record>> ACTIONS = List.of(CallNumber.class, MarkNumber.class, ClaimPrize.class);

    // ---- server -> client ----
    public record PrizeInfo(Prize prize, int points, String winnerId) {}

    public record CallingStarted(List<PrizeInfo> prizes) {}
    /** Private: three rows of nine cells, 0 for a blank. */
    public record TicketDealt(List<List<Integer>> ticket) {}
    public record NumberCalled(int number, int count) {}
    /** Private: every number you have crossed off, and the open prizes that now lets you claim. */
    public record Marked(List<Integer> marked, List<Prize> claimable) {}
    public record PrizeWon(Prize prize, String playerId, int points, Map<String, Integer> scores) {}
    /** All 90 are out; unclaimed prizes lapse when the time is up. */
    public record LastClaims(long closesMs) {}
    /** winnerIds has several players on a tie, and is empty when nobody won a prize. */
    public record TambolaOver(List<String> winnerIds, List<PrizeInfo> prizes, Map<String, Integer> scores) {}

    /** The "game" part of State. ticket, marked and claimable are the receiving player's own. */
    public record TambolaState(List<Integer> called, List<PrizeInfo> prizes, Map<String, Integer> scores,
                               List<List<Integer>> ticket, List<Integer> marked, List<Prize> claimable) {}
}
