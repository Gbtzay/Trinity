package org.trinityloader.remapper.accesswidener;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class AccessWidenerProcessorTest {

    private static byte[] buildClass(String internalName, int access) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, access, internalName, null, "java/lang/Object", null);
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Path createJar(Path jar, Map<String, byte[]> entries) throws IOException {
        Files.createDirectories(jar.getParent());
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static byte[] readEntry(Path jar, String name) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            assertThat(entry).as("entry %s", name).isNotNull();
            try (InputStream in = zip.getInputStream(entry)) {
                return in.readAllBytes();
            }
        }
    }

    private static Path fixtureJar(Path dir) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("demo/Target.class", buildClass("demo/Target", Opcodes.ACC_SUPER | Opcodes.ACC_FINAL));
        entries.put("demo/Other.class", buildClass("demo/Other", Opcodes.ACC_SUPER));
        entries.put("assets/demo/readme.txt", "hello".getBytes(StandardCharsets.UTF_8));
        entries.put("demo.accesswidener", """
            accessWidener v2 intermediary
            accessible class demo/Target
            """.getBytes(StandardCharsets.UTF_8));
        return createJar(dir.resolve("input.jar"), entries);
    }

    @Test
    void testAppliesWidenerAndPreservesResources(@TempDir Path tempDir) throws IOException {
        Path input = fixtureJar(tempDir);
        Path output = tempDir.resolve("output.jar");

        new AccessWidenerProcessor().apply(input, "demo.accesswidener", output);

        ClassNode node = new ClassNode();
        new ClassReader(readEntry(output, "demo/Target.class")).accept(node, 0);
        assertThat(node.access & Opcodes.ACC_PUBLIC).isNotZero();

        // Classes not covered by the widener are copied as-is.
        assertThat(readEntry(output, "demo/Other.class"))
            .isEqualTo(readEntry(input, "demo/Other.class"));
        assertThat(new String(readEntry(output, "assets/demo/readme.txt"), StandardCharsets.UTF_8))
            .isEqualTo("hello");
        assertThat(new String(readEntry(output, "demo.accesswidener"), StandardCharsets.UTF_8))
            .contains("accessible class demo/Target");
    }

    @Test
    void testNoWidenerCopiesJar(@TempDir Path tempDir) throws IOException {
        Path input = fixtureJar(tempDir);
        Path output = tempDir.resolve("copy.jar");

        new AccessWidenerProcessor().apply(input, null, output);

        assertThat(Files.size(output)).isEqualTo(Files.size(input));
        assertThat(readEntry(output, "demo/Target.class"))
            .isEqualTo(readEntry(input, "demo/Target.class"));
    }

    @Test
    void testMissingWidenerEntryFails(@TempDir Path tempDir) throws IOException {
        Path input = fixtureJar(tempDir);

        assertThatThrownBy(() -> new AccessWidenerProcessor()
            .apply(input, "missing.accesswidener", tempDir.resolve("out.jar")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("not found");
    }

    @Test
    void testInvalidWidenerContentFails(@TempDir Path tempDir) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("bad.accesswidener", "not a header".getBytes(StandardCharsets.UTF_8));
        Path input = createJar(tempDir.resolve("bad.jar"), entries);

        assertThatThrownBy(() -> new AccessWidenerProcessor()
            .apply(input, "bad.accesswidener", tempDir.resolve("out.jar")))
            .isInstanceOf(IllegalArgumentException.class);
    }
}
