package com.multiplayer.engine.games.uno;

import com.fasterxml.jackson.databind.JsonNode;
import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameDefinition;
import com.multiplayer.engine.core.GameException;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.List;

@Component
public class UnoDefinition implements GameDefinition {
    static final int DEFAULT_TARGET_SCORE = 500;
    private static final int MAX_TARGET_SCORE = 1000;

    private final UnoSettings settings;
    private final SecureRandom random = new SecureRandom();

    public UnoDefinition(UnoSettings settings) {
        this.settings = settings;
    }

    @Override
    public String id() {
        return "uno";
    }

    @Override
    public int minPlayers() {
        return 3;
    }

    @Override
    public int maxPlayers() {
        return 7;
    }

    @Override
    public List<Class<? extends Record>> actions() {
        return UnoMessages.ACTIONS;
    }

    /**
     * Option positions: true plays one deal on until everyone has a place.
     * Otherwise targetScore is the points that win the match; 1 makes it a single round.
     */
    @Override
    public Game create(List<String> playerIds, JsonNode options, GameContext context) {
        JsonNode target = options.path("targetScore");
        int targetScore = target.isMissingNode() || target.isNull() ? DEFAULT_TARGET_SCORE : target.asInt(-1);
        if (targetScore < 1 || targetScore > MAX_TARGET_SCORE) {
            throw new GameException("BAD_OPTIONS", "targetScore must be 1 to " + MAX_TARGET_SCORE);
        }
        return new UnoGame(playerIds, targetScore, options.path("positions").asBoolean(), settings, random, context);
    }
}
