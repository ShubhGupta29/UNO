package com.multiplayer.engine.ws;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.multiplayer.engine.core.Connection;
import com.multiplayer.engine.core.Lobby;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;

import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * Sends to one client from its own writer thread. A WebSocketSession must not be written by two threads
 * at once, and a slow client must not hold up its lobby; the queue solves both.
 */
class ClientConnection implements Connection {
    private static final Logger log = LoggerFactory.getLogger(ClientConnection.class);
    private static final int MAX_QUEUED = 256;

    private final WebSocketSession session;
    private final ObjectMapper json;
    private final BlockingQueue<TextMessage> outbox = new LinkedBlockingQueue<>(MAX_QUEUED);
    private final Thread writer;
    private final int maxMessagesPerSecond;

    /** Set by the socket thread, cleared by the lobby thread. */
    volatile Lobby lobby;

    // Only the socket thread uses these.
    private long windowStart;
    private int windowCount;

    ClientConnection(WebSocketSession session, ObjectMapper json, int maxMessagesPerSecond) {
        this.maxMessagesPerSecond = maxMessagesPerSecond;
        this.session = session;
        this.json = json;
        this.writer = Thread.ofPlatform().daemon().name("writer-" + session.getId()).start(this::writeLoop);
    }

    @Override
    public void send(Record message) {
        try {
            String text = json.writeValueAsString(Map.of("type", message.getClass().getSimpleName(), "data", message));
            if (!outbox.offer(new TextMessage(text))) {
                log.warn("Client {} is too slow, closing", session.getId());
                close();
            }
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Cannot serialize " + message.getClass().getSimpleName(), e);
        }
    }

    private void writeLoop() {
        try {
            while (session.isOpen()) session.sendMessage(outbox.take());
        } catch (InterruptedException e) {
            // connection closed
        } catch (Exception e) {
            log.debug("Write to {} failed", session.getId(), e);
        }
        closeSession(); // on this thread, because closing can block on a dead client
    }

    private void closeSession() {
        try {
            session.close(CloseStatus.NORMAL);
        } catch (Exception e) {
            log.debug("Closing {} failed", session.getId(), e);
        }
    }

    @Override
    public void close() {
        writer.interrupt();
    }

    @Override
    public void unseat() {
        lobby = null;
    }

    boolean overRateLimit() {
        long now = System.nanoTime();
        if (windowCount == 0 || now - windowStart > 1_000_000_000L) {
            windowStart = now;
            windowCount = 0;
        }
        return ++windowCount > maxMessagesPerSecond;
    }
}
