package com.multiplayer.engine;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.multiplayer.engine.core.*;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Consumer;
import java.util.function.Predicate;

import static org.assertj.core.api.Assertions.assertThat;

/** Real server, real sockets. */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT, properties = {
        "uno.turn-time=5s", "uno.next-round-delay=20ms", "engine.reconnect-grace=1s", "engine.rejoin-grace=1s",
        "engine.max-messages-per-second=500", "engine.computer-think-time=2ms",
        "tambola.last-claims-time=2s",
        "teenpatti.next-hand-delay=20ms"})
@Timeout(60)
class LiveMultiplayerTest {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final HttpClient HTTP = HttpClient.newHttpClient();

    @LocalServerPort int port;
    @Autowired LobbyManager lobbies;
    private final List<Client> clients = new CopyOnWriteArrayList<>();

    /** Number calls on a timer and a race to claim: the Tambola shape, nothing like UNO's turns. */
    record NumberCalled(int number) {}
    record Claim() {}
    record ClaimWon(String playerId) {}
    record CallerState(List<Integer> called) {}

    @TestConfiguration
    static class TambolaLikeGame {
        @Bean
        GameDefinition callerGame() {
            return new GameDefinition() {
                @Override public String id() { return "caller"; }
                @Override public int minPlayers() { return 2; }
                @Override public int maxPlayers() { return 50; }
                @Override public List<Class<? extends Record>> actions() { return List.of(Claim.class); }
                @Override public Game create(List<String> ids, JsonNode options, GameContext context) {
                    return new Game() {
                        final List<Integer> called = new ArrayList<>();
                        @Override public void start() { context.setTimer(Duration.ofMillis(10)); }
                        @Override public void onTimer() {
                            called.add(called.size() + 1);
                            context.broadcast(new NumberCalled(called.size()));
                            context.setTimer(Duration.ofMillis(10));
                        }
                        @Override public void onAction(String id, Record action) {
                            if (called.size() < 5) throw new GameException("BOGUS_CLAIM", "Too early");
                            context.broadcast(new ClaimWon(id));
                            context.finish();
                        }
                        @Override public void onPlayerRemoved(String id) { }
                        @Override public Record computerMove(String id) { return null; }
                        @Override public Record stateFor(String id) { return new CallerState(List.copyOf(called)); }
                    };
                }
            };
        }
    }

    final class Client implements WebSocket.Listener {
        final String name;
        final List<JsonNode> log = new ArrayList<>();
        final CompletableFuture<Void> closed = new CompletableFuture<>();
        volatile Consumer<JsonNode> reaction = m -> { };
        WebSocket socket;
        String id, token, code;
        private final StringBuilder partial = new StringBuilder();
        private CompletableFuture<?> lastSend = CompletableFuture.completedFuture(null);

        Client(String name) {
            this.name = name;
            socket = HTTP.newWebSocketBuilder().buildAsync(URI.create("ws://localhost:" + port + "/ws"), this).join();
            clients.add(this);
        }

        synchronized void send(String type, Object... keyValues) {
            Map<String, Object> data = new HashMap<>();
            for (int i = 0; i < keyValues.length; i += 2) data.put((String) keyValues[i], keyValues[i + 1]);
            String text = JSON.valueToTree(Map.of("type", type, "data", data)).toString();
            lastSend = lastSend.thenCompose(x -> socket.sendText(text, true));
        }

