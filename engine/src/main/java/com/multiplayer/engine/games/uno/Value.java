package com.multiplayer.engine.games.uno;

public enum Value {
    ZERO, ONE, TWO, THREE, FOUR, FIVE, SIX, SEVEN, EIGHT, NINE,
    SKIP, REVERSE, DRAW_TWO, WILD, WILD_DRAW_FOUR;

    boolean isWild() {
        return this == WILD || this == WILD_DRAW_FOUR;
    }

    /** What this card is worth to the round winner when left in an opponent's hand. */
    int points() {
        if (isWild()) return 50;
        return ordinal() <= NINE.ordinal() ? ordinal() : 20;
    }
}
