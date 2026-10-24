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
        new TrinityRemapEngine(tiny, "official", "intermediary")
            .withClasspathJars(List.of())
            .remap(serverJar, outputDir.resolve("server-intermediary.jar"));
        System.out.println("[IntermediaryGameJar] server done");
    }

    private IntermediaryGameJarBuilder() {}
}
