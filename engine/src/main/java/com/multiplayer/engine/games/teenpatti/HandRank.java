package com.multiplayer.engine.games.teenpatti;

import java.util.Comparator;
import java.util.List;

/** What three cards are worth. A higher score wins; equal scores tie, because suits do not rank. */
public record HandRank(Type type, int score) {
    /** Weakest first. */
    public enum Type { HIGH_CARD, PAIR, COLOR, SEQUENCE, PURE_SEQUENCE, TRAIL }

    private static final int ACE = 14;

    static HandRank of(List<Card> cards) {
        List<Integer> ranks = cards.stream().map(Card::rank).sorted(Comparator.reverseOrder()).toList();
        int high = ranks.get(0), middle = ranks.get(1), low = ranks.get(2);
        boolean sameSuit = cards.stream().map(Card::suit).distinct().count() == 1;
        boolean aceLow = high == ACE && middle == 3 && low == 2;

        if (high == low) return of(Type.TRAIL, high, 0, 0);
        if (aceLow || (high == middle + 1 && middle == low + 1)) {
            // A-K-Q is the best run, A-2-3 the second best, then K-Q-J and down.
            int run = aceLow ? ACE : high == ACE ? ACE + 1 : high;
            return of(sameSuit ? Type.PURE_SEQUENCE : Type.SEQUENCE, run, 0, 0);
        }
        if (sameSuit) return of(Type.COLOR, high, middle, low);
        if (high == middle) return of(Type.PAIR, high, low, 0);
        if (middle == low) return of(Type.PAIR, low, high, 0);
        return of(Type.HIGH_CARD, high, middle, low);
    }

    private static HandRank of(Type type, int first, int second, int third) {
        return new HandRank(type, ((type.ordinal() * 16 + first) * 16 + second) * 16 + third);
    }
}
