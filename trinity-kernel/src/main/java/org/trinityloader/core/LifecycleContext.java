package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.trinityloader.common.model.ModMetadata;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable snapshot handed to lifecycle listeners at each phase.
 */
public record LifecycleContext(
    Path gameDir,
    EnvType envType,
    List<ModMetadata> mods,
    Map<String, Object> attributes
) {
    public LifecycleContext {
        Objects.requireNonNull(gameDir, "gameDir must not be null");
        Objects.requireNonNull(envType, "envType must not be null");
        mods = mods == null ? List.of() : List.copyOf(mods);
        attributes = attributes == null ? Map.of() : Map.copyOf(attributes);
    }

    public LifecycleContext(Path gameDir, EnvType envType) {
        this(gameDir, envType, List.of(), Map.of());
    }

    public Object attribute(String key) {
        return attributes.get(key);
    }
}
