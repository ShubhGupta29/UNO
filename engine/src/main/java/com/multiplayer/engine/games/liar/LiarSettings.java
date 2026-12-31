package com.multiplayer.engine.games.liar;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("liar")
public record LiarSettings(Duration clueTime, Duration voteTime) {
}