        @Override
        public CompletionStage<?> onText(WebSocket ws, CharSequence data, boolean last) {
            partial.append(data);
            if (last) {
                try {
                    JsonNode message = JSON.readTree(partial.toString());
                    partial.setLength(0);
                    synchronized (log) {
                        log.add(message);
                        log.notifyAll();
                    }
                    reaction.accept(message);
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }
            ws.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onClose(WebSocket ws, int status, String reason) {
            closed.complete(null);
            return null;
        }

        JsonNode await(String type) { return await(type, d -> true); }

        JsonNode await(String type, Predicate<JsonNode> test) {
            long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
            synchronized (log) {
                while (true) {
                    for (JsonNode m : log) {
                        if (m.get("type").asText().equals(type) && test.test(m.get("data"))) return m.get("data");
                    }
                    long left = TimeUnit.NANOSECONDS.toMillis(end - System.nanoTime());
                    if (left <= 0) throw new AssertionError(name + " never got " + type + ", errors: " + all("Error") + ", last: "
                            + log.subList(Math.max(0, log.size() - 5), log.size()));
                    try { log.wait(left); } catch (InterruptedException e) { throw new IllegalStateException(e); }
                }
            }
        }

        List<JsonNode> all(String type) {
            synchronized (log) {
                return log.stream().filter(m -> m.get("type").asText().equals(type)).map(m -> m.get("data")).toList();
            }
        }

        Client seated() {
            JsonNode joined = await("LobbyJoined");
            id = joined.get("playerId").asText();
            token = joined.get("sessionToken").asText();
            code = joined.get("lobby").get("lobbyCode").asText();
            return this;
        }

        /** Plays the first legal move whenever it is this client's turn. */
        Client autoplay() {
            reaction = m -> {
                if (!m.get("type").asText().equals("YourTurn")) return;
                JsonNode turn = m.get("data");
                switch (turn.get("phase").asText()) {
                    case "CHOOSE_COLOR" -> send("ChooseColor", "color", "RED");
                    case "RESPOND_DRAW_FOUR" -> send("RespondDrawFour", "challenge", true);
                    default -> {
                        if (turn.get("playableCardIds").isEmpty()) send("DrawCard");
                        else send("PlayCard", "cardId", turn.get("playableCardIds").get(0).asInt(),
                                "chosenColor", "BLUE", "callUno", true);
                    }
                }
            };
            return this;
        }
    }

    private List<Client> lobby(String game, int players, Object options) {
        List<Client> table = new ArrayList<>();
        Client host = new Client("P0");
        host.send("CreateLobby", "gameId", game, "playerName", "P0", "options", options);
        table.add(host.seated());
        for (int i = 1; i < players; i++) {
            Client c = new Client("P" + i);
            c.send("JoinLobby", "lobbyCode", host.code, "playerName", c.name);
            table.add(c.seated());
        }
        return table;
    }

    @AfterEach
    void lobbiesAreCleanedUpAfterEveryoneLeaves() throws Exception {
        clients.forEach(c -> c.socket.abort());
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while ((lobbies.lobbyCount() > 0 || engineThreads() > 0) && System.nanoTime() < end) Thread.sleep(20);
        assertThat(lobbies.lobbyCount()).isZero();
        assertThat(engineThreads()).as("leaked lobby or writer threads").isZero();
    }

    private static long engineThreads() {
        return Thread.getAllStackTraces().keySet().stream()
                .filter(t -> t.getName().startsWith("lobby-") || t.getName().startsWith("writer-")).count();
    }

    @Test
    void twentyLobbiesPlayFullUnoMatchesAtTheSameTime() {
        List<List<Client>> tables = new ArrayList<>();
        for (int i = 0; i < 20; i++) tables.add(lobby("uno", 3 + i % 5, Map.of("targetScore", 200)));
        tables.forEach(t -> t.forEach(Client::autoplay));
        tables.forEach(t -> t.getFirst().send("StartGame"));

        for (List<Client> table : tables) {
            String winner = table.getFirst().await("GameOver").get("winnerId").asText();
            List<JsonNode> plays = table.getFirst().all("CardPlayed");
            assertThat(plays).isNotEmpty();
            for (Client c : table) {
                assertThat(c.await("GameOver").get("winnerId").asText()).isEqualTo(winner);
                assertThat(c.all("CardPlayed")).as("everyone sees the same plays in the same order").isEqualTo(plays);
                assertThat(c.all("Error")).isEmpty();
            }
        }
    }

    @Test
    void handsStayPrivate() {
        List<Client> table = lobby("uno", 7, Map.of());
        table.getFirst().send("StartGame");
        Set<Integer> dealt = new HashSet<>();
        for (Client c : table) {
            c.await("TurnStarted");
            JsonNode firstHand = c.await("Hand").get("cards");
            assertThat(firstHand).hasSize(7);
            firstHand.forEach(card -> assertThat(dealt.add(card.get("id").asInt())).isTrue());
            c.all("CardsDrawn").forEach(d -> assertThat(d.has("cards")).isFalse());
            c.all("YourTurn").forEach(t -> assertThat(c.id)
                    .isEqualTo(c.all("TurnStarted").getLast().get("playerId").asText()));
        }
        Client viewer = table.get(3);
        viewer.send("RequestState");
        JsonNode game = viewer.await("State").get("game");
        assertThat(game.get("players")).hasSize(7).allSatisfy(p -> assertThat(p.has("hand")).isFalse());
        assertThat(game.get("hand")).isEqualTo(viewer.all("Hand").getLast().get("cards"));
    }

    @Test
    void droppedPlayerReconnectsToTheSameHandAndChat() {
        List<Client> table = lobby("uno", 3, Map.of());
        table.getFirst().send("StartGame");
        Client dropped = table.get(1);
        dropped.await("TurnStarted");
        table.get(2).send("Chat", "text", "<b>hello</b>");
        assertThat(dropped.await("ChatMessage").get("name").asText()).isEqualTo("P2");
        JsonNode hand = dropped.all("Hand").getLast().get("cards");
        dropped.socket.abort();
        table.getFirst().await("LobbyUpdated", d -> d.get("event").asText().equals("DISCONNECTED"));

        Client back = new Client("P1-again");
        back.send("Reconnect", "sessionToken", dropped.token);
        assertThat(back.seated().id).isEqualTo(dropped.id);
        assertThat(back.await("LobbyJoined").get("chatHistory")).hasSize(1);
        JsonNode state = back.await("State");
        assertThat(state.get("game").get("hand")).isEqualTo(hand);
        assertThat(state.get("timerMs").asLong()).isPositive();

        Client newerTab = new Client("P1-newer");
        newerTab.send("Reconnect", "sessionToken", dropped.token);
        newerTab.seated();
        back.closed.orTimeout(5, TimeUnit.SECONDS).join();
    }

    @Test
    void aPlayerWhoLeftByMistakeGetsTheirSeatBack() {
        List<Client> table = lobby("uno", 3, Map.of());
        Client host = table.getFirst(), other = table.get(1);
        host.send("StartGame");
        host.await("TurnStarted");
        host.send("LeaveLobby");
        assertThat(host.await("LobbyLeft").get("seatKept").asBoolean()).isTrue();
        JsonNode away = other.await("LobbyUpdated", d -> d.get("event").asText().equals("AWAY")).get("lobby");
        assertThat(away.get("hostId").asText()).as("someone present runs the table").isEqualTo(other.id);
        assertThat(away.get("players").get(0).get("away").asBoolean()).isTrue();

        host.send("Reconnect", "sessionToken", host.token); // the same socket, as on the home page
        JsonNode back = host.await("State");
        assertThat(back.get("lobby").get("players").get(0).get("away").asBoolean()).isFalse();
        assertThat(back.get("game").get("hand")).isNotEmpty();
        other.await("LobbyUpdated", d -> d.get("event").asText().equals("RECONNECTED"));
        host.send("RequestState");
        host.send("Chat", "text", "sorry");
        other.await("ChatMessage");
    }

    @Test
    void theComputerFinishesTheGameForSomeoneWhoLeft() {
        List<Client> table = lobby("uno", 3, Map.of("positions", true));
        table.get(0).autoplay();
        table.get(1).autoplay();
        table.getFirst().send("StartGame");
        table.get(2).await("TurnStarted");
        table.get(2).send("LeaveLobby");
        assertThat(table.getFirst().await("GameOver").get("places")).hasSizeBetween(2, 3);
        table.getFirst().await("LobbyUpdated", d -> d.get("event").asText().equals("LEFT"));
    }

    @Test
    void aCashTableSeatsPeopleOnly() {
        List<Client> table = lobby("teenpatti", 2, Map.of("cash", true));
        Client host = table.getFirst();
        host.send("StartGame", "seats", 4);
        host.await("Error", d -> d.get("message").asText().contains("people only"));
        host.send("StartGame");
        JsonNode started = host.await("LobbyUpdated", d -> d.get("event").asText().equals("GAME_STARTED"));
        assertThat(started.get("lobby").get("computersAllowed").asBoolean()).isFalse();
        assertThat(host.await("Table").get("table").get("cash").asBoolean()).isTrue();
    }

    @Test
    void sevenPeoplePlayTheLiarGame() {
        List<Client> table = lobby("liar", 7, Map.of("genre", "Films"));
        for (Client c : table) {
            c.reaction = m -> {
                if (!m.get("type").asText().equals("Table")) return;
                JsonNode t = m.get("data").get("table");
                boolean over = t.get("phase").asText().equals("RESULT");
                assertThat(over || !m.toString().contains("liarId")).as("no hint before the end").isTrue();
                if (c.id.equals(t.get("currentPlayerId").asText())) c.send("GiveClue", "text", "watched it twice");
            };
        }
        table.getFirst().send("StartGame");
        for (Client c : table) c.await("VotingBegan");
        for (Client c : table) c.send("Vote", "playerId", table.get(c == table.getFirst() ? 1 : 0).id);
        JsonNode result = table.getFirst().await("LiarRevealed").get("result");
        Map<String, Integer> held = new HashMap<>();
        for (Client c : table) held.merge(c.await("Table").get("table").get("word").asText(), 1, Integer::sum);
        assertThat(held).containsEntry(result.get("word").asText(), 6).containsEntry(result.get("liarWord").asText(), 1);
        table.getFirst().send("EndGame");
        table.get(6).await("LiarOver");
        assertThat(table).allMatch(c -> c.all("Error").isEmpty());
    }

    @Test
    void privateChatReachesOnlyTheTwoPlayers() {
        List<Client> table = lobby("uno", 3, Map.of());
        Client a = table.get(0), b = table.get(1), c = table.get(2);
        a.send("Chat", "text", "secret", "toPlayerId", b.id);
        a.send("Chat", "text", "hello all");
        for (Client x : table) x.await("ChatMessage", d -> d.get("text").asText().equals("hello all"));
        assertThat(a.all("ChatMessage")).hasSize(2);
        assertThat(b.all("ChatMessage").getFirst().get("toPlayerId").asText()).isEqualTo(b.id);
        assertThat(c.all("ChatMessage")).hasSize(1);
        a.send("Chat", "text", "x", "toPlayerId", "p-nobody");
        a.await("Error", d -> d.get("code").asText().equals("UNKNOWN_PLAYER"));

        for (Client x : List.of(b, c)) {
            Client again = new Client(x.name + "-again");
            again.send("Reconnect", "sessionToken", x.token);
            assertThat(again.await("LobbyJoined").get("chatHistory")).hasSize(x == b ? 2 : 1);
        }
    }

    @Test
    void playerWhoNeverReturnsIsRemovedAndHostMovesOn() {
        List<Client> table = lobby("uno", 3, Map.of());
        table.getFirst().send("StartGame");
        table.get(1).await("TurnStarted");
        table.getFirst().socket.abort();
        JsonNode left = table.get(1).await("LobbyUpdated", d -> d.get("event").asText().equals("LEFT"));
        assertThat(left.get("lobby").get("hostId").asText()).isEqualTo(table.get(1).id);
        table.get(1).send("LeaveLobby");
        assertThat(table.get(2).await("GameOver").get("winnerId").asText()).isEqualTo(table.get(2).id);
    }

    @Test
    void badRequestsGetErrorsAndTheConnectionSurvives() {
        List<Client> table = lobby("uno", 2, Map.of());
        Client host = table.getFirst();
        host.send("StartGame");
        host.await("Error", d -> d.get("code").asText().equals("NOT_ENOUGH_PLAYERS"));
        table.get(1).send("StartGame");
        table.get(1).await("Error", d -> d.get("code").asText().equals("NOT_HOST"));
        host.send("DrawCard");
        host.await("Error", d -> d.get("code").asText().equals("GAME_NOT_STARTED"));
        host.send("Nonsense");
        host.await("Error", d -> d.get("code").asText().equals("UNKNOWN_TYPE"));
        host.send("PlayCard", "cardId", "abc");
        host.await("Error", d -> d.get("code").asText().equals("BAD_MESSAGE"));

        Client stranger = new Client("P0");
        stranger.socket.sendText("not json", true).join();
        stranger.await("Error", d -> d.get("code").asText().equals("BAD_MESSAGE"));
        stranger.send("JoinLobby", "lobbyCode", host.code, "playerName", "p0");
        stranger.await("Error", d -> d.get("code").asText().equals("NAME_TAKEN"));
        stranger.send("CreateLobby", "gameId", "uno", "playerName", "x", "options", Map.of("targetScore", -5));
        stranger.await("Error", d -> d.get("code").asText().equals("BAD_OPTIONS"));
        for (int i = 0; i < 1200; i++) stranger.send("Ping");
        stranger.await("Error", d -> d.get("code").asText().equals("RATE_LIMITED"));
        stranger.await("Pong");
    }

    @Test
    void twentyPlayersRaceThroughTambola() {
        List<Client> table = lobby("tambola", 20, Map.of());
        for (Client c : table) {
            Set<Integer> mine = ConcurrentHashMap.newKeySet();
            c.reaction = m -> {
                JsonNode d = m.get("data");
                switch (m.get("type").asText()) {
                    case "TicketDealt" -> d.get("ticket").forEach(row -> row.forEach(n -> mine.add(n.asInt())));
                    case "CallingStarted" -> { if (c == table.getFirst()) c.send("CallNumber"); }
                    case "NumberCalled" -> {
                        if (c == table.getFirst()) c.send("CallNumber");
                        if (mine.contains(d.get("number").asInt())) c.send("MarkNumber", "number", d.get("number").asInt());
                    }
                    case "Marked" -> d.get("claimable").forEach(p -> c.send("ClaimPrize", "prize", p.asText()));
                    default -> { }
                }
            };
        }
        table.getFirst().send("StartGame");

        JsonNode over = table.getFirst().await("TambolaOver");
        int total = 0;
        for (JsonNode score : over.get("scores")) total += score.asInt();
        assertThat(total).as("each of the 100 points is won once").isEqualTo(100);
        List<JsonNode> calls = table.getFirst().all("NumberCalled");
        for (Client c : table) {
            assertThat(c.await("TambolaOver")).isEqualTo(over);
            assertThat(c.all("NumberCalled")).isEqualTo(calls);
            assertThat(c.all("TicketDealt")).as("only your own ticket").hasSize(1);
            assertThat(c.all("PrizeWon")).extracting(p -> p.get("prize").asText()).doesNotHaveDuplicates().hasSize(6);
            assertThat(c.all("Error")).allMatch(e -> Set.of("PRIZE_TAKEN", "GAME_NOT_STARTED", "ALL_CALLED").contains(e.get("code").asText()));
        }
        assertThat(table.stream().map(c -> c.all("TicketDealt").getFirst()).distinct()).hasSize(20);
    }

    @Test
    void onePersonPlaysAFullUnoTableOfComputers() {
        Client me = lobby("uno", 1, Map.of("targetScore", 200)).getFirst().autoplay();
        me.send("StartGame", "seats", 2);
        me.await("Error", d -> d.get("code").asText().equals("BAD_OPTIONS"));
        me.send("StartGame", "seats", 8);
        me.await("Error", d -> d.get("message").asText().contains("3 to 7"));
        me.send("StartGame", "seats", 7);
        JsonNode started = me.await("LobbyUpdated", d -> d.get("event").asText().equals("GAME_STARTED"));
        JsonNode players = started.get("lobby").get("players");
        assertThat(players).hasSize(7).filteredOn(p -> p.get("computer").asBoolean()).hasSize(6);
        me.send("Chat", "text", "hi", "toPlayerId", players.get(1).get("playerId").asText());
        me.await("Error", d -> d.get("code").asText().equals("UNKNOWN_PLAYER"));
        assertThat(me.await("GameOver").get("scores")).hasSize(7);
        assertThat(me.all("CardPlayed")).extracting(p -> p.get("playerId").asText()).as("everyone plays").contains(
                players.findValuesAsText("playerId").toArray(String[]::new));
    }

    @Test
    void onePersonPlaysTambolaWithNineteenComputers() {
        Client me = lobby("tambola", 1, Map.of()).getFirst();
        me.reaction = m -> {
            if (Set.of("CallingStarted", "NumberCalled").contains(m.get("type").asText())) me.send("CallNumber");
        };
        me.send("StartGame", "seats", 20);
        JsonNode over = me.await("TambolaOver");
        assertThat(over.get("scores")).hasSize(20);
        assertThat(over.get("prizes")).allSatisfy(p -> assertThat(p.get("winnerId").isNull()).isFalse());
    }

    @Test
    void onePersonPlaysTeenPattiWithFiveComputers() {
        Client me = lobby("teenpatti", 1, Map.of("hands", 5)).getFirst();
        me.reaction = m -> {
            if (!m.get("type").asText().equals("Table")) return;
            JsonNode table = m.get("data").get("table");
            for (JsonNode p : table.get("players")) {
                boolean mayShow = p.get("playerId").asText().equals(me.id) || table.get("phase").asText().equals("HAND_OVER");
                assertThat(mayShow || p.get("cards").isNull()).as("nobody else's cards during a hand").isTrue();
            }
            if (!table.get("options").isNull()) me.send("Bet", "raise", false);
        };
        me.send("StartGame", "seats", 6);
        JsonNode over = me.await("TeenPattiOver");
        int total = 0;
        for (JsonNode chips : over.get("chips")) total += chips.asInt();
        assertThat(total).isEqualTo(6 * 1000);
        assertThat(me.all("HandOver")).hasSizeBetween(1, 5);
        assertThat(me.all("Error")).isEmpty();
    }

    @Test
    void computersMakeRoomForFriendsAndNeverBecomeHost() {
        List<Client> table = lobby("uno", 2, Map.of("targetScore", 1));
        Client host = table.getFirst().autoplay(), friend = table.get(1).autoplay();
        host.send("StartGame", "seats", 7);
        host.await("LobbyUpdated", d -> d.get("event").asText().equals("GAME_FINISHED"));

        Client late = new Client("Asha"); // also a computer's name
        late.send("JoinLobby", "lobbyCode", host.code, "playerName", "Asha");
        assertThat(late.seated().await("LobbyJoined").get("lobby").get("players")).hasSize(7);
        late.autoplay();
        host.send("StartGame", "seats", 4);
        JsonNode lobby = late.await("LobbyUpdated", d -> d.get("event").asText().equals("GAME_STARTED")).get("lobby");
        assertThat(lobby.get("players")).hasSize(4).filteredOn(p -> p.get("computer").asBoolean()).hasSize(1);

        host.send("LeaveLobby");
        JsonNode left = friend.await("LobbyUpdated", d -> d.get("event").asText().equals("LEFT"));
        assertThat(left.get("lobby").get("hostId").asText()).isEqualTo(friend.id);
    }

    @Test
    void aTimerDrivenGameRunsOnTheSameCore() {
        List<Client> table = lobby("caller", 10, Map.of());
        table.getFirst().send("StartGame");
        table.get(4).await("NumberCalled", d -> d.get("number").asInt() == 5);
        table.forEach(c -> c.send("Claim"));
        String winner = table.getFirst().await("ClaimWon").get("playerId").asText();
        for (Client c : table) {
            c.await("LobbyUpdated", d -> d.get("event").asText().equals("GAME_FINISHED"));
            assertThat(c.all("ClaimWon")).as("simultaneous claims have one winner").hasSize(1);
            assertThat(c.await("ClaimWon").get("playerId").asText()).isEqualTo(winner);
        }
        table.getFirst().send("DrawCard");
        table.getFirst().await("Error", d -> d.get("code").asText().equals("UNKNOWN_TYPE"));
    }
}
