package net.fabricmc.loader.api;

import java.io.File;
import java.nio.file.Path;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;

/**
 * Trinity shim of Fabric API's {@code FabricLoader}. The static instance is
 * installed after Trinity resolves dependencies. During early mixin application
 * plugins can already query the game directory and distribution in their layer.
 *
 * <p>Surface matches the real 0.16.x interface so remapped mods resolve every
 * method they reference; entrypoint lookup is served from Trinity's registry
 * when the runtime has installed one.</p>
 */
public interface FabricLoader {
    static FabricLoader getInstance() {
        FabricLoader installed = InstanceHolder.INSTANCE;
        if (installed == null && Boolean.getBoolean("trinity.earlyMixin")) {
            return InstanceHolder.Early.INSTANCE;
        }
        return installed;
    }

    /** Installs the loader instance. Runtime-internal; call once. */
    static void setInstance(FabricLoader loader) {
        InstanceHolder.INSTANCE = java.util.Objects.requireNonNull(loader, "loader");
    }

    <T> List<T> getEntrypoints(String key, Class<T> type);

    <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type);

    <T> void invokeEntrypoints(String key, Class<T> type, java.util.function.Consumer<? super T> invoker);

    ObjectShare getObjectShare();

    MappingResolver getMappingResolver();

    Optional<ModContainer> getModContainer(String modId);

    Collection<ModContainer> getAllMods();

    boolean isModLoaded(String modId);

    boolean isDevelopmentEnvironment();

    EnvType getEnvironmentType();

    Object getGameInstance();

    Path getGameDir();

    File getGameDirectory();

    Path getConfigDir();

    File getConfigDirectory();

    String[] getLaunchArguments(boolean sanitize);
}

final class InstanceHolder {
    static volatile FabricLoader INSTANCE;

    static final class Early {
        static final FabricLoader INSTANCE = new org.trinityloader.runtime.neoforge.loader.TrinityLoaderImpl(
            net.neoforged.fml.loading.FMLLoader.getDist().isClient() ? EnvType.CLIENT : EnvType.SERVER,
            net.neoforged.fml.loading.FMLPaths.GAMEDIR.get());
    }
}
