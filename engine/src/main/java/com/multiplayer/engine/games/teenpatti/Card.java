package com.multiplayer.engine.games.teenpatti;

import java.util.ArrayList;
import java.util.List;

/** rank is 2 to 14: 11 Jack, 12 Queen, 13 King, 14 Ace. */
public record Card(int rank, Suit suit) {
    public enum Suit { SPADES, HEARTS, CLUBS, DIAMONDS }

    static List<Card> deck() {
        List<Card> deck = new ArrayList<>();
        for (Suit suit : Suit.values()) for (int rank = 2; rank <= 14; rank++) deck.add(new Card(rank, suit));
        return deck;
    }
}
