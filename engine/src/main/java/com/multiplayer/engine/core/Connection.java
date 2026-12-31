package com.multiplayer.engine.core;

/** A connected client, as the lobby sees it. */
public interface Connection {
    /** Queues a message and returns at once. Safe from any thread. */
    void send(Record message);

    void close();

    /** Called by the lobby when this connection is no longer seated in it. */
    void unseat();
}
