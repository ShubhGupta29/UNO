package com.multiplayer.engine.games.tambola;

import com.fasterxml.jackson.databind.JsonNode;
import com.multiplayer.engine.core.Game;
import com.multiplayer.engine.core.GameContext;
import com.multiplayer.engine.core.GameDefinition;
import org.springframework.stereotype.Component;

import java.security.SecureRandom;
import java.util.List;

@Component
public class TambolaDefinition implements GameDefinition {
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

    @Override
    public Game create(List<String> playerIds, JsonNode options, GameContext context) {
        return new TambolaGame(playerIds, settings, random, context);
    }
}
