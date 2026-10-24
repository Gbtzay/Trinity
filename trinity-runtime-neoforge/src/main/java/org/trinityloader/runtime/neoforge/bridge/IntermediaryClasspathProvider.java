package org.trinityloader.runtime.neoforge.bridge;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import org.trinityloader.remapper.cache.RemapCacheManager;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

/**
 * Provides the intermediary-namespaced game jars the remapper needs as its
 * classpath (member mappings only resolve against hierarchies in the same
 * namespace as the mod input).
 *
 * <ul>
 *   <li>Explicit jars ({@code -Dtrinity.intermediaryGameJars}): used as-is
 *       (the dev environment ships prebuilt ones).</li>
 *   <li>Production: the located game jar is in Mojmap names (modern NeoForge
 *       production runtime), so on first launch it is remapped to intermediary
 *       with the embedded reversed mapping table and cached under the game
 *       directory; later launches reuse the cache.</li>
 * </ul>
 */
public final class IntermediaryClasspathProvider {
    private static final String REVERSED_MAPPING_RESOURCE =
        "mappings/1.21.1-mojmap-to-intermediary.tiny";

    private IntermediaryClasspathProvider() {}

    /**
     * @param cacheDir the Trinity cache directory under the game directory
     * @return intermediary-namespaced game jars for the remap classpath
     */
    public static List<Path> provide(Path cacheDir) {
        List<Path> located = GameJarLocator.locate();
        if (located.isEmpty()) {
            return List.of();
        }
        if (System.getProperty("trinity.intermediaryGameJars") != null) {
            // Dev: the explicit jars are already intermediary-namespaced.
            return located;
        }

        try {
            Path mapping = extractReversedMapping(cacheDir);
            if (mapping == null) {
                org.trinityloader.core.TrinityDegradations.record(
                    "intermediary-classpath", new IllegalStateException(
                        "reversed mapping resource missing: " + REVERSED_MAPPING_RESOURCE));
                return List.of();
            }
            String hash;
            try {
                hash = RemapCacheManager.computeSha256(mapping).substring(0, 16);
            } catch (Exception e) {
                hash = "unknown";
            }
            Path intermediaryDir = cacheDir.resolve("game-intermediary");
            Files.createDirectories(intermediaryDir);
            List<Path> out = new ArrayList<>();
            int index = 0;
            for (Path gameJar : located) {
                Path target = intermediaryDir.resolve(
                    "game-" + (index++) + "-" + hash + "-intermediary.jar");
                if (!Files.exists(target)) {
                    org.slf4j.LoggerFactory.getLogger("Trinity").info(
                        "[Trinity] First launch: building intermediary classpath jar from {} (one-time)",
                        gameJar.getFileName());
                    Path temp = intermediaryDir.resolve(
                        "." + target.getFileName() + ".tmp.jar");
                    new TrinityRemapEngine(mapping, "named", "intermediary")
                        .withClasspathJars(List.of())
                        .remap(gameJar, temp);
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }
                out.add(target);
            }
            return out;
        } catch (Throwable t) {
            org.trinityloader.core.TrinityDegradations.record(
                "intermediary-classpath", t);
            return List.of();
        }
    }

    /** Extracts the embedded reversed mapping table next to the cache. */
    private static Path extractReversedMapping(Path cacheDir) throws Exception {
        Path target = cacheDir.resolve("1.21.1-mojmap-to-intermediary.tiny");
        if (Files.exists(target)) {
            return target;
        }
        Files.createDirectories(cacheDir);
        try (InputStream is = IntermediaryClasspathProvider.class.getClassLoader()
                .getResourceAsStream(REVERSED_MAPPING_RESOURCE)) {
            if (is == null) {
                return null;
            }
            Path uniqueTemp = Files.createTempFile(cacheDir, "mapping-", ".tmp");
            Files.copy(is, uniqueTemp, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(uniqueTemp, target,
                    StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (Exception atomicFailed) {
                Files.move(uniqueTemp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        }
    }
}
