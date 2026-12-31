package com.multiplayer.engine.games.tambola;

import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.games.tambola.TambolaMessages.*;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.IntStream;

/**
 * The host calls each number when the table is ready; players mark their own tickets and race to claim.
 * Runs on the lobby's thread, so of two claims for one prize the first to arrive wins.
 */
final class TambolaGame implements Game {
    static final int NUMBERS = 90;

    static final class Seat {
        final Ticket ticket;
        final Set<Integer> marked = new LinkedHashSet<>();
        int score;

        Seat(Ticket ticket) {
            this.ticket = ticket;
        }
    }

    private final GameContext context;
    private final TambolaSettings settings;

    // Package-private so tests can set up exact situations.
    final Map<String, Seat> seats = new LinkedHashMap<>();
    final List<Integer> order;
    int called;

    private final Map<Prize, String> winners = new EnumMap<>(Prize.class);

    TambolaGame(List<String> playerIds, TambolaSettings settings, Random random, GameContext context) {
        this.settings = settings;
        this.context = context;
        for (String id : playerIds) seats.put(id, new Seat(Ticket.random(random)));
        order = new ArrayList<>(IntStream.rangeClosed(1, NUMBERS).boxed().toList());
        Collections.shuffle(order, random);
    }

    @Override
    public void start() {
        context.broadcast(new CallingStarted(prizes()));
        seats.forEach((id, seat) -> context.send(id, new TicketDealt(seat.ticket.rows())));
    }

    /** The only timer is the one for last claims. */
    @Override
    public void onTimer() {
        finish();
    }

    private void callNumber(String playerId) {
        if (!playerId.equals(context.hostId())) throw new GameException("NOT_HOST", "Only the host calls the numbers");
        if (called == NUMBERS) throw new GameException("ALL_CALLED", "All " + NUMBERS + " numbers are out");
        int number = order.get(called++);
        context.broadcast(new NumberCalled(number, called));
        if (called == NUMBERS) {
            context.broadcast(new LastClaims(settings.lastClaimsTime().toMillis()));
            context.setTimer(settings.lastClaimsTime());
        }
    }

    @Override
    public void onAction(String playerId, Record action) {
        Seat seat = seats.get(playerId);
        if (seat == null) throw new GameException("NOT_PLAYING", "You are not in this match");
        switch (action) {
            case CallNumber ignored -> callNumber(playerId);
            case MarkNumber a -> mark(playerId, seat, a.number());
            case ClaimPrize a -> claim(playerId, seat, a.prize());
            default -> throw new GameException("UNKNOWN_TYPE", "Tambola does not know that message");
        }
    }

    private void mark(String playerId, Seat seat, Integer number) {
        if (number == null || !seat.ticket.numbers().contains(number)) {
            throw new GameException("NOT_ON_TICKET", "That number is not on your ticket");
        }
        if (!order.subList(0, called).contains(number)) {
            throw new GameException("NOT_CALLED", number + " has not been called yet");
        }
        seat.marked.add(number);
        context.send(playerId, new Marked(List.copyOf(seat.marked), claimable(seat)));
    }

    private void claim(String playerId, Seat seat, Prize prize) {
        if (prize == null) throw new GameException("BAD_MESSAGE", "Say which prize you claim");
        if (winners.containsKey(prize)) throw new GameException("PRIZE_TAKEN", "Someone claimed that first");
        if (!prize.isComplete(seat.ticket, seat.marked)) {
            throw new GameException("NOT_COMPLETE", "You have not marked every number for that prize");
        }
        winners.put(prize, playerId);
        seat.score += prize.points;
        context.broadcast(new PrizeWon(prize, playerId, prize.points, scores()));
        if (prize == Prize.FULL_HOUSE || winners.size() == Prize.values().length) finish();
    }

    /** The leaver's prizes stay won, so nobody can claim them again. */
    @Override
    public void onPlayerRemoved(String playerId) {
        if (seats.remove(playerId) != null && seats.size() == 1) finish();
    }

    @Override
    public TambolaState stateFor(String playerId) {
        Seat seat = seats.get(playerId);
        return new TambolaState(List.copyOf(order.subList(0, called)), prizes(), scores(),
                seat == null ? List.of() : seat.ticket.rows(),
                seat == null ? List.of() : List.copyOf(seat.marked),
                seat == null ? List.of() : claimable(seat));
    }

    /** Claims first, then crosses off one called number at a time, as a person would. */
    @Override
    public Record computerMove(String playerId) {
        TambolaState state = stateFor(playerId);
        if (!state.claimable().isEmpty()) return new ClaimPrize(state.claimable().getFirst());
        return state.ticket().stream().flatMap(List::stream)
                .filter(n -> state.called().contains(n) && !state.marked().contains(n))
                .findFirst().map(MarkNumber::new).orElse(null);
    }

    private void finish() {
        int best = seats.values().stream().mapToInt(s -> s.score).max().orElse(0);
        List<String> top = best == 0 ? List.of()
                : seats.entrySet().stream().filter(e -> e.getValue().score == best).map(Map.Entry::getKey).toList();
        context.broadcast(new TambolaOver(top, prizes(), scores()));
        context.finish();
    }

    private List<Prize> claimable(Seat seat) {
        return Arrays.stream(Prize.values())
                .filter(p -> !winners.containsKey(p) && p.isComplete(seat.ticket, seat.marked)).toList();
    }

    private List<PrizeInfo> prizes() {
        return Arrays.stream(Prize.values()).map(p -> new PrizeInfo(p, p.points, winners.get(p))).toList();
    }

    private Map<String, Integer> scores() {
        Map<String, Integer> scores = new LinkedHashMap<>();
        seats.forEach((id, seat) -> scores.put(id, seat.score));
        return scores;
    }
}
