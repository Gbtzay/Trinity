package org.trinityloader.runtime.neoforge.bridge;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.jar.JarFile;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class EarlyRemapSupportTest {

    @Test
    void stagedPluginCanResolveItsNamedSelectorThroughItsRefmap(@TempDir Path tempDir) throws Exception {
        Path input = tempDir.resolve("mapped.jar");
        String descriptor = "{\"refmap\":\"selector-map.json\"}";
        try (var out = new ZipOutputStream(Files.newOutputStream(input))) {
            out.putNextEntry(new ZipEntry("sample.mixins.json"));
            out.write(descriptor.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new ZipEntry("selector-map.json"));
            out.write("{\"mappings\":{}}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        Path staged = EarlyRemapSupport.stageAsGameLibraries(List.of(input), tempDir.resolve("gamelib")).getFirst();
        try (var jar = new JarFile(staged.toFile()); var config = jar.getInputStream(jar.getEntry("sample.mixins.json"))) {
            assertThat(new String(config.readAllBytes(), StandardCharsets.UTF_8)).isEqualTo(descriptor);
            assertThat(jar.getEntry("selector-map.json")).isNotNull();
            assertThat(jar.getManifest().getMainAttributes().getValue("FMLModType")).isEqualTo("GAMELIBRARY");
        }
    }

    @Test
    void createsTheStagingDirectoryBeforeWritingMixinJars(@TempDir Path tempDir) throws Exception {
        Path inputJar = tempDir.resolve("sample-mixin.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(inputJar))) {
            out.putNextEntry(new ZipEntry("sample.mixins.json"));
            out.write("{\"package\":\"example\"}".getBytes());
            out.closeEntry();
        }

        Path stagingDir = tempDir.resolve("cache/gamelib");
        List<Path> staged = EarlyRemapSupport.stageAsGameLibraries(List.of(inputJar), stagingDir);

        assertThat(staged).hasSize(1);
        assertThat(staged.get(0)).exists();
        assertThat(staged.get(0).getParent()).isEqualTo(stagingDir);
    }

    @Test
    void stagesSyntheticLowcodeAccessTransformerMod(@TempDir Path tempDir) throws Exception {
        List<String> rules = List.of(
            "public-f net.minecraft.world.item.crafting.Ingredient",
            "public net.minecraft.world.item.crafting.Ingredient <init>(Ljava/util/stream/Stream;)V"
        );
        Path atJar = EarlyRemapSupport.stageAccessTransformerMod(rules, tempDir.resolve("gamelib"));

        assertThat(atJar).isNotNull().exists();
        try (var jar = new JarFile(atJar.toFile())) {
            assertThat(jar.getEntry("META-INF/neoforge.mods.toml")).isNotNull();
            assertThat(jar.getEntry("META-INF/accesstransformer.cfg")).isNotNull();
            String toml = new String(
                jar.getInputStream(jar.getEntry("META-INF/neoforge.mods.toml")).readAllBytes(),
                StandardCharsets.UTF_8);
            String cfg = new String(
                jar.getInputStream(jar.getEntry("META-INF/accesstransformer.cfg")).readAllBytes(),
                StandardCharsets.UTF_8);
            assertThat(toml).contains("modLoader=\"lowcodefml\"");
            assertThat(toml).contains("file=\"META-INF/accesstransformer.cfg\"");
            assertThat(cfg).contains("public-f net.minecraft.world.item.crafting.Ingredient");
        }
    }

    @Test
    void mergesNestedLibrariesWhileExcludingReservedPackagesAndMixinConfigs(@TempDir Path tempDir) throws Exception {
        Path libA = tempDir.resolve("lib-a.jar");
        try (var out = new ZipOutputStream(Files.newOutputStream(libA))) {
            out.putNextEntry(new ZipEntry("net/fabricmc/fabric/api/command/v2/CommandRegistrationCallback.class"));
            out.write(new byte[] {1, 2, 3});
            out.closeEntry();
            out.putNextEntry(new ZipEntry("net/fabricmc/fabric/api/networking/v1/ServerPlayNetworking.class"));
            out.write(new byte[] {4, 5, 6});
            out.closeEntry();
            out.putNextEntry(new ZipEntry("lib-a.mixins.json"));
            out.write("{}".getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
        Path merged = EarlyRemapSupport.stageMergedNestedLibraries(
            List.of(libA),
            java.util.Set.of("net.fabricmc.fabric.api.networking.v1"),
            tempDir.resolve("gamelib")
        );

        assertThat(merged).isNotNull().exists();
        try (var jar = new JarFile(merged.toFile())) {
            assertThat(jar.getManifest().getMainAttributes().getValue("FMLModType")).isEqualTo("GAMELIBRARY");
            assertThat(jar.getEntry("net/fabricmc/fabric/api/command/v2/CommandRegistrationCallback.class")).isNotNull();
            assertThat(jar.getEntry("net/fabricmc/fabric/api/networking/v1/ServerPlayNetworking.class")).isNull();
            assertThat(jar.getEntry("lib-a.mixins.json")).isNull();
        }
    }
}
