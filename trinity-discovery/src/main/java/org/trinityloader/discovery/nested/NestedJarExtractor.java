package org.trinityloader.discovery.nested;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Extracts embedded mod payloads so dependency discovery can see them:
 * Fabric stores them under {@code META-INF/jars/}, NeoForge under {@code META-INF/jarjar/}.
 * Extraction is content-addressed, so identical nested jars are written once.
 */
public final class NestedJarExtractor {
    public static final int DEFAULT_MAX_DEPTH = 3;

    public enum Ecosystem {
        FABRIC("META-INF/jars/", "fabric"),
        NEOFORGE("META-INF/jarjar/", "neoforge"),
        FORGE("META-INF/jarjar/", "forge");

        private final String prefix;
        private final String filePrefix;

        Ecosystem(String prefix, String filePrefix) {
            this.prefix = prefix;
            this.filePrefix = filePrefix;
        }

        public String prefix() {
            return prefix;
        }

        public String filePrefix() {
            return filePrefix;
        }

        static Ecosystem detect(String entryName) {
            String normalized = entryName.replace('\\', '/');
            if (normalized.startsWith(FABRIC.prefix)) {
                return FABRIC;
            }
            if (normalized.startsWith(NEOFORGE.prefix)) {
                return NEOFORGE;
            }
            return null;
        }
    }

    public record NestedJar(
        Path sourceJar,
        String entryName,
        Ecosystem ecosystem,
        Path extractedFile,
        String sha256
    ) {}

    private final int maxDepth;

    public NestedJarExtractor() {
        this(DEFAULT_MAX_DEPTH);
    }

    public NestedJarExtractor(int maxDepth) {
        if (maxDepth < 1) {
            throw new IllegalArgumentException("maxDepth must be at least 1");
        }
        this.maxDepth = maxDepth;
    }

    public List<NestedJar> extract(Path modJar, Path targetDir) throws IOException {
        Objects.requireNonNull(modJar, "modJar must not be null");
        Objects.requireNonNull(targetDir, "targetDir must not be null");
        if (!Files.isRegularFile(modJar)) {
            return List.of();
        }

        Files.createDirectories(targetDir);
        List<NestedJar> extracted = new ArrayList<>();
        extractRecursive(modJar.toAbsolutePath().normalize(), targetDir.toAbsolutePath().normalize(),
            targetDir, 1, new LinkedHashSet<>(), extracted);
        return List.copyOf(extracted);
    }

    public static List<String> listNestedEntries(Path modJar) throws IOException {
        Objects.requireNonNull(modJar, "modJar must not be null");
        if (!Files.isRegularFile(modJar)) {
            return List.of();
        }
        List<String> entries = new ArrayList<>();
        try (ZipFile zip = new ZipFile(modJar.toFile())) {
            var it = zip.entries();
            while (it.hasMoreElements()) {
                ZipEntry entry = it.nextElement();
                if (isNestedJarEntry(entry)) {
                    entries.add(entry.getName());
                }
            }
        }
        return List.copyOf(entries);
    }

    private void extractRecursive(
        Path jar,
        Path idDir,
        Path targetDir,
        int depth,
        Set<String> knownHashes,
        List<NestedJar> out
    ) throws IOException {
        if (depth > maxDepth) {
            return;
        }

        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var it = zip.entries();
            while (it.hasMoreElements()) {
                ZipEntry entry = it.nextElement();
                if (!isNestedJarEntry(entry)) {
                    continue;
                }
                Ecosystem ecosystem = Ecosystem.detect(entry.getName());
                if (ecosystem == null) {
                    continue;
                }

                Path temp = Files.createTempFile(idDir, ".nested-", ".tmp");
                String sha256;
                try (InputStream in = zip.getInputStream(entry);
                     OutputStream os = Files.newOutputStream(temp)) {
                    sha256 = copyAndDigest(in, os);
                } catch (IOException e) {
                    Files.deleteIfExists(temp);
                    throw e;
                }

                if (!knownHashes.add(sha256)) {
                    Files.deleteIfExists(temp);
                    continue;
                }

                Path target = targetDir.resolve(
                    ecosystem.filePrefix() + "-" + sha256.substring(0, 16) + ".jar");
                if (Files.exists(target)) {
                    Files.deleteIfExists(temp);
                } else {
                    Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
                }

                out.add(new NestedJar(jar, entry.getName(), ecosystem, target, sha256));
                extractRecursive(target, idDir, targetDir, depth + 1, knownHashes, out);
            }
        }
    }

    private static boolean isNestedJarEntry(ZipEntry entry) {
        if (entry.isDirectory()) {
            return false;
        }
        String name = entry.getName().replace('\\', '/');
        if (!name.toLowerCase(Locale.ROOT).endsWith(".jar")) {
            return false;
        }
        // Never honour path traversal segments, even though entry names are not reused verbatim.
        return !name.contains("../") && !name.startsWith("/");
    }

    private static String copyAndDigest(InputStream in, OutputStream out) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is unavailable", e);
        }
        byte[] buffer = new byte[8192];
        int read;
        while ((read = in.read(buffer)) != -1) {
            digest.update(buffer, 0, read);
            out.write(buffer, 0, read);
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    public int getMaxDepth() {
        return maxDepth;
    }
}
