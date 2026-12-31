package com.multiplayer.engine.core;

/**
 * One running match. The lobby calls every method on its own single thread,
 * so implementations need no locks and must never block.
 */
public interface Game {
    void start();

    /** Handles a player's message. Throw {@link GameException} before changing any state to reject it. */
    void onAction(String playerId, Record action);

    /** The timer set through {@link GameContext#setTimer} ran out. */
    void onTimer();

    /** A player left for good. The game must carry on without them, or finish. */
    void onPlayerRemoved(String playerId);

    /** Everything this player is allowed to see, for a client that reconnects. */
    Record stateFor(String playerId);

    /**
     * What a computer in this seat, or standing in for a player who is away, wants to do now, or null for nothing. Asked again after every change,
     * so it must change no state itself. Decide from {@link #stateFor} so that computers cannot see hidden cards.
     */
    Record computerMove(String playerId);
}
