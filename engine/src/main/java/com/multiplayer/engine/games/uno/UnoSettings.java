package com.multiplayer.engine.games.uno;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("uno")
public record UnoSettings(Duration turnTime, Duration nextRoundDelay) {
}
