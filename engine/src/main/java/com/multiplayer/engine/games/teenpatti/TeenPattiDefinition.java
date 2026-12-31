package com.multiplayer.engine.games.teenpatti;

import com.fasterxml.jackson.databind.JsonNode;
import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameDefinition;
import com.multiplayer.engine.core.GameException;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.List;

@Component
public class TeenPattiDefinition implements GameDefinition {
    private static final int DEFAULT_HANDS = 10;
    private static final int MAX_HANDS = 50;

    private final TeenPattiSettings settings;
    private final SecureRandom random = new SecureRandom();

    public TeenPattiDefinition(TeenPattiSettings settings) {
        this.settings = settings;
    }

    @Override
    public String id() {
        return "teenpatti";
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return 6;
    }

    @Override
    public List<Class<? extends Record>> actions() {
        return TeenPattiMessages.ACTIONS;
    }

    /** Nobody can owe a computer real money. */
    @Override
    public boolean computersAllowed(JsonNode options) {
        return !cash(options);
    }

    private static boolean cash(JsonNode options) {
        return options.path("cash").asBoolean();
    }

    /**
     * Option hands: how many hands to play. It ends sooner if only one player can still pay the boot.
     * Option cash: players bet their own money at their own table, and the host deals until they stop.
     */
    @Override
    public Game create(List<String> playerIds, JsonNode options, GameContext context) {
        JsonNode chosen = options.path("hands");
        int hands = chosen.isMissingNode() || chosen.isNull() ? DEFAULT_HANDS : chosen.asInt(-1);
        if (hands < 1 || hands > MAX_HANDS) throw new GameException("BAD_OPTIONS", "hands must be 1 to " + MAX_HANDS);
        return new TeenPattiGame(playerIds, hands, cash(options), settings, random, context);
    }
}
