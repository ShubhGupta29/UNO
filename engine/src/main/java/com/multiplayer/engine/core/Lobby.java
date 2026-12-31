package com.multiplayer.engine.core;

import com.fasterxml.jackson.databind.JsonNode;
import com.multiplayer.engine.core.LobbyMessages.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * One table of players. All state is touched only by this lobby's own thread: messages, timers and
 * disconnects are queued onto it, so they are handled strictly one at a time, in arrival order.
 */
public final class Lobby {
    private static final Logger log = LoggerFactory.getLogger(Lobby.class);
    private static final int CHAT_MAX_LENGTH = 300;
    private static final int CHAT_HISTORY = 50;
    private static final int NAME_MAX_LENGTH = 20;
    private static final List<String> COMPUTER_NAMES = List.of("Asha", "Ravi", "Meera", "Kabir", "Zoya", "Dev", "Isha",
            "Arjun", "Tara", "Rohan", "Naina", "Vikram", "Leela", "Aman", "Pooja", "Nikhil", "Sara", "Yash", "Diya", "Omar");

    private static final class Member {
        final String id = "p-" + UUID.randomUUID().toString().substring(0, 8);
        final String token = UUID.randomUUID().toString();
        final String name;
        final boolean computer;
        /** Null for a computer, and for a person who dropped out. */
        Connection connection;
        ScheduledFuture<?> removal;
        /** Left during a game: the computer plays for them until they return or the seat runs out. */
        boolean away;
        boolean thinking;

        Member(String name, boolean computer, Connection connection) {
            this.name = name;
            this.computer = computer;
            this.connection = connection;
        }

        boolean playedByComputer() {
            return computer || away;
        }
    }

    private final String code;
    private final GameDefinition definition;
    private final JsonNode options;
    private final EngineSettings settings;
    private final LobbyManager manager;
    private final ScheduledThreadPoolExecutor thread;

    private final Map<String, Member> members = new LinkedHashMap<>();
    private final Deque<ChatMessage> chat = new ArrayDeque<>();
    private String hostId;
    private Game game;
    private ScheduledFuture<?> gameTimer;
    private boolean closed;

    Lobby(String code, GameDefinition definition, JsonNode options, EngineSettings settings, LobbyManager manager) {
        this.code = code;
        this.definition = definition;
        this.options = options;
        this.settings = settings;
        this.manager = manager;
        this.thread = new ScheduledThreadPoolExecutor(1, r -> {
            Thread t = new Thread(r, "lobby-" + code);
            t.setDaemon(true);
            return t;
        });
        thread.setRemoveOnCancelPolicy(true);
    }

    public GameDefinition definition() {
        return definition;
    }

    // ---- entry points, callable from any thread ----

    public void join(Connection connection, String playerName, String request) {
        submit(connection, request, () -> doJoin(connection, playerName));
    }

    public void reconnect(Connection connection, String token) {
        submit(connection, "Reconnect", () -> doReconnect(connection, token));
    }

    public void receive(Connection connection, Record message) {
        submit(connection, message.getClass().getSimpleName(), () -> doReceive(connection, message));
    }

    public void disconnected(Connection connection) {
        submit(null, null, () -> doDisconnect(connection));
    }

    private void submit(Connection sender, String request, Runnable task) {
        try {
            thread.execute(() -> run(sender, request, task));
        } catch (RejectedExecutionException e) {
            if (sender != null) {
                sender.unseat();
                sender.send(new LobbyMessages.Error("LOBBY_NOT_FOUND", "This lobby has closed", request));
            }
        }
    }

    /** Nothing a single message or timer does may kill the lobby thread. */
    private void run(Connection sender, String request, Runnable task) {
        try {
            task.run();
            wakeComputers();
        } catch (GameException e) {
            if (sender != null) sender.send(new LobbyMessages.Error(e.code(), e.getMessage(), request));
            else log.warn("Lobby {}: {} refused with {}", code, request, e.code());
        } catch (Exception e) {
            log.error("Lobby {} failed handling {}", code, request, e);
            if (sender != null) {
                sender.send(new LobbyMessages.Error("SERVER_ERROR", "Something went wrong", request));
            }
        }
    }

    // ---- everything below runs on the lobby thread ----

    private void doJoin(Connection connection, String playerName) {
        try {
            if (closed) throw new GameException("LOBBY_NOT_FOUND", "This lobby has closed");
            String name = playerName == null ? "" : playerName.strip();
            if (name.isEmpty() || name.length() > NAME_MAX_LENGTH) {
                throw new GameException("BAD_NAME", "Name must be 1 to " + NAME_MAX_LENGTH + " characters");
            }
            if (game != null) throw new GameException("GAME_IN_PROGRESS", "This game has already started. To return to your seat, use the same browser and name");
            if (people().size() >= definition.maxPlayers()) throw new GameException("LOBBY_FULL", "This lobby is full");
            if (people().stream().anyMatch(m -> m.name.equalsIgnoreCase(name))) {
                throw new GameException("NAME_TAKEN", "Someone here already uses that name");
            }
            // Computers left over from the last match give way to people.
            members.values().removeIf(m -> m.computer && m.name.equalsIgnoreCase(name));
            if (members.size() >= definition.maxPlayers()) removeComputer();
            Member member = new Member(name, false, connection);
            members.put(member.id, member);
            manager.registerToken(member.token, this);
            if (hostId == null) hostId = member.id;
            welcome(member);
            announce(LobbyEvent.JOINED, member);
        } catch (GameException e) {
            connection.unseat();
            if (people().isEmpty()) close();
            throw e;
        }
    }

