package org.trinityloader.remapper.engine;

import net.fabricmc.tinyremapper.IMappingProvider;
import net.fabricmc.tinyremapper.NonClassCopyMode;
import net.fabricmc.tinyremapper.OutputConsumerPath;
import net.fabricmc.tinyremapper.TinyRemapper;
import net.fabricmc.tinyremapper.TinyUtils;
import org.trinityloader.remapper.cache.RemapCacheManager;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Bytecode remapping engine integrating TinyRemapper.
 * Translates Fabric mods compiled with Intermediary mappings to Mojmap bytecode.
 */
public class TrinityRemapEngine implements RemapCacheManager.RemapperAction {
    private final Path mappingsPath;
    private final String fromNamespace;
    private final String toNamespace;

    public TrinityRemapEngine() {
        this(null, "intermediary", "named");
    }

    public TrinityRemapEngine(Path mappingsPath) {
        this(mappingsPath, "intermediary", "named");
    }

    private List<Path> classpathJars = List.of();

    public TrinityRemapEngine(Path mappingsPath, String fromNamespace, String toNamespace) {
        this.mappingsPath = mappingsPath;
        this.fromNamespace = fromNamespace;
        this.toNamespace = toNamespace;
    }

    /**
     * Jars materializing the referenced classes (the game jar). TinyRemapper
     * only applies member mappings to classes it can resolve; class-name-only
     * references remap, but method/field calls need the owner materialized.
     */
    public TrinityRemapEngine withClasspathJars(List<Path> jars) {
        this.classpathJars = jars == null ? List.of() : List.copyOf(jars);
        return this;
    }

    @Override
    public void remap(Path input, Path output) throws Exception {
        if (!Files.exists(input)) {
            throw new IllegalArgumentException("Input jar does not exist: " + input);
        }

        Path effectiveMapping = mappingsPath;
        if (effectiveMapping == null || !Files.exists(effectiveMapping)) {
            try {
                effectiveMapping = BuiltinMappingResolver.getOrExtractMapping("1.21.1");
            } catch (Exception ignored) {
                // If resolving fails, effectiveMapping stays null and copyFallback is used
            }
        }

        // If no mappings are specified, or input is not a zip archive, use copy fallback
        if (effectiveMapping == null || !Files.exists(effectiveMapping) || !isZipArchive(input)) {
            copyFallback(input, output);
            return;
        }

        IMappingProvider mappingProvider = new TinyFileMappingProvider(effectiveMapping);
        TinyRemapper remapper = TinyRemapper.newRemapper()
                .withMappings(mappingProvider)
                .ignoreConflicts(true)
                .resolveMissing(true)
                .build();

        for (Path jar : classpathJars) {
            if (Files.isRegularFile(jar)) {
                remapper.readClassPath(jar);
            }
        }
        try (OutputConsumerPath outputConsumer = new OutputConsumerPath.Builder(output)
                .assumeArchive(true)
                .build()) {
            // FIX_META_INF strips signature digests and .SF/.RSA files from the
            // copied manifest: remapped class bytes break signed-jar digests,
            // and the JVM then refuses to load any class from the output jar
            // (SHA-256 digest error).
            outputConsumer.addNonClassFiles(input, NonClassCopyMode.FIX_META_INF, remapper);
            remapper.readInputs(input);
            remapper.apply(outputConsumer);
        } finally {
            remapper.finish();
        }
    }

    private boolean isZipArchive(Path file) {
        try (InputStream is = Files.newInputStream(file)) {
            byte[] magic = new byte[4];
            int read = is.read(magic);
            if (read < 4) {
                return false;
            }
            return magic[0] == 0x50 && magic[1] == 0x4B; // PK header
        } catch (Exception e) {
            return false;
        }
    }

    private void copyFallback(Path input, Path output) throws IOException {
        Path parent = output.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.copy(input, output, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    public Path getMappingsPath() {
        return mappingsPath;
    }

    public String getFromNamespace() {
        return fromNamespace;
    }

    public String getToNamespace() {
        return toNamespace;
    }
}
