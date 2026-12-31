package com.multiplayer.engine.core;

/** A player's request was refused. The code is part of the protocol; the message is for people. */
public class GameException extends RuntimeException {
    private final String code;

    public GameException(String code, String message) {
        super(message, null, false, false);
        this.code = code;
    }

    public String code() {
        return code;
    }
}
