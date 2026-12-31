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
}
