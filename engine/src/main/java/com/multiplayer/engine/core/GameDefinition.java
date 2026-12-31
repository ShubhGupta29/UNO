package com.multiplayer.engine.core;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/** Describes one kind of game. Register an implementation as a Spring bean and lobbies can host it. */
public interface GameDefinition {
    /** Id clients pass in CreateLobby, e.g. "uno". */
    String id();

    int minPlayers();

    int maxPlayers();

    /** Record classes of the messages players may send. The message type is the record's simple name. */
    List<Class<? extends Record>> actions();

    /** Whether computers may fill empty seats at a table with these options. */
    default boolean computersAllowed(JsonNode options) {
        return true;
    }

    /**
     * Creates a match. {@code options} is whatever the host sent in CreateLobby (may be a missing node).
     * Also called with the host's options when the lobby is created, to reject bad ones early,
     * so it must have no side effects; the match begins in {@link Game#start()}.
     */
    Game create(List<String> playerIds, JsonNode options, GameContext context);
}
