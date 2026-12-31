package com.multiplayer.engine.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Finds lobbies by code or session token. The only state shared between threads. */
@Component
public class LobbyManager {
    // No 0/O or 1/I, so codes can be read aloud.
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final int CODE_LENGTH = 5;

    private final Map<String, GameDefinition> definitions = new HashMap<>();
    private final Map<String, Lobby> lobbies = new ConcurrentHashMap<>();
    private final Map<String, Lobby> byToken = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();
    private final EngineSettings settings;

    public LobbyManager(List<GameDefinition> games, EngineSettings settings) {
        this.settings = settings;
        for (GameDefinition game : games) {
            if (definitions.put(game.id(), game) != null) {
                throw new IllegalStateException("Two games share the id " + game.id());
            }
            for (Class<?> action : game.actions()) {
                if (LobbyMessages.CLIENT_TYPES.stream().anyMatch(t -> t.getSimpleName().equals(action.getSimpleName()))) {
                    throw new IllegalStateException(game.id() + " redefines the lobby message " + action.getSimpleName());
                }
            }
        }
    }

    public Lobby create(String gameId, JsonNode options) {
        GameDefinition definition = gameId == null ? null : definitions.get(gameId);
        if (definition == null) throw new GameException("UNKNOWN_GAME", "No such game: " + gameId);
        JsonNode safeOptions = options == null ? MissingNode.getInstance() : options;
        definition.create(List.of(), safeOptions, NO_CONTEXT); // rejects bad options now, not at StartGame
        // Checked without a lock: a burst may overshoot by a few, which is harmless.
        if (lobbies.size() >= settings.maxLobbies()) throw new GameException("SERVER_FULL", "Too many lobbies, try later");
        while (true) {
            String code = newCode();
            Lobby lobby = new Lobby(code, definition, safeOptions, settings, this);
            if (lobbies.putIfAbsent(code, lobby) == null) return lobby;
        }
    }

    public Lobby byCode(String code) {
        Lobby lobby = code == null ? null : lobbies.get(code.strip().toUpperCase(Locale.ROOT));
        if (lobby == null) throw new GameException("LOBBY_NOT_FOUND", "No lobby with that code");
        return lobby;
    }

    public Lobby byToken(String token) {
        Lobby lobby = token == null ? null : byToken.get(token);
        if (lobby == null) throw new GameException("SESSION_EXPIRED", "That seat is no longer available");
        return lobby;
    }

    public int lobbyCount() {
        return lobbies.size();
    }

    void registerToken(String token, Lobby lobby) {
        byToken.put(token, lobby);
    }

    void forgetToken(String token) {
        byToken.remove(token);
    }

    void remove(String code) {
        lobbies.remove(code);
    }

    private String newCode() {
        StringBuilder code = new StringBuilder();
        for (int i = 0; i < CODE_LENGTH; i++) code.append(CODE_CHARS.charAt(random.nextInt(CODE_CHARS.length())));
        return code.toString();
    }

    private static final GameContext NO_CONTEXT = new GameContext() {
        @Override public void broadcast(Record message) {}
        @Override public void send(String playerId, Record message) {}
        @Override public void setTimer(Duration delay) {}
        @Override public String hostId() { return null; }
        @Override public void finish() {}
    };
}
