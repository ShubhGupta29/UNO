package com.multiplayer.engine.games.tambola;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** callTime is used when the host does not choose a speed. */
@ConfigurationProperties("tambola")
public record TambolaSettings(Duration firstCallDelay, Duration callTime, Duration lastClaimsTime) {
}
