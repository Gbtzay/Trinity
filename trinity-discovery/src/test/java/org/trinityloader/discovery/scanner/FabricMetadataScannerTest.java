package org.trinityloader.discovery.scanner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

public class FabricMetadataScannerTest {

    @Test
    void testParseFabricModJsonString() {
        String json = """
            {
              "schemaVersion": 1,
              "id": "test_mod",
              "version": "1.2.3",
              "name": "Test Fabric Mod",
              "entrypoints": {
                "main": ["com.example.TestMod"],
                "client": [{"adapter": "default", "value": "com.example.TestModClient"}]
              },
              "mixins": [
                "test_mod.mixins.json",
                {"config": "test_mod.client.mixins.json"}
              ],
              "depends": {
                "fabricloader": ">=0.16.0",
                "minecraft": "1.21.1"
              }
            }
            """;

        FabricMetadataScanner scanner = new FabricMetadataScanner();
        ModMetadata meta = scanner.parse(json, Path.of("test.jar"));

        assertThat(meta.id()).isEqualTo("test_mod");
        assertThat(meta.name()).isEqualTo("Test Fabric Mod");
        assertThat(meta.version()).isEqualTo("1.2.3");
        assertThat(meta.type()).isEqualTo(ModType.FABRIC);
        assertThat(meta.sourceFile()).isEqualTo(Path.of("test.jar"));
        assertThat(meta.entrypoints()).containsExactlyInAnyOrder("com.example.TestMod", "com.example.TestModClient");
        assertThat(meta.mixinConfigs()).containsExactlyInAnyOrder("test_mod.mixins.json", "test_mod.client.mixins.json");
        assertThat(meta.dependencies()).containsEntry("fabricloader", ">=0.16.0");
        assertThat(meta.dependencies()).containsEntry("minecraft", "1.21.1");
    }

    @Test
    void testScanFromJarFile(@TempDir Path tempDir) throws Exception {
        Path jarPath = tempDir.resolve("sample-mod.jar");
        String json = """
            {
              "schemaVersion": 1,
              "id": "jar_mod",
              "version": "2.0.0",
              "name": "Jar Mod"
            }
            """;

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(jarPath.toFile()))) {
            zos.putNextEntry(new ZipEntry("fabric.mod.json"));
            zos.write(json.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        FabricMetadataScanner scanner = new FabricMetadataScanner();
        Optional<ModMetadata> meta = scanner.scan(jarPath);

        assertThat(meta).isPresent();
        assertThat(meta.get().id()).isEqualTo("jar_mod");
        assertThat(meta.get().version()).isEqualTo("2.0.0");
        assertThat(meta.get().type()).isEqualTo(ModType.FABRIC);
    }
}
