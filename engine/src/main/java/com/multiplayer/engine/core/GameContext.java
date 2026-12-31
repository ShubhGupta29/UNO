package com.multiplayer.engine.core;

import java.time.Duration;

/** What a game can ask of the lobby that hosts it. */
public interface GameContext {
    /** Sends to everyone in the lobby. Never put hidden information in here. */
    void broadcast(Record message);

    /** Sends to one player only. */
    void send(String playerId, Record message);

    /** Starts the game's single timer, replacing any previous one. */
    void setTimer(Duration delay);

    /** The player who runs the lobby right now. It moves on if they leave. */
    String hostId();

    /** Ends the match. The lobby stays open so the host can start another. */
    void finish();
}