    private void doReconnect(Connection connection, String token) {
        Member member = people().stream().filter(m -> m.token.equals(token)).findFirst().orElse(null);
        if (member == null) {
            connection.unseat();
            throw new GameException("SESSION_EXPIRED", "That seat is no longer available");
        }
        if (member.connection != null) {
            member.connection.unseat();
            member.connection.close();
        }
        if (member.removal != null) member.removal.cancel(false);
        member.removal = null;
        member.away = false;
        member.connection = connection;
        welcome(member);
        sendState(member);
        announce(LobbyEvent.RECONNECTED, member);
    }

    private void welcome(Member member) {
        member.connection.send(new LobbyJoined(member.id, member.token, info(), chatVisibleTo(member)));
    }

    private void doReceive(Connection connection, Record message) {
        Member member = memberOf(connection);
        if (member == null) throw new GameException("NOT_IN_LOBBY", "Join a lobby first");
        switch (message) {
            case LeaveLobby ignored -> {
                connection.unseat();
                connection.send(new LobbyLeft(code, game != null));
                member.connection = null;
                stepAway(member);
            }
            case StartGame s -> startGame(member, s.seats());
            case Chat c -> chat(member, c.text(), c.toPlayerId());
            case RequestState ignored -> sendState(member);
            default -> {
                if (game == null) throw new GameException("GAME_NOT_STARTED", "The game has not started");
                game.onAction(member.id, message);
            }
        }
    }

    private void startGame(Member member, Integer seats) {
        if (!member.id.equals(hostId)) throw new GameException("NOT_HOST", "Only the host can start the game");
        if (game != null) throw new GameException("GAME_IN_PROGRESS", "The game has already started");
        if (seats != null && (seats < definition.minPlayers() || seats > definition.maxPlayers())) {
            throw new GameException("BAD_OPTIONS",
                    "seats must be " + definition.minPlayers() + " to " + definition.maxPlayers());
        }
        int computers = seats == null ? 0 : Math.max(0, seats - people().size());
        if (computers > 0 && !definition.computersAllowed(options)) {
            throw new GameException("BAD_OPTIONS", "This table is for people only");
        }
        // Players who are mid-reconnect keep their seat, but do not count towards the minimum.
        long connected = people().stream().filter(m -> m.connection != null).count();
        if (connected + computers < definition.minPlayers()) {
            throw new GameException("NOT_ENOUGH_PLAYERS", "Needs at least " + definition.minPlayers() + " players");
        }
        seatComputers(computers);
        game = definition.create(List.copyOf(members.keySet()), options, new LobbyGameContext());
        announce(LobbyEvent.GAME_STARTED, member);
        game.start();
    }

    private List<Member> people() {
        return members.values().stream().filter(m -> !m.computer).toList();
    }

    /** Adds or removes computers until there are exactly this many; the rest keep their seats between matches. */
    private void seatComputers(int wanted) {
        int seated = members.size() - people().size();
        for (; seated > wanted; seated--) removeComputer();
        for (int i = 0; seated < wanted; i++) {
            int lap = i / COMPUTER_NAMES.size();
            String name = COMPUTER_NAMES.get(i % COMPUTER_NAMES.size()) + (lap == 0 ? "" : " " + (lap + 1));
            if (members.values().stream().anyMatch(m -> m.name.equalsIgnoreCase(name))) continue;
            Member computer = new Member(name, true, null);
            members.put(computer.id, computer);
            seated++;
        }
    }

    private void removeComputer() {
        members.values().stream().filter(m -> m.computer).reduce((a, b) -> b).ifPresent(m -> members.remove(m.id));
    }

    /** Gives every computer, or computer standing in for someone, that has something to do a moment to think, then lets it act on what is true by then. */
    private void wakeComputers() {
        if (game == null) return;
        for (Member m : members.values()) {
            if (!m.playedByComputer() || m.thinking || game.computerMove(m.id) == null) continue;
            m.thinking = true;
            long think = settings.computerThinkTime().toMillis();
            schedule(Duration.ofMillis(think + ThreadLocalRandom.current().nextLong(think + 1)), () -> {
                m.thinking = false;
                Record move = game == null || !m.playedByComputer() || !members.containsKey(m.id) ? null : game.computerMove(m.id);
                if (move != null) game.onAction(m.id, move);
            });
        }
    }

