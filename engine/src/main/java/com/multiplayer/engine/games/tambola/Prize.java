package com.multiplayer.engine.games.tambola;

import java.util.List;
import java.util.Set;

/** Points add up to 100. */
public enum Prize {
    EARLY_FIVE(10), TOP_LINE(15), MIDDLE_LINE(15), BOTTOM_LINE(15), FOUR_CORNERS(15), FULL_HOUSE(30);

    final int points;

    Prize(int points) {
        this.points = points;
    }

    boolean isComplete(Ticket ticket, Set<Integer> marked) {
        return switch (this) {
            case EARLY_FIVE -> marked.size() >= 5;
            case TOP_LINE -> marked.containsAll(ticket.row(0));
            case MIDDLE_LINE -> marked.containsAll(ticket.row(1));
            case BOTTOM_LINE -> marked.containsAll(ticket.row(2));
            case FOUR_CORNERS -> {
                List<Integer> top = ticket.row(0);
                List<Integer> bottom = ticket.row(2);
                yield marked.containsAll(List.of(top.getFirst(), top.getLast(), bottom.getFirst(), bottom.getLast()));
            }
            case FULL_HOUSE -> marked.containsAll(ticket.numbers());
        };
    }
}
