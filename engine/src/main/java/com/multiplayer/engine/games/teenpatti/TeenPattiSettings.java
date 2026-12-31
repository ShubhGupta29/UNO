package com.multiplayer.engine.games.teenpatti;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

@ConfigurationProperties("teenpatti")
public record TeenPattiSettings(Duration turnTime, Duration cashTurnTime, Duration sideShowTime, Duration nextHandDelay) {
}
