package com.multiplayer.engine.games.uno;

import java.util.List;
import java.util.Map;

/** UNO's own messages. On the wire each is {"type": simple name, "data": fields}. */
public final class UnoMessages {
    private UnoMessages() {
    }

    // ---- client -> server ----
    /** chosenColor is required for wild cards. callUno says "UNO" along with the play. */
    public record PlayCard(Integer cardId, Color chosenColor, boolean callUno) {}
    public record DrawCard() {}
    /** Only after drawing a playable card you would rather keep. */
    public record PassTurn() {}
    /** Only when the round opens on a Wild. */
    public record ChooseColor(Color color) {}
    /** Answer to a Wild Draw Four: true to challenge, false to take the cards. */
    public record RespondDrawFour(Boolean challenge) {}
    public record CallUno() {}
    public record CatchUno(String playerId) {}

    static final List<Class<? extends Record>> ACTIONS = List.of(PlayCard.class, DrawCard.class, PassTurn.class,
            ChooseColor.class, RespondDrawFour.class, CallUno.class, CatchUno.class);

    // ---- server -> client ----
    public enum Phase {
        /** Round opened on a Wild; the current player picks the color. */
        CHOOSE_COLOR,
        /** Play a card or draw. */
        PLAY,
        /** Just drew a playable card: play that card or pass. */
        PLAY_DRAWN,
        /** Facing a Wild Draw Four: challenge or accept. */
        RESPOND_DRAW_FOUR,
        /** Waiting for the next round. */
        ROUND_OVER
    }

    public enum DrawReason { TURN, DRAW_TWO, DRAW_FOUR, CHALLENGE_WON, CHALLENGE_LOST, UNO_PENALTY }

    /** positions means play goes on after the first player is out, until everyone has a place. */
    public record RoundStarted(int round, boolean positions, String dealerId, Card topCard, Color color, int direction,
                               Map<String, Integer> cardCounts) {}
    /** Private: your full hand. drawn lists what was just added. */
    public record Hand(List<Card> cards, List<Card> drawn) {}
    public record TurnStarted(String playerId, Phase phase, long turnMs) {}
    /** Private: what you may do now. */
    public record YourTurn(Phase phase, List<Integer> playableCardIds, boolean canDraw) {}
    public record CardPlayed(String playerId, Card card, Color color, int cardsLeft) {}
    /** Public: how many, never which. */
    public record CardsDrawn(String playerId, int count, DrawReason reason, int cardsLeft) {}
    public record TurnPassed(String playerId) {}
    public record PlayerSkipped(String playerId) {}
    /** 1 is seating order, -1 is reversed. */
    public record DirectionChanged(int direction) {}
    public record ColorChosen(String playerId, Color color) {}
    /** success means the Wild Draw Four was illegal and its player takes the cards. */
    public record ChallengeResult(String challengerId, String offenderId, boolean success) {}
    public record UnoCalled(String playerId) {}
    public record UnoCaught(String playerId, String caughtById) {}
    public record DeckReshuffled(int drawPileCount) {}
    public record RoundOver(String winnerId, int points, Map<String, Integer> scores,
                            Map<String, List<Card>> hands, long nextRoundMs) {}
    /** Out of cards in a game for places. place 1 is the winner. */
    public record PlayerFinished(String playerId, int place) {}
    /** places runs from first to last in a game for places, and is empty in a game for points. */
    public record GameOver(String winnerId, Map<String, Integer> scores, List<String> places) {}

    public record PlayerState(String playerId, int cardCount, int score) {}

    /** The "game" part of State. players are those still holding cards. hand and playableCardIds are the receiving player's own. */
    public record UnoState(int round, Phase phase, String currentPlayerId, int direction, Card topCard, Color color,
                           int drawPileCount, String unoCatchableId, int targetScore, boolean positions, List<String> places,
                           List<PlayerState> players,
                           List<Card> hand, List<Integer> playableCardIds, boolean canDraw) {}
}
