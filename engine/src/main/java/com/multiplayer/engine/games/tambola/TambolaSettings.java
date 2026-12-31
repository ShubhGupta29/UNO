package com.multiplayer.engine.games.tambola;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("tambola")
public record TambolaSettings(Duration lastClaimsTime) {
}
