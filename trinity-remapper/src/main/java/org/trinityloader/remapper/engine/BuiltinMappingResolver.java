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
 * The full intermediary-to-Mojmap mapping (generated at build time from
 * Fabric's intermediary plus Mojang's official mappings) is preferred; the
 * small hand-maintained subset remains as the offline fallback.
 */
public class BuiltinMappingResolver {
    private static final Map<String, Path> EXTRACTED_CACHE = new ConcurrentHashMap<>();
    private static volatile String lastSignature;

    public static Path getOrExtractMapping(String mcVersion) throws IOException {
        String customPath = System.getProperty("trinity.mappings");
        if (customPath != null && !customPath.isBlank()) {
            Path p = Path.of(customPath);
            if (Files.exists(p)) {
                lastSignature = signatureOf(p);
                return p;
            }
        }

        String version = (mcVersion == null || mcVersion.isBlank()) ? "1.21.1" : mcVersion.trim();
        Path cached = EXTRACTED_CACHE.get(version);
        if (cached != null && Files.exists(cached)) {
            return cached;
        }

        // Prefer the full generated mapping, fall back to the embedded subset.
        String resourceName = "mappings/" + version + "-intermediary-to-mojmap-full.tiny";
        InputStream stream = BuiltinMappingResolver.class.getClassLoader().getResourceAsStream(resourceName);
        if (stream == null) {
            resourceName = "mappings/" + version + "-intermediary-to-mojmap.tiny";
            stream = BuiltinMappingResolver.class.getClassLoader().getResourceAsStream(resourceName);
        }

        if (stream == null) {
            throw new IOException("Cannot locate builtin mapping resource for version: " + version);
        }

        synchronized (EXTRACTED_CACHE) {
            // Re-check after acquiring the lock: a concurrent caller may have
            // completed the extraction meanwhile.
            cached = EXTRACTED_CACHE.get(version);
            if (cached != null && Files.exists(cached)) {
                return cached;
            }
            try (InputStream is = stream) {
                Path tempDir = Path.of(System.getProperty("java.io.tmpdir"), "trinity", "mappings");
                Files.createDirectories(tempDir);
                // Content-hash-suffixed name so updated embedded mappings are
                // re-extracted even when their byte size is unchanged.
                java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
                Path uniqueTemp = Files.createTempFile(tempDir, "mapping-", ".tmp");
                try (var out = Files.newOutputStream(uniqueTemp)) {
                    byte[] buffer = new byte[65536];
                    int read;
                    while ((read = is.read(buffer)) != -1) {
                        digest.update(buffer, 0, read);
                        out.write(buffer, 0, read);
                    }
                }
                String contentHash = java.util.HexFormat.of().formatHex(
                    digest.digest()).substring(0, 16);
                Path target = tempDir.resolve(
                    version + "-" + contentHash + "-" + lastSegment(resourceName));
                if (!Files.exists(target)) {
                    try {
                        Files.move(uniqueTemp, target,
                            StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                    } catch (IOException atomicFailed) {
                        Files.move(uniqueTemp, target, StandardCopyOption.REPLACE_EXISTING);
                    }
                } else {
                    Files.deleteIfExists(uniqueTemp);
                }
                EXTRACTED_CACHE.put(version, target);
                lastSignature = signatureOf(target);
                return target;
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new IOException("SHA-256 unavailable", e);
            }
        }
    }

    private static String lastSegment(String resourceName) {
        int slash = resourceName.lastIndexOf('/');
        return slash >= 0 ? resourceName.substring(slash + 1) : resourceName;
    }

    private static String signatureOf(Path file) {
        try {
            return Files.size(file) + "-" + Files.getLastModifiedTime(file).toMillis();
        } catch (IOException e) {
            return "unknown";
        }
    }

    /**
     * Identity of the mapping the resolver last handed out. Feeding this into
     * the remap cache version invalidates cached artifacts when the mapping
     * changes (for example after a regeneration with updated inputs).
     */
    public static String mappingSignature() {
        String signature = lastSignature;
        return signature == null ? "unresolved" : signature;
    }
}
