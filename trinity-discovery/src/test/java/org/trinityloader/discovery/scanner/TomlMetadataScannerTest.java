package org.trinityloader.discovery.scanner;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

public class TomlMetadataScannerTest {

    @Test
    void testParseNeoForgeTomlString() {
        String toml = """
            modLoader="javafml"
            loaderVersion="[1,)"
            license="MIT"

            [[mixins]]
            config="neomod.mixins.json"

            [[mods]]
            modId="neomod"
            version="1.0.0"
            displayName="NeoForge Test Mod"

            [[dependencies.neomod]]
            modId="neoforge"
            type="required"
            versionRange="[21.1.0,)"
            ordering="NONE"
            side="BOTH"

            [[dependencies.neomod]]
            modId="minecraft"
            type="required"
            versionRange="[1.21.1]"
            """;

        TomlMetadataScanner scanner = new TomlMetadataScanner();
        List<ModMetadata> mods = scanner.parse(toml, ModType.NEOFORGE, Path.of("neomod.jar"));

        assertThat(mods).hasSize(1);
        ModMetadata meta = mods.get(0);
        assertThat(meta.id()).isEqualTo("neomod");
        assertThat(meta.name()).isEqualTo("NeoForge Test Mod");
        assertThat(meta.version()).isEqualTo("1.0.0");
        assertThat(meta.type()).isEqualTo(ModType.NEOFORGE);
        assertThat(meta.mixinConfigs()).containsExactly("neomod.mixins.json");
        assertThat(meta.dependencies()).containsEntry("neoforge", ">=21.1.0");
        assertThat(meta.dependencies()).containsEntry("minecraft", "1.21.1");
    }

    @Test
    void testOptionalDependenciesExcludedFromMandatoryDependencies() {
        String toml = """
            [[mods]]
            modId="mod_with_optional"
            version="1.0.0"

            [[dependencies.mod_with_optional]]
            modId="required_dep"
            mandatory=true
            versionRange="[1.0.0,)"

            [[dependencies.mod_with_optional]]
            modId="optional_dep_by_mandatory_false"
            mandatory=false
            versionRange="[1.0.0,)"

            [[dependencies.mod_with_optional]]
            modId="optional_dep_by_type"
            type="optional"
            versionRange="[2.0.0,)"
            """;

        TomlMetadataScanner scanner = new TomlMetadataScanner();
        List<ModMetadata> mods = scanner.parse(toml, ModType.NEOFORGE, Path.of("optional.jar"));

        assertThat(mods).hasSize(1);
        ModMetadata meta = mods.get(0);
        assertThat(meta.dependencies()).containsOnlyKeys("required_dep");
        assertThat(meta.dependencies().get("required_dep")).isEqualTo(">=1.0.0");
    }

    @Test
    void testScanNeoForgeFromJar(@TempDir Path tempDir) throws Exception {
        Path jarPath = tempDir.resolve("neoforge-sample.jar");
        String toml = """
            [[mods]]
            modId="jar_neomod"
            version="3.0.0"
            displayName="Jar NeoMod"
            """;

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(jarPath.toFile()))) {
            zos.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            zos.write(toml.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        TomlMetadataScanner scanner = new TomlMetadataScanner();
        Optional<ModMetadata> meta = scanner.scanFirst(jarPath);

        assertThat(meta).isPresent();
        assertThat(meta.get().id()).isEqualTo("jar_neomod");
        assertThat(meta.get().version()).isEqualTo("3.0.0");
        assertThat(meta.get().type()).isEqualTo(ModType.NEOFORGE);
    }

    @Test
    void testScanForgeFromJar(@TempDir Path tempDir) throws Exception {
        Path jarPath = tempDir.resolve("forge-sample.jar");
        String toml = """
            [[mods]]
            modId="jar_forgemod"
            version="1.5.0"
            displayName="Jar ForgeMod"
            """;

        try (ZipOutputStream zos = new ZipOutputStream(new FileOutputStream(jarPath.toFile()))) {
            zos.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            zos.write(toml.getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
        }

        TomlMetadataScanner scanner = new TomlMetadataScanner();
        Optional<ModMetadata> meta = scanner.scanFirst(jarPath);

        assertThat(meta).isPresent();
        assertThat(meta.get().id()).isEqualTo("jar_forgemod");
        assertThat(meta.get().version()).isEqualTo("1.5.0");
        assertThat(meta.get().type()).isEqualTo(ModType.FORGE);
    }

    @Test
    void testBoundedMavenVersionRangesNormalized() {
        String toml = """
            [[mods]]
            modId="chunky"
            version="1.4.23"

            [[dependencies.chunky]]
            modId="forge"
            mandatory=true
            versionRange="[51,)"

            [[dependencies.chunky]]
            modId="minecraft"
            mandatory=true
            versionRange="[1.21,1.22)"

            [[dependencies.chunky]]
            modId="upper_only"
            mandatory=true
            versionRange="(,2.0]"

            [[dependencies.chunky]]
            modId="open_closed"
            mandatory=true
            versionRange="(1.0,2.0]"
            """;

        TomlMetadataScanner scanner = new TomlMetadataScanner();
        List<ModMetadata> mods = scanner.parse(toml, ModType.FORGE, Path.of("chunky.jar"));

        assertThat(mods).hasSize(1);
        ModMetadata meta = mods.get(0);
        assertThat(meta.dependencies())
            .containsEntry("forge", ">=51")
            .containsEntry("minecraft", ">=1.21 <1.22")
            .containsEntry("upper_only", "<=2.0")
            .containsEntry("open_closed", ">1.0 <=2.0");
    }

    @Test
    void testFallbackParserMatchesPrimaryBehavior() {
        String toml = """
            modLoader="javafml"
            [[mixins]]
            config="sample.mixins.json"
            [[mods]]
            modId="chunky"
            version="1.4.23"
            displayName="Chunky"
            description='''
            Multi-line description
            '''
            [[dependencies.chunky]]
            modId="minecraft"
            mandatory=true
            versionRange="[1.21,1.22)"
            [[dependencies.chunky]]
            modId="jei"
            mandatory=false
            versionRange="[19,)"
            """;

        TomlMetadataScanner scanner = new TomlMetadataScanner();
        List<ModMetadata> mods = scanner.parseFallback(toml, ModType.FORGE, Path.of("chunky.jar"));

        assertThat(mods).hasSize(1);
        ModMetadata meta = mods.get(0);
        assertThat(meta.id()).isEqualTo("chunky");
        assertThat(meta.name()).isEqualTo("Chunky");
        assertThat(meta.version()).isEqualTo("1.4.23");
        assertThat(meta.mixinConfigs()).containsExactly("sample.mixins.json");
        assertThat(meta.dependencies()).containsOnlyKeys("minecraft");
        assertThat(meta.dependencies()).containsEntry("minecraft", ">=1.21 <1.22");
    }
}
