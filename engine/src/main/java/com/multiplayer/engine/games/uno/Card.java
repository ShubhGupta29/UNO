package com.multiplayer.engine.games.uno;

import java.util.ArrayList;
import java.util.List;

/** color is null for wild cards. id is unique within the deck, so twin cards can be told apart. */
public record Card(int id, Color color, Value value) {

    /** The standard 108 cards, unshuffled. */
    static List<Card> deck() {
        List<Card> cards = new ArrayList<>(108);
        for (Color color : Color.values()) {
            for (Value value : Value.values()) {
                if (value.isWild()) continue;
                int copies = value == Value.ZERO ? 1 : 2;
                for (int i = 0; i < copies; i++) cards.add(new Card(cards.size(), color, value));
            }
        }
        for (int i = 0; i < 4; i++) {
            cards.add(new Card(cards.size(), null, Value.WILD));
            cards.add(new Card(cards.size(), null, Value.WILD_DRAW_FOUR));
        }
        return cards;
    }
}
