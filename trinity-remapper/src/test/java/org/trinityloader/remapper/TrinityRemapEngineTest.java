package org.trinityloader.remapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.trinityloader.remapper.cache.CacheIndex;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

import java.io.FileOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;
import java.util.jar.JarOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class TrinityRemapEngineTest {

    @Test
    void testNonExistentInputThrows(@TempDir Path tempDir) {
        TrinityRemapEngine engine = new TrinityRemapEngine();
        Path nonExistent = tempDir.resolve("non-existent.jar");
        Path output = tempDir.resolve("output.jar");

        assertThatThrownBy(() -> engine.remap(nonExistent, output))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void testRemapBytecodeWithTinyMapping(@TempDir Path tempDir) throws Exception {
        // Create tiny v2 mapping file
        Path tinyFile = tempDir.resolve("mappings.tiny");
        String tinyContent = "tiny\t2\t0\tintermediary\tnamed\n" +
                "c\tnet/minecraft/class_1234\tnet/minecraft/world/item/Item\n";
        Files.writeString(tinyFile, tinyContent);

        // Create input jar with class_1234 bytecode
        Path inputJar = tempDir.resolve("input.jar");
        ClassWriter cw = new ClassWriter(0);
        cw.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, "net/minecraft/class_1234", null, "java/lang/Object", null);
        cw.visitEnd();
        byte[] classBytes = cw.toByteArray();

        try (JarOutputStream jos = new JarOutputStream(new FileOutputStream(inputJar.toFile()))) {
            jos.putNextEntry(new JarEntry("net/minecraft/class_1234.class"));
            jos.write(classBytes);
            jos.closeEntry();
        }

        Path outputJar = tempDir.resolve("output.jar");
        TrinityRemapEngine engine = new TrinityRemapEngine(tinyFile, "intermediary", "named");
        engine.remap(inputJar, outputJar);

        assertThat(Files.exists(outputJar)).isTrue();

        // Verify remapped jar contains the remapped class
        try (JarFile jf = new JarFile(outputJar.toFile())) {
            assertThat(jf.getEntry("net/minecraft/world/item/Item.class")).isNotNull();
            assertThat(jf.getEntry("net/minecraft/class_1234.class")).isNull();
        }
    }

    @Test
    void testCacheIndexSerializationRoundTrip(@TempDir Path tempDir) throws Exception {
        Path indexPath = tempDir.resolve("index.json");
        CacheIndex index = new CacheIndex("1.0.0");
        index.putEntry("sample:1.0", new CacheIndex.Entry("sample", "1.0", "abcdef123456", 1024L, 2048L, "sample-1.0.jar"));
        index.save(indexPath);

        assertThat(Files.exists(indexPath)).isTrue();

        CacheIndex loaded = CacheIndex.load(indexPath);
        assertThat(loaded).isNotNull();
        assertThat(loaded.getTrinityVersion()).isEqualTo("1.0.0");
        CacheIndex.Entry entry = loaded.getEntry("sample:1.0");
        assertThat(entry).isNotNull();
        assertThat(entry.getModId()).isEqualTo("sample");
        assertThat(entry.getVersion()).isEqualTo("1.0");
        assertThat(entry.getSha256()).isEqualTo("abcdef123456");
        assertThat(entry.getFileSize()).isEqualTo(1024L);
        assertThat(entry.getLastModified()).isEqualTo(2048L);
        assertThat(entry.getRemappedFileName()).isEqualTo("sample-1.0.jar");
    }

    @Test
    void testCacheIndexLoadNonExistentOrCorrupt(@TempDir Path tempDir) throws Exception {
        Path nonExistent = tempDir.resolve("does-not-exist.json");
        assertThat(CacheIndex.load(nonExistent)).isNull();

        Path corrupt = tempDir.resolve("corrupt.json");
        Files.writeString(corrupt, "{ invalid-json ");
        assertThat(CacheIndex.load(corrupt)).isNull();
    }
}
