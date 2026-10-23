package org.trinityloader.remapper.cache;

import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.HexFormat;

public class RemapCacheManager {
    private final Path cacheDir;
    private final String trinityVersion;
    private final RemapperAction defaultRemapper;
    private final Path indexPath;
    private CacheIndex cacheIndex;

    public interface RemapperAction {
        void remap(Path input, Path output) throws Exception;
    }

    public RemapCacheManager(Path cacheDir, String trinityVersion) {
        this(cacheDir, trinityVersion, new TrinityRemapEngine());
    }

    public RemapCacheManager(Path cacheDir, String trinityVersion, RemapperAction defaultRemapper) {
        this.cacheDir = cacheDir;
        this.trinityVersion = trinityVersion;
        this.defaultRemapper = defaultRemapper != null ? defaultRemapper : new TrinityRemapEngine();
        this.indexPath = cacheDir.resolve("index.json");
        this.cacheIndex = initCacheIndex();
    }

    private CacheIndex initCacheIndex() {
        if (!Files.exists(indexPath)) {
            return new CacheIndex(trinityVersion);
        }
        CacheIndex loaded = CacheIndex.load(indexPath);
        if (loaded == null || loaded.getTrinityVersion() == null || !trinityVersion.equals(loaded.getTrinityVersion())) {
            try {
                cleanCache();
            } catch (IOException ignored) {}
            return new CacheIndex(trinityVersion);
        }
        return loaded;
    }

    public Path getOrCreateRemappedJar(Path inputJar, ModMetadata metadata) throws Exception {
        return getOrCreateRemappedJar(inputJar, metadata, this.defaultRemapper);
    }

    public Path getOrCreateRemappedJar(Path inputJar, ModMetadata metadata, RemapperAction remapperAction) throws Exception {
        String sha256 = computeSha256(inputJar);
        Path targetDir = cacheDir.resolve("remapped");
        Files.createDirectories(targetDir);

        Path targetJar = targetDir.resolve(metadata.id() + "-" + metadata.version() + "-" + sha256.substring(0, 16) + ".jar");
        if (Files.exists(targetJar)) {
            return targetJar;
        }

        // Keep the .jar suffix: TinyRemapper decides archive vs. directory output by extension.
        Path tempTarget = targetDir.resolve("." + targetJar.getFileName() + ".tmp.jar");
        remapperAction.remap(inputJar, tempTarget);
        Files.move(tempTarget, targetJar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);

        long fileSize = Files.exists(inputJar) ? Files.size(inputJar) : 0L;
        long lastModified = Files.exists(inputJar) ? Files.getLastModifiedTime(inputJar).toMillis() : 0L;
        cacheIndex.putEntry(metadata.id() + ":" + metadata.version(), new CacheIndex.Entry(
                metadata.id(),
                metadata.version(),
                sha256,
                fileSize,
                lastModified,
                targetJar.getFileName().toString()
        ));
        try {
            cacheIndex.save(indexPath);
        } catch (IOException ignored) {}

        return targetJar;
    }

    public void cleanCache() throws IOException {
        Path targetDir = cacheDir.resolve("remapped");
        if (Files.exists(targetDir)) {
            try (var stream = Files.walk(targetDir)) {
                stream.sorted(Comparator.reverseOrder())
                        .forEach(path -> {
                            try {
                                Files.deleteIfExists(path);
                            } catch (IOException ignored) {}
                        });
            }
        }
        Files.deleteIfExists(indexPath);
        this.cacheIndex = new CacheIndex(trinityVersion);
    }

    public CacheIndex getCacheIndex() {
        return cacheIndex;
    }

    public Path getCacheDir() {
        return cacheDir;
    }

    public String getTrinityVersion() {
        return trinityVersion;
    }

    public static String computeSha256(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream is = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int read;
            while ((read = is.read(buf)) != -1) {
                digest.update(buf, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
