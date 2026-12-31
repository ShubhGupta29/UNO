package com.multiplayer.engine.games.liar;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameDefinition;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;

@Component
public class LiarDefinition implements GameDefinition {
    /** Genre to pairs of similar words. One of each pair is the liar's. */
    static final Map<String, List<List<String>>> WORDS = readWords();

    private final LiarSettings settings;
    private final SecureRandom random = new SecureRandom();

    public LiarDefinition(LiarSettings settings) {
        this.settings = settings;
    }

    @Override
    public String id() {
        return "liar";
    }

    @Override
    public int minPlayers() {
        return 3;
    }

    @Override
    public int maxPlayers() {
        return 10;
    }

    @Override
    public List<Class<? extends Record>> actions() {
        return LiarMessages.ACTIONS;
    }

    /** The game is people reading each other, so computers have no part in it. */
    @Override
    public boolean computersAllowed(JsonNode options) {
        return false;
    }

    /** Option genre: a key of liar-words.json. Left out, every round takes a random one. */
    @Override
    public Game create(List<String> playerIds, JsonNode options, GameContext context) {
        return new LiarGame(playerIds, options.path("genre").asText(LiarGame.ANY), WORDS, settings, random, context);
    }

    private static Map<String, List<List<String>>> readWords() {
        try (InputStream in = LiarDefinition.class.getResourceAsStream("/liar-words.json")) {
            return new ObjectMapper().readValue(in, new TypeReference<>() {});
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
