package org.trinityloader.runtime.neoforge.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class IntermediaryClasspathProviderTest {
    @Test
    void buildsAndReusesAnIntermediaryJarFromTheDiscoveredProductionJar(@TempDir Path dir) throws Exception {
        Path gameJar = dir.resolve("minecraft.jar");
        String item = "net/minecraft/world/item/Item";
        var writer = new org.objectweb.asm.ClassWriter(0);
        writer.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_PUBLIC, item,
            null, "java/lang/Object", null);
        writer.visitEnd();
        try (var out = new ZipOutputStream(Files.newOutputStream(gameJar))) {
            out.putNextEntry(new ZipEntry(item + ".class"));
            out.write(writer.toByteArray());
        }
        Path cache = dir.resolve("cache");
        var first = IntermediaryClasspathProvider.provide(cache, gameJar);
        assertThat(first).as("remap diagnostics %s", org.trinityloader.core.TrinityDegradations.details()).hasSize(1);
        try (var remapped = new ZipFile(first.getFirst().toFile())) {
            assertThat(remapped.getEntry("net/minecraft/class_1792.class")).isNotNull();
        }
        var created = Files.getLastModifiedTime(first.getFirst());
        assertThat(IntermediaryClasspathProvider.provide(cache, gameJar)).isEqualTo(first);
        assertThat(Files.getLastModifiedTime(first.getFirst())).isEqualTo(created);
    }
}
