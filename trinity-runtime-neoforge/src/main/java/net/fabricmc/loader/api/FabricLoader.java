package net.fabricmc.loader.api;

import java.nio.file.Path;
import java.util.Collection;
import java.util.Optional;

import net.fabricmc.api.EnvType;

/**
 * Trinity shim of Fabric API's {@code FabricLoader}. The static instance is
 * installed by the runtime after Trinity's dependency resolution completes;
 * before that, {@link #getInstance()} throws just like the real loader.
 */
public interface FabricLoader {
    static FabricLoader getInstance() {
        return InstanceHolder.INSTANCE;
    }

    /** Installs the loader instance. Runtime-internal; call once. */
    static void setInstance(FabricLoader loader) {
        InstanceHolder.INSTANCE = java.util.Objects.requireNonNull(loader, "loader");
    }

    boolean isModLoaded(String modId);

    Optional<ModContainer> getModContainer(String modId);

    Collection<ModContainer> getAllMods();

    EnvType getEnvironmentType();

    Path getGameDir();

    Path getConfigDir();

    MappingResolver getMappingResolver();
}

final class InstanceHolder {
    static volatile FabricLoader INSTANCE;
}
