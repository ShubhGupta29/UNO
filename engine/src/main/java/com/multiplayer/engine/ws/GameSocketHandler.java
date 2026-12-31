package com.multiplayer.engine.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.multiplayer.engine.core.EngineSettings;
import com.multiplayer.engine.core.GameException;
import com.multiplayer.engine.core.Lobby;
import com.multiplayer.engine.core.LobbyManager;
import com.multiplayer.engine.core.LobbyMessages;
import com.multiplayer.engine.core.LobbyMessages.*;
import org.springframework.stereotype.Component;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.TextWebSocketHandler;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Turns JSON into typed messages and hands them to the right lobby. Holds no game logic. */
@Component
public class GameSocketHandler extends TextWebSocketHandler {
    private final Map<String, ClientConnection> connections = new ConcurrentHashMap<>();
    private final LobbyManager lobbies;
    private final ObjectMapper json;
    private final EngineSettings settings;

    public GameSocketHandler(LobbyManager lobbies, ObjectMapper json, EngineSettings settings) {
        this.settings = settings;
        this.lobbies = lobbies;
        this.json = json;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        connections.put(session.getId(), new ClientConnection(session, json, settings.maxMessagesPerSecond()));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage frame) {
        ClientConnection connection = connections.get(session.getId());
        if (connection == null) return;
        String type = null;
        try {
            if (connection.overRateLimit()) throw new GameException("RATE_LIMITED", "Too many messages, slow down");
            JsonNode envelope = json.readTree(frame.getPayload());
            type = envelope.path("type").asText(null);
            if (type == null) throw new GameException("BAD_MESSAGE", "Message needs a type");
            route(connection, parse(connection.lobby, type, envelope.path("data")));
        } catch (GameException e) {
            connection.send(new LobbyMessages.Error(e.code(), e.getMessage(), type));
        } catch (JsonProcessingException e) {
            connection.send(new LobbyMessages.Error("BAD_MESSAGE", "Message could not be read", type));
        }
    }

    private Record parse(Lobby lobby, String type, JsonNode data) throws JsonProcessingException {
        List<Class<? extends Record>> gameTypes = lobby == null ? List.of() : lobby.definition().actions();
        Class<? extends Record> target = Stream.concat(LobbyMessages.CLIENT_TYPES.stream(), gameTypes.stream())
                .filter(c -> c.getSimpleName().equals(type)).findFirst()
                .orElseThrow(() -> new GameException("UNKNOWN_TYPE", "Unknown message type"));
        return json.treeToValue(data.isObject() ? data : json.createObjectNode(), target);
    }

    private void route(ClientConnection connection, Record message) {
        switch (message) {
            case Ping ignored -> connection.send(new Pong(System.currentTimeMillis()));
            case CreateLobby m -> {
                requireNoLobby(connection);
                Lobby lobby = lobbies.create(m.gameId(), m.options());
                connection.lobby = lobby;
                lobby.join(connection, m.playerName(), "CreateLobby");
            }
            case JoinLobby m -> {
                requireNoLobby(connection);
                Lobby lobby = lobbies.byCode(m.lobbyCode());
                connection.lobby = lobby;
                lobby.join(connection, m.playerName(), "JoinLobby");
            }
            case Reconnect m -> {
                requireNoLobby(connection);
                Lobby lobby = lobbies.byToken(m.sessionToken());
                connection.lobby = lobby;
                lobby.reconnect(connection, m.sessionToken());
            }
            default -> {
                Lobby lobby = connection.lobby;
                if (lobby == null) throw new GameException("NOT_IN_LOBBY", "Join a lobby first");
                lobby.receive(connection, message);
            }
        }
    }

    private void requireNoLobby(ClientConnection connection) {
        if (connection.lobby != null) throw new GameException("ALREADY_IN_LOBBY", "Leave your current lobby first");
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        ClientConnection connection = connections.remove(session.getId());
        if (connection == null) return;
        connection.close();
        Lobby lobby = connection.lobby;
        if (lobby != null) lobby.disconnected(connection);
    }
}
