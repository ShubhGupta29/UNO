package com.multiplayer.engine.games.tambola;

import com.fasterxml.jackson.databind.JsonNode;
import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameDefinition;
import com.multiplayer.engine.core.GameException;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.time.Duration;
import java.util.List;

@Component
public class TambolaDefinition implements GameDefinition {
    private static final int MIN_CALL_SECONDS = 2;
    private static final int MAX_CALL_SECONDS = 15;

    private final TambolaSettings settings;
    private final SecureRandom random = new SecureRandom();

    public TambolaDefinition(TambolaSettings settings) {
        this.settings = settings;
    }

    @Override
    public String id() {
        return "tambola";
    }

    @Override
    public int minPlayers() {
        return 2;
    }

    @Override
    public int maxPlayers() {
        return 20;
    }

    @Override
    public List<Class<? extends Record>> actions() {
        return TambolaMessages.ACTIONS;
    }

    /** Option callSeconds: time between numbers. */
    @Override
    public Game create(List<String> playerIds, JsonNode options, GameContext context) {
        JsonNode chosen = options.path("callSeconds");
        Duration callTime = settings.callTime();
        if (!chosen.isMissingNode() && !chosen.isNull()) {
            int seconds = chosen.asInt(-1);
            if (seconds < MIN_CALL_SECONDS || seconds > MAX_CALL_SECONDS) {
                throw new GameException("BAD_OPTIONS",
                        "callSeconds must be " + MIN_CALL_SECONDS + " to " + MAX_CALL_SECONDS);
            }
            callTime = Duration.ofSeconds(seconds);
        }
        return new TambolaGame(playerIds, callTime, settings, random, context);
    }
}
