package org.trinityloader.remapper.accesswidener;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Reads a mod's {@code .accesswidener} entry and rewrites its classes with the
 * resulting access changes. Non-class resources are copied verbatim.
 *
 * <p>For Fabric mods the widener is declared in {@code fabric.mod.json} and uses
 * Intermediary names, so this processing must run before remapping to Mojmap.</p>
 */
public final class AccessWidenerProcessor {

    public Path apply(Path inputJar, String accessWidenerEntry, Path outputJar) throws IOException {
        Objects.requireNonNull(inputJar, "inputJar must not be null");
        Objects.requireNonNull(outputJar, "outputJar must not be null");
        if (!Files.isRegularFile(inputJar)) {
            throw new IllegalArgumentException("Input jar does not exist: " + inputJar);
        }

        if (accessWidenerEntry == null || accessWidenerEntry.isBlank()) {
            copyFile(inputJar, outputJar);
            return outputJar;
        }

        byte[] widenerBytes = readEntry(inputJar, accessWidenerEntry.trim());
        if (widenerBytes == null) {
            throw new IllegalArgumentException(
                "Access widener entry not found in " + inputJar + ": " + accessWidenerEntry);
        }

        AccessWidener accessWidener = AccessWidener.parse(new String(widenerBytes, StandardCharsets.UTF_8));
        AccessWidenerTransformer transformer = new AccessWidenerTransformer(accessWidener);

        Path parent = outputJar.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (ZipFile zip = new ZipFile(inputJar.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outputJar))) {
            Set<String> written = new HashSet<>();
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (!written.add(name)) {
                    continue;
                }

                byte[] data;
                try (InputStream in = zip.getInputStream(entry)) {
                    data = in.readAllBytes();
                }
                if (isTransformableClass(name)) {
                    data = transformer.transform(data);
                }

                ZipEntry outputEntry = new ZipEntry(name);
                long time = entry.getTime();
                if (time != -1) {
                    outputEntry.setTime(time);
                }
                out.putNextEntry(outputEntry);
                out.write(data);
                out.closeEntry();
            }
        }

        return outputJar;
    }

    public byte[] readAccessWidener(Path jar, String accessWidenerEntry) throws IOException {
        return readEntry(jar, accessWidenerEntry);
    }

    private static boolean isTransformableClass(String name) {
        return name.endsWith(".class") && !name.equals("module-info.class")
            && !name.endsWith("/module-info.class");
    }

    private static byte[] readEntry(Path jar, String entryName) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(entryName);
            if (entry == null || entry.isDirectory()) {
                return null;
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static void copyFile(Path input, Path output) throws IOException {
        Path parent = output.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        Files.copy(input, output, StandardCopyOption.REPLACE_EXISTING);
    }
}
