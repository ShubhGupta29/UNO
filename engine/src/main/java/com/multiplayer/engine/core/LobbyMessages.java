package com.multiplayer.engine.core;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

/** Messages every game shares. On the wire each is {"type": simple name, "data": fields}. */
public final class LobbyMessages {
    private LobbyMessages() {
    }

    // ---- client -> server ----
    public record CreateLobby(String gameId, String playerName, JsonNode options) {}
    public record JoinLobby(String lobbyCode, String playerName) {}
    public record Reconnect(String sessionToken) {}
    public record LeaveLobby() {}
    /** seats fills the table up to that many players with computers; null or absent plays with people only. */
    public record StartGame(Integer seats) {}
    /** toPlayerId makes it private; null or absent sends it to the whole lobby. */
    public record Chat(String text, String toPlayerId) {}
    public record RequestState() {}
    public record Ping() {}

    public static final List<Class<? extends Record>> CLIENT_TYPES = List.of(
            CreateLobby.class, JoinLobby.class, Reconnect.class, LeaveLobby.class,
            StartGame.class, Chat.class, RequestState.class, Ping.class);

    // ---- server -> client ----
    public enum LobbyStatus { WAITING, PLAYING }

    public enum LobbyEvent { JOINED, LEFT, DISCONNECTED, AWAY, RECONNECTED, GAME_STARTED, GAME_FINISHED }

    /** away means the computer plays for them until they come back. */
    public record PlayerInfo(String playerId, String name, boolean connected, boolean computer, boolean away) {}

    public record LobbyInfo(String lobbyCode, String gameId, LobbyStatus status, String hostId,
                            int minPlayers, int maxPlayers, boolean computersAllowed, List<PlayerInfo> players) {}

    /** Private. sessionToken is the player's secret for Reconnect. */
    public record LobbyJoined(String playerId, String sessionToken, LobbyInfo lobby, List<ChatMessage> chatHistory) {}

    public record LobbyUpdated(LobbyEvent event, String playerId, LobbyInfo lobby) {}

    /** seatKept means Reconnect with the same token still works for a while. */
    public record LobbyLeft(String lobbyCode, boolean seatKept) {}

    /** toPlayerId is null for group chat. Private messages reach only the sender and that player. */
    public record ChatMessage(String playerId, String name, String text, long sentAt, String toPlayerId) {}

    /** Private full snapshot. game is null while waiting; timerMs is null when no timer runs. */
    public record State(LobbyInfo lobby, Long timerMs, Record game) {}

    public record Pong(long serverTime) {}

    /** request is the type of the message that was refused, when known. */
    public record Error(String code, String message, String request) {}
}
