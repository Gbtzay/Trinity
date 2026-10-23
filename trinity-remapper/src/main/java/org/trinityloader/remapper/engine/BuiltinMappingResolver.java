package org.trinityloader.remapper.engine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Resolves and extracts embedded Tiny mapping tables from classpath resources.
 */
public class BuiltinMappingResolver {
    private static final Map<String, Path> EXTRACTED_CACHE = new ConcurrentHashMap<>();

    public static Path getOrExtractMapping(String mcVersion) throws IOException {
        String customPath = System.getProperty("trinity.mappings");
        if (customPath != null && !customPath.isBlank()) {
            Path p = Path.of(customPath);
            if (Files.exists(p)) {
                return p;
            }
        }

        String version = (mcVersion == null || mcVersion.isBlank()) ? "1.21.1" : mcVersion.trim();
        Path cached = EXTRACTED_CACHE.get(version);
        if (cached != null && Files.exists(cached)) {
            return cached;
        }

        String resourceName = "mappings/" + version + "-intermediary-to-mojmap.tiny";
        InputStream stream = BuiltinMappingResolver.class.getClassLoader().getResourceAsStream(resourceName);
        if (stream == null) {
            // Fallback to default 1.21.1 resource
            resourceName = "mappings/1.21.1-intermediary-to-mojmap.tiny";
            stream = BuiltinMappingResolver.class.getClassLoader().getResourceAsStream(resourceName);
        }

        if (stream == null) {
            throw new IOException("Cannot locate builtin mapping resource for version: " + version);
        }

        try (InputStream is = stream) {
            Path tempDir = Path.of(System.getProperty("java.io.tmpdir"), "trinity", "mappings");
            Files.createDirectories(tempDir);
            // Size-suffixed name so updated embedded mappings are re-extracted
            // instead of being shadowed by a stale temp file.
            long resourceSize = is.available();
            Path target = tempDir.resolve(version + "-" + resourceSize + "-intermediary-to-mojmap.tiny");

            Files.copy(is, target, StandardCopyOption.REPLACE_EXISTING);
            EXTRACTED_CACHE.put(version, target);
            return target;
        }
    }
}
