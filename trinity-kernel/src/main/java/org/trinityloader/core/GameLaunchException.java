package org.trinityloader.core;

/**
 * Raised when the configured game main class cannot be loaded or fails.
 */
public class GameLaunchException extends Exception {
    public GameLaunchException(String message) {
        super(message);
    }

    public GameLaunchException(String message, Throwable cause) {
        super(message, cause);
    }
}
