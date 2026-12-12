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
    /** modId -> entrypoint key -> entrypoint declarations (may be Class::method). */
    private final Map<String, Map<String, List<String>>> entrypointsByMod;
    /** Classloader that can see the remapped mod classes (Trinity's game loader). */
    private final ClassLoader entrypointClassLoader;
    /** Instantiated third-party entrypoints, keyed by modId::key::declaration. */
    private final Map<String, Object> entrypointInstances = new java.util.concurrent.ConcurrentHashMap<>();

    public TrinityLoaderImpl(EnvType envType, Path gameDir, List<ModEntry> mods,
                             TinyMappingIndex mappingIndex) {
        this(envType, gameDir, mods, mappingIndex, Map.of(), TrinityLoaderImpl.class.getClassLoader());
    }

    /** Scan-time instance: no mods resolved yet, mapping lookups pass through. */
    public TrinityLoaderImpl(EnvType envType, Path gameDir) {
        this(envType, gameDir, List.of(), loadEarlyMappingIndex(),
            Map.of(), TrinityLoaderImpl.class.getClassLoader());
    }

    private static TinyMappingIndex loadEarlyMappingIndex() {
        try {
            return TinyMappingIndex.load(
                org.trinityloader.remapper.engine.BuiltinMappingResolver.getOrExtractMapping("1.21.1"));
        } catch (Exception ignored) {
            return TinyMappingIndex.empty();
        }
    }

    public TrinityLoaderImpl(EnvType envType, Path gameDir, List<ModEntry> mods,
                             TinyMappingIndex mappingIndex,
                             Map<String, Map<String, List<String>>> entrypointsByMod,
                             ClassLoader entrypointClassLoader) {
        this.envType = Objects.requireNonNull(envType, "envType");
        this.gameDir = Objects.requireNonNull(gameDir, "gameDir").toAbsolutePath().normalize();
        this.containers = new LinkedHashMap<>();
        for (ModEntry mod : Objects.requireNonNull(mods, "mods")) {
            containers.put(mod.id(), new Container(mod));
        }
        this.mappingResolver = new TrinityMappingResolver(
            Objects.requireNonNull(mappingIndex, "mappingIndex"));
        this.entrypointsByMod = Map.copyOf(entrypointsByMod);
        this.entrypointClassLoader = Objects.requireNonNull(entrypointClassLoader, "entrypointClassLoader");
    }

    @Override
    public <T> List<T> getEntrypoints(String key, Class<T> type) {
        List<T> out = new java.util.ArrayList<>();
        for (var modEntry : entrypointsByMod.entrySet()) {
            for (String declaration : modEntry.getValue().getOrDefault(key, List.of())) {
                Object instance = instantiateEntrypoint(modEntry.getKey(), key, declaration);
                if (instance != null && type.isInstance(instance)) {
                    out.add(type.cast(instance));
                }
            }
        }
        return out;
    }

    @Override
    public <T> List<EntrypointContainer<T>> getEntrypointContainers(String key, Class<T> type) {
        List<EntrypointContainer<T>> out = new java.util.ArrayList<>();
        for (var modEntry : entrypointsByMod.entrySet()) {
            ModContainer provider = containers.get(modEntry.getKey());
            if (provider == null) {
                continue;
            }
            for (String declaration : modEntry.getValue().getOrDefault(key, List.of())) {
                Object instance = instantiateEntrypoint(modEntry.getKey(), key, declaration);
                if (instance != null && type.isInstance(instance)) {
                    ModContainer container = provider;
                    out.add(new EntrypointContainer<>() {
                        @Override
                        @SuppressWarnings("unchecked")
                        public T getEntrypoint() {
                            return (T) instance;
                        }

                        @Override
                        public ModContainer getProvider() {
                            return container;
                        }
                    });
                }
            }
        }
        return out;
    }

    @Override
    public <T> void invokeEntrypoints(String key, Class<T> type,
                                      java.util.function.Consumer<? super T> invoker) {
        getEntrypoints(key, type).forEach(invoker);
    }

    /**
     * Loads and instantiates one declared entrypoint (constructor or
     * {@code Class::method} form), caching per declaration. Failures degrade
     * to a skipped entry (recorded by the caller-facing degradations log).
     */
    private Object instantiateEntrypoint(String modId, String key, String declaration) {
        String cacheKey = modId + "::" + key + "::" + declaration;
        return entrypointInstances.computeIfAbsent(cacheKey, k -> {
            try {
                if (declaration.contains("::")) {
                    int sep = declaration.indexOf("::");
                    Class<?> clazz = entrypointClassLoader.loadClass(declaration.substring(0, sep));
                    return clazz.getDeclaredMethod(declaration.substring(sep + 2));
                }
                Class<?> clazz = entrypointClassLoader.loadClass(declaration);
                return clazz.getDeclaredConstructor().newInstance();
            } catch (Throwable t) {
                org.trinityloader.core.TrinityDegradations.record(
                    "entrypoint-lookup " + declaration + " (" + key + " of " + modId + ")", t);
                // Mark as absent so computeIfAbsent does not retry every lookup.
                return ABSENT;
            }
        });
    }

    private static final Object ABSENT = new Object();

    @Override
    public ObjectShare getObjectShare() {
        return objectShare;
    }

    @Override
    public boolean isModLoaded(String modId) {
        String id = Objects.requireNonNull(modId, "modId");
        if (containers.containsKey(id)) {
            return true;
        }
        try {
            var modList = net.neoforged.fml.ModList.get();
            if (modList != null && (modList.isLoaded(id) || modList.isLoaded(id.replace('-', '_')))) {
                return true;
            }
        } catch (Throwable ignored) {
            // ModList is unavailable during early locator scanning.
        }
        return false;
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

        @Override
        public String getType() {
            return "fabric";
        }

        @Override
        public java.util.Collection<String> getProvides() {
            return java.util.List.of();
        }

        @Override
        public net.fabricmc.loader.api.metadata.ModEnvironment getEnvironment() {
            return net.fabricmc.loader.api.metadata.ModEnvironment.UNIVERSAL;
        }

        @Override
        public java.util.Collection<net.fabricmc.loader.api.metadata.ModDependency> getDependencies() {
            return java.util.List.of();
        }

        @Override
        public boolean containsCustomValue(String key) {
            return false;
        }

        @Override
        public net.fabricmc.loader.api.metadata.CustomValue getCustomValue(String key) {
            return null;
        }

        @Override
        public java.util.Map<String, net.fabricmc.loader.api.metadata.CustomValue> getCustomValues() {
            return java.util.Map.of();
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
        public String mapFieldName(String namespace, String owner, String name, String descriptor) {
            Objects.requireNonNull(name, "name must not be null");
            if ("intermediary".equals(namespace)) {
                String ownerInternal = owner == null ? "" : owner.replace('.', '/');
                return index.remapQualifiedFieldName(ownerInternal, name, descriptor == null ? "" : descriptor);
            }
            return name;
        }

        @Override
        public String mapMethodName(String namespace, String owner, String name, String descriptor) {
            Objects.requireNonNull(name, "name must not be null");
            if ("intermediary".equals(namespace)) {
                String ownerInternal = owner == null ? "" : owner.replace('.', '/');
                return index.remapQualifiedMethodName(ownerInternal, name, descriptor == null ? "" : descriptor);
            }
            return name;
        }
    }
}