    private void chat(Member member, String rawText, String toPlayerId) {
        String text = rawText == null ? "" : rawText.strip();
        if (text.isEmpty() || text.length() > CHAT_MAX_LENGTH) {
            throw new GameException("BAD_CHAT", "Chat must be 1 to " + CHAT_MAX_LENGTH + " characters");
        }
        Member recipient = toPlayerId == null ? null : members.get(toPlayerId);
        if (toPlayerId != null && (recipient == null || recipient == member)) {
            throw new GameException("UNKNOWN_PLAYER", "That player is not here");
        }
        if (recipient != null && recipient.computer) {
            throw new GameException("UNKNOWN_PLAYER", "Computer players do not chat");
        }
        ChatMessage message = new ChatMessage(member.id, member.name, text, System.currentTimeMillis(), toPlayerId);
        chat.addLast(message);
        if (chat.size() > CHAT_HISTORY) chat.removeFirst();
        if (recipient == null) {
            broadcast(message);
        } else {
            member.connection.send(message);
            if (recipient.connection != null) recipient.connection.send(message); // else they get it on reconnect
        }
    }

    private List<ChatMessage> chatVisibleTo(Member member) {
        return chat.stream().filter(m -> m.toPlayerId() == null
                || m.toPlayerId().equals(member.id) || m.playerId().equals(member.id)).toList();
    }

    private void doDisconnect(Connection connection) {
        Member member = memberOf(connection);
        if (member == null) return; // already left, or replaced by a newer connection
        member.connection = null;
        member.removal = schedule(settings.reconnectGrace(), () -> stepAway(member));
        announce(LobbyEvent.DISCONNECTED, member);
    }

    /** During a game the seat is kept and the computer plays it; otherwise they simply leave. */
    private void stepAway(Member member) {
        if (game == null) {
            remove(member);
            return;
        }
        member.away = true;
        member.removal = schedule(settings.rejoinGrace(), () -> remove(member));
        if (member.id.equals(hostId)) {
            people().stream().filter(m -> m.connection != null).findFirst().ifPresent(m -> hostId = m.id);
        }
        announce(LobbyEvent.AWAY, member);
    }

    private void remove(Member member) {
        if (members.remove(member.id) == null) return;
        if (member.removal != null) member.removal.cancel(false);
        manager.forgetToken(member.token);
        if (people().isEmpty()) {
            close();
            return;
        }
        if (member.id.equals(hostId)) {
            hostId = people().stream().filter(m -> m.connection != null).findFirst()
                    .orElseGet(() -> people().getFirst()).id;
        }
        announce(LobbyEvent.LEFT, member);
        if (game != null) game.onPlayerRemoved(member.id);
    }

    private void close() {
        closed = true;
        game = null; // computers still thinking then do nothing
        cancelGameTimer();
        manager.remove(code);
        thread.shutdown();
        log.info("Lobby {} closed", code);
    }

    private void cancelGameTimer() {
        if (gameTimer != null) gameTimer.cancel(false);
        gameTimer = null;
    }

    private ScheduledFuture<?> schedule(Duration delay, Runnable task) {
        return thread.schedule(() -> run(null, "timer", task), delay.toMillis(), TimeUnit.MILLISECONDS);
    }

    private Member memberOf(Connection connection) {
        return members.values().stream().filter(m -> m.connection == connection).findFirst().orElse(null);
    }

    private void sendState(Member member) {
        Long timerMs = gameTimer == null ? null : Math.max(0, gameTimer.getDelay(TimeUnit.MILLISECONDS));
        member.connection.send(new State(info(), timerMs, game == null ? null : game.stateFor(member.id)));
    }

    private void announce(LobbyEvent event, Member member) {
        broadcast(new LobbyUpdated(event, member == null ? null : member.id, info()));
    }

    private void broadcast(Record message) {
        for (Member m : members.values()) {
            if (m.connection != null) m.connection.send(message);
        }
    }

    private LobbyInfo info() {
        List<PlayerInfo> players = new ArrayList<>();
        for (Member m : members.values()) players.add(new PlayerInfo(m.id, m.name, m.computer || m.connection != null, m.computer, m.away));
        return new LobbyInfo(code, definition.id(), game == null ? LobbyStatus.WAITING : LobbyStatus.PLAYING,
                hostId, definition.minPlayers(), definition.maxPlayers(), definition.computersAllowed(options), players);
    }

    private final class LobbyGameContext implements GameContext {
        @Override
        public void broadcast(Record message) {
            Lobby.this.broadcast(message);
        }

        @Override
        public void send(String playerId, Record message) {
            Member member = members.get(playerId);
            if (member != null && member.connection != null) member.connection.send(message);
        }

        @Override
        public void setTimer(Duration delay) {
            cancelGameTimer();
            gameTimer = schedule(delay, () -> {
                gameTimer = null;
                game.onTimer();
            });
        }

        @Override
        public String hostId() {
            return hostId;
        }

        @Override
        public void finish() {
            cancelGameTimer();
            game = null;
            announce(LobbyEvent.GAME_FINISHED, null);
            // The next match is for whoever is here.
            for (Member m : people()) if (m.away && !closed) remove(m);
        }
    }
}
