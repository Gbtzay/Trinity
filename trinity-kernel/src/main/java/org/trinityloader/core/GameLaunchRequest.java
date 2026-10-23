package org.trinityloader.core;

import net.fabricmc.api.EnvType;

import java.nio.file.Path;
import java.util.List;
import java.util.Objects;

/**
 * Describes the game entrypoint to invoke once Trinity's bootstrap is complete.
 * {@code programArgs} are forwarded verbatim to the game main method.
 */
public record GameLaunchRequest(
    String mainClass,
    List<String> programArgs,
    EnvType envType,
    Path gameDir
) {
    public GameLaunchRequest {
        if (mainClass == null || mainClass.isBlank()) {
            throw new IllegalArgumentException("mainClass must not be blank");
        }
        programArgs = programArgs == null ? List.of() : List.copyOf(programArgs);
        Objects.requireNonNull(envType, "envType must not be null");
        Objects.requireNonNull(gameDir, "gameDir must not be null");
    }
}
