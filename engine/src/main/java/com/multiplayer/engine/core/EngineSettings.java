package com.multiplayer.engine.core;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;
import java.util.List;

@ConfigurationProperties("engine")
public record EngineSettings(List<String> allowedOrigins, Duration reconnectGrace, Duration rejoinGrace, Duration idleTimeout, int maxLobbies,
                             int maxMessagesPerSecond, Duration computerThinkTime) {
}
