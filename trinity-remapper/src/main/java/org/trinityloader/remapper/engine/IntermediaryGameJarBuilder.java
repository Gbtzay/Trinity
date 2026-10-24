package org.trinityloader.remapper.engine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Builds intermediary-namespaced game jars from the official (obfuscated)
 * client/server jars using the native official→intermediary mapping. These
 * jars form TinyRemapper's classpath so member mappings resolve through the
 * hierarchy in the same namespace as intermediary mod inputs.
 *
 * <p>Usage: {@code IntermediaryGameJarBuilder <intermediary.jar> <official-client.jar>
 * <official-server.jar> <output-dir>}</p>
 */
public final class IntermediaryGameJarBuilder {

    public static void main(String[] args) throws Exception {
        Path intermediaryJar = Path.of(args[0]);
        Path clientJar = Path.of(args[1]);
        Path serverJar = Path.of(args[2]);
        Path outputDir = Path.of(args[3]);

        Path tiny = outputDir.resolveSibling("mapping-cache").resolve("intermediary-extracted.tiny");
        Files.createDirectories(tiny.getParent());
        FullMappingGenerator.extractIntermediary(intermediaryJar, tiny);

        Files.createDirectories(outputDir);
        new TrinityRemapEngine(tiny, "official", "intermediary")
            .withClasspathJars(List.of())
            .remap(clientJar, outputDir.resolve("client-intermediary.jar"));
        System.out.println("[IntermediaryGameJar] client done");
        // The official server download is a bundler jar: the game classes live
        // in a nested versions jar, so remap that instead of the bundler shell
        // (remapping the shell yields a jar with no game classes on it).
        Path serverGameJar = extractBundlerServerJar(serverJar, outputDir);
        new TrinityRemapEngine(tiny, "official", "intermediary")
            .withClasspathJars(List.of())
            .remap(serverGameJar, outputDir.resolve("server-intermediary.jar"));
        System.out.println("[IntermediaryGameJar] server done");
    }

    /**
     * @return the nested game jar of a bundler-layout server download, or the
     *         input itself when it is already a plain classes jar.
     */
    private static Path extractBundlerServerJar(Path serverJar, Path outputDir) throws Exception {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(serverJar.toFile())) {
            java.util.zip.ZipEntry nested = zip.stream()
                .filter(e -> e.getName().startsWith("META-INF/versions/")
                    && e.getName().endsWith(".jar"))
                .findFirst()
                .orElse(null);
            if (nested == null) {
                return serverJar;
            }
            Path extracted = outputDir.resolve(
                nested.getName().replace('/', '_'));
            try (var in = zip.getInputStream(nested)) {
                java.nio.file.Files.copy(in, extracted,
                    java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            System.out.println("[IntermediaryGameJar] extracted bundler game jar: " + nested.getName());
            return extracted;
        }
    }

    private IntermediaryGameJarBuilder() {}
}
