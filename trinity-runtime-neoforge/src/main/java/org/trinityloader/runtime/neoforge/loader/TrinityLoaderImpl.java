package org.trinityloader.runtime.neoforge.loader;

import java.io.File;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import net.fabricmc.api.EnvType;
import net.fabricmc.loader.api.FabricLoader;
import net.fabricmc.loader.api.MappingResolver;
import net.fabricmc.loader.api.ModContainer;
import net.fabricmc.loader.api.ObjectShare;
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.entrypoint.EntrypointContainer;
import net.fabricmc.loader.api.metadata.ModMetadata;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

/**
 * Trinity's implementation of the FabricLoader shim, backed by the bootstrap
 * result (resolved mod metadata) and Trinity's tiny mapping index.
 */
public final class TrinityLoaderImpl implements FabricLoader {
    private static final String RUNTIME_NAMESPACE = "named";

    private final EnvType envType;
    private final Path gameDir;
    private final Map<String, ModContainer> containers;
    private final MappingResolver mappingResolver;
    private final ObjectShare objectShare = ObjectShare.empty();

    public TrinityLoaderImpl(EnvType envType, Path gameDir, List<ModEntry> mods,
                             TinyMappingIndex mappingIndex) {
        this.envType = Objects.requireNonNull(envType, "envType");
        this.gameDir = Objects.requireNonNull(gameDir, "gameDir").toAbsolutePath().normalize();
        this.containers = new LinkedHashMap<>();
        for (ModEntry mod : Objects.requireNonNull(mods, "mods")) {
            containers.put(mod.id(), new Container(mod));
        }
        this.mappingResolver = new TrinityMappingResolver(
            Objects.requireNonNull(mappingIndex, "mappingIndex"));
    }

    @Override
    public <T> List<T> getEntrypoints(String key, Class<T> type) {
        // Entrypoint instantiation is owned by Trinity's lifecycle manager;
        // exposing the raw instance list is not needed by current shims.
        return List.of();
    }

    @Override
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        return List.of();
    }

    @Override
    public <T> void invokeEntrypoints(String key, Class<T> type,
                                      java.util.function.Consumer<? super T> invoker) {
        // Lifecycle dispatch is handled by FabricLifecycleManager.
    }

    @Override
    public ObjectShare getObjectShare() {
        return objectShare;
    }

    @Override
    public boolean isModLoaded(String modId) {
        return containers.containsKey(Objects.requireNonNull(modId, "modId"));
    }

    @Override
    public Optional<ModContainer> getModContainer(String modId) {
        return Optional.ofNullable(containers.get(Objects.requireNonNull(modId, "modId")));
    }

    @Override
    public Collection<ModContainer> getAllMods() {
        return List.copyOf(containers.values());
    }

    @Override
    public boolean isDevelopmentEnvironment() {
        return System.getProperty("trinity.prod") == null;
    }

    @Override
    public EnvType getEnvironmentType() {
        return envType;
    }

    @Override
    public Object getGameInstance() {
        return null;
    }

    @Override
    public Path getGameDir() {
        return gameDir;
    }

    @Override
    public File getGameDirectory() {
        return gameDir.toFile();
    }

    @Override
    public Path getConfigDir() {
        return gameDir.resolve("config");
    }

    @Override
    public File getConfigDirectory() {
        return getConfigDir().toFile();
    }

    @Override
    public String[] getLaunchArguments(boolean sanitize) {
        return new String[0];
    }

    @Override
    public MappingResolver getMappingResolver() {
        return mappingResolver;
    }

    /** Container data extracted from Trinity's resolved mod metadata. */
    public record ModEntry(
        String id,
        String name,
        String version,
        Path rootPath
    ) {
        public ModEntry {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(version, "version");
            rootPath = rootPath == null ? Path.of(".") : rootPath;
        }
    }

    private record Container(ModEntry entry) implements ModContainer {
        @Override
        public ModMetadata getMetadata() {
            return new Metadata(entry);
        }

        @Override
        public Path getRootPath() {
            return entry.rootPath();
        }
    }

    private record Metadata(ModEntry entry) implements ModMetadata {
        @Override
        public String getId() {
            return entry.id();
        }

        @Override
        public String getName() {
            return entry.name();
        }

        @Override
        public Version getVersion() {
            return () -> entry.version();
        }
    }

    private record TrinityMappingResolver(TinyMappingIndex index) implements MappingResolver {
        @Override
        public Collection<String> getNamespaces() {
            return List.of("intermediary", RUNTIME_NAMESPACE);
        }

        @Override
        public String getCurrentRuntimeNamespace() {
            return RUNTIME_NAMESPACE;
        }

        @Override
        public String mapClassName(String fromNamespace, String className) {
            Objects.requireNonNull(className, "className must not be null");
            if ("intermediary".equals(fromNamespace)) {
                String mapped = index.remapClass(className.replace('.', '/'));
                if (mapped != null) {
                    return mapped.replace('/', '.');
                }
            }
            return className;
        }

        @Override
        public String unmapClassName(String targetNamespace, String className) {
            // Only the intermediary->named direction is indexed; input names
            // outside the index pass through unchanged either way.
            if (RUNTIME_NAMESPACE.equals(targetNamespace)) {
                Objects.requireNonNull(className, "className must not be null");
                String mapped = index.remapClass(className.replace('.', '/'));
                if (mapped != null) {
                    return mapped.replace('/', '.');
                }
            }
            return className;
        }

        @Override
        public String mapFieldName(String fromNamespace, String fieldName, String fieldDescriptor) {
            return fieldName;
        }

        @Override
        public String mapMethodName(String fromNamespace, String methodName, String methodDescriptor) {
            return methodName;
        }
    }
}
