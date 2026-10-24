package org.trinityloader.runtime.neoforge.loader;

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
import net.fabricmc.loader.api.Version;
import net.fabricmc.loader.api.metadata.ModMetadata;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

/**
 * Trinity's implementation of the FabricLoader shim, backed by the bootstrap
 * result (resolved mod metadata) and Trinity's tiny mapping index.
 */
public final class TrinityLoaderImpl implements FabricLoader {
    private final EnvType envType;
    private final Path gameDir;
    private final Map<String, ModContainer> containers;
    private final MappingResolver mappingResolver;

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
    public EnvType getEnvironmentType() {
        return envType;
    }

    @Override
    public Path getGameDir() {
        return gameDir;
    }

    @Override
    public Path getConfigDir() {
        return gameDir.resolve("config");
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
        public String mapClassName(String fromNamespace, String toNamespace, String className) {
            Objects.requireNonNull(className, "className must not be null");
            if ("intermediary".equals(fromNamespace) && "named".equals(toNamespace)) {
                String mapped = index.remapClass(className.replace('.', '/'));
                if (mapped != null) {
                    return mapped.replace('/', '.');
                }
            }
            return className;
        }

        @Override
        public String unmapClassName(String targetNamespace, String className) {
            return mapClassName("intermediary", targetNamespace, className);
        }
    }
}
