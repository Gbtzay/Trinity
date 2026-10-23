package org.trinityloader.discovery.nested;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class NestedJarExtractorTest {

    private static Path createJar(Path target, String... entriesAndContents) throws IOException {
        Files.createDirectories(target.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target))) {
            for (int i = 0; i < entriesAndContents.length; i += 2) {
                zos.putNextEntry(new ZipEntry(entriesAndContents[i]));
                zos.write(entriesAndContents[i + 1].getBytes(StandardCharsets.UTF_8));
                zos.closeEntry();
            }
        }
        return target;
    }

    private static Path createJarWithBinaryEntry(Path target, String entryName, byte[] content) throws IOException {
        Files.createDirectories(target.getParent());
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(target))) {
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(content);
            zos.closeEntry();
        }
        return target;
    }

    @Test
    void testExtractsFabricAndNeoForgePayloads(@TempDir Path tempDir) throws IOException {
        byte[] innerFabric = buildNestedJarBytes("fabric.mod.json", "{\"id\":\"inner_fabric\"}");
        byte[] innerNeo = buildNestedJarBytes("META-INF/neoforge.mods.toml", "[[mods]]\nmodId=\"inner_neo\"");

        Path outer = tempDir.resolve("outer.jar");
        try (ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outer))) {
            zos.putNextEntry(new ZipEntry("fabric.mod.json"));
            zos.write("{\"id\":\"outer\"}".getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("META-INF/jars/inner-fabric.jar"));
            zos.write(innerFabric);
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("META-INF/jarjar/inner-neo.jar"));
            zos.write(innerNeo);
            zos.closeEntry();
        }

        Path targetDir = tempDir.resolve("extracted");
        List<NestedJarExtractor.NestedJar> result = new NestedJarExtractor().extract(outer, targetDir);

        assertThat(result).hasSize(2);
        assertThat(result).extracting(NestedJarExtractor.NestedJar::ecosystem)
            .containsExactlyInAnyOrder(
                NestedJarExtractor.Ecosystem.FABRIC,
                NestedJarExtractor.Ecosystem.NEOFORGE);
        assertThat(result).allSatisfy(nested -> {
            assertThat(nested.extractedFile()).exists();
            assertThat(nested.sha256()).hasSize(64);
            assertThat(nested.extractedFile().getFileName().toString()).endsWith(".jar");
        });
        assertThat(Files.size(result.get(0).extractedFile())).isGreaterThan(0);
    }

    @Test
    void testDuplicatePayloadContentIsExtractedOnce(@TempDir Path tempDir) throws IOException {
        byte[] payload = buildNestedJarBytes("a.txt", "same");
        Path outer = createJarWithBinaryEntry(tempDir.resolve("dup.jar"), "META-INF/jars/one.jar", payload);

        // Append a second identical payload under a different entry name.
        Path outer2 = tempDir.resolve("dup2.jar");
        try (var in = new java.util.zip.ZipInputStream(Files.newInputStream(outer));
             ZipOutputStream zos = new ZipOutputStream(Files.newOutputStream(outer2))) {
            ZipEntry entry;
            while ((entry = in.getNextEntry()) != null) {
                zos.putNextEntry(new ZipEntry(entry.getName()));
                in.transferTo(zos);
                zos.closeEntry();
            }
            zos.putNextEntry(new ZipEntry("META-INF/jars/two.jar"));
            zos.write(payload);
            zos.closeEntry();
        }

        List<NestedJarExtractor.NestedJar> result =
            new NestedJarExtractor().extract(outer2, tempDir.resolve("out"));

        assertThat(result).hasSize(1);
    }

    @Test
    void testRecursiveExtractionHonoursMaxDepth(@TempDir Path tempDir) throws IOException {
        byte[] level3 = buildNestedJarBytes("leaf.txt", "leaf");
        byte[] level2 = buildNestedJarBytes("META-INF/jars/level3.jar", level3);
        byte[] level1 = buildNestedJarBytes("META-INF/jars/level2.jar", level2);

        Path outer = createJarWithBinaryEntry(tempDir.resolve("deep.jar"), "META-INF/jars/level1.jar", level1);

        List<NestedJarExtractor.NestedJar> depthTwo =
            new NestedJarExtractor(2).extract(outer, tempDir.resolve("depth2"));

        assertThat(depthTwo).hasSize(2);

        List<NestedJarExtractor.NestedJar> unlimited =
            new NestedJarExtractor(5).extract(outer, tempDir.resolve("depth5"));

        assertThat(unlimited).hasSize(3);
    }

    @Test
    void testListNestedEntries(@TempDir Path tempDir) throws IOException {
        byte[] payload = buildNestedJarBytes("x.txt", "x");
        Path outer = createJarWithBinaryEntry(tempDir.resolve("list.jar"), "META-INF/jarjar/dep.jar", payload);

        assertThat(NestedJarExtractor.listNestedEntries(outer))
            .containsExactly("META-INF/jarjar/dep.jar");
        assertThat(NestedJarExtractor.listNestedEntries(tempDir.resolve("missing.jar"))).isEmpty();
    }

    @Test
    void testPlainJarHasNoNestedPayloads(@TempDir Path tempDir) throws IOException {
        Path plain = createJar(tempDir.resolve("plain.jar"), "fabric.mod.json", "{}");
        assertThat(new NestedJarExtractor().extract(plain, tempDir.resolve("out"))).isEmpty();
    }

    @Test
    void testRejectsInvalidDepth() {
        assertThatThrownBy(() -> new NestedJarExtractor(0))
            .isInstanceOf(IllegalArgumentException.class);
    }

    private static byte[] buildNestedJarBytes(String entryName, String content) throws IOException {
        return buildNestedJarBytes(entryName, content.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] buildNestedJarBytes(String entryName, byte[] content) throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zos = new ZipOutputStream(out)) {
            zos.putNextEntry(new ZipEntry(entryName));
            zos.write(content);
            zos.closeEntry();
        }
        return out.toByteArray();
    }
}
