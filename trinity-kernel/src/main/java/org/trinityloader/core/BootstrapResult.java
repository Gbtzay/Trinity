package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.remapper.cache.RemapCacheManager;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Outcome of a successful bootstrap. Closing the result releases the game class
 * loader; mod classes stay loaded until the JVM exits.
 */
public record BootstrapResult(
    Path gameDir,
    EnvType envType,
    List<ModMetadata> mods,
    List<Path> classpathJars,
    TrinityClassLoader classLoader,
    RemapCacheManager remapCache,
    LifecycleDispatcher lifecycle,
    FabricLifecycleManager fabricLifecycle
) implements AutoCloseable {
    public BootstrapResult {
        Objects.requireNonNull(gameDir, "gameDir must not be null");
        Objects.requireNonNull(envType, "envType must not be null");
        mods = mods == null ? List.of() : List.copyOf(mods);
        classpathJars = classpathJars == null ? List.of() : List.copyOf(classpathJars);
        Objects.requireNonNull(classLoader, "classLoader must not be null");
        Objects.requireNonNull(remapCache, "remapCache must not be null");
        Objects.requireNonNull(lifecycle, "lifecycle must not be null");
        Objects.requireNonNull(fabricLifecycle, "fabricLifecycle must not be null");
    }

    public LifecycleContext context() {
        return new LifecycleContext(gameDir, envType, mods, Map.of());
    }

    @Override
    public void close() {
        try {
            classLoader.close();
        } catch (IOException ignored) {
            // The JVM is usually shutting down; nothing useful to recover here.
        }
    }
}
