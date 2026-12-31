package com.multiplayer.engine.games.uno;

import com.multiplayer.engine.games.uno.UnoMessages.*;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** A casual UNO player. It sees only what a person in the same seat would, and slips up now and then. */
final class UnoComputer {
    private static final double WHIM = 0.1;
    private static final double CALLS_UNO = 0.85;
    private static final double SPOTS_MISSED_UNO = 0.5;
    private static final double CHALLENGES = 0.25;

    private UnoComputer() {
    }

    /** Only for the player whose turn it is. */
    static Record move(String me, UnoState state, Random random) {
        String catchable = state.unoCatchableId();
        if (catchable != null && !catchable.equals(me) && random.nextDouble() < SPOTS_MISSED_UNO) {
            return new CatchUno(catchable);
        }
        return switch (state.phase()) {
            case CHOOSE_COLOR -> new ChooseColor(favouriteColor(state.hand(), random));
            case RESPOND_DRAW_FOUR -> new RespondDrawFour(random.nextDouble() < CHALLENGES);
            case PLAY, PLAY_DRAWN -> playOrDraw(state, random);
            case ROUND_OVER -> null;
        };
    }

    private static Record playOrDraw(UnoState state, Random random) {
        List<Card> playable = state.hand().stream().filter(c -> state.playableCardIds().contains(c.id())).toList();
        if (playable.isEmpty()) return new DrawCard();
        // Saves wilds for when nothing else fits, and gets rid of expensive cards first.
        // The odd random pick keeps it unpredictable, and makes challenging its Wild Draw Four worth a try.
        Card card = random.nextDouble() < WHIM ? playable.get(random.nextInt(playable.size()))
                : playable.stream().max(Comparator.comparing((Card c) -> !c.value().isWild())
                        .thenComparing(c -> c.value().points())).orElseThrow();
        Color color = card.value().isWild() ? favouriteColor(state.hand(), random) : null;
        return new PlayCard(card.id(), color, random.nextDouble() < CALLS_UNO);
    }

    private static Color favouriteColor(List<Card> hand, Random random) {
        Map<Color, Integer> held = new EnumMap<>(Color.class);
        for (Card c : hand) if (c.color() != null) held.merge(c.color(), 1, Integer::sum);
        return held.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey)
                .orElseGet(() -> Color.values()[random.nextInt(Color.values().length)]);
    }
}
