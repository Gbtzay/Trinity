package org.trinityloader.installer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarOutputStream;
import java.util.zip.ZipEntry;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class InstallerServiceProductionTest {

    private static void fakeNeoForgeInstall(Path dotMinecraft) throws Exception {
        Path versionDir = dotMinecraft.resolve("versions").resolve("1.21.1-neoforge-21.1.264");
        Files.createDirectories(versionDir);
        Files.writeString(versionDir.resolve("1.21.1-neoforge-21.1.264.json"), "{}");
    }

    private static Path fakeRuntimeMod(Path dir) throws Exception {
        Path jar = dir.resolve("trinity-runtime-all.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry("META-INF/neoforge.mods.toml"));
            out.write("modLoader=\"javafml\"".getBytes());
            out.closeEntry();
        }
        return jar;
    }

    @Test
    void testDetectsNeoForgeBaseProfiles(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Files.createDirectories(tempDir.resolve("versions").resolve("1.21.1"));
        Files.createDirectories(tempDir.resolve("versions").resolve("1.20.1-neoforge-20.1.0"));

        List<InstallerService.NeoForgeInstall> found =
            new InstallerService().detectNeoForgeInstalls(tempDir, "1.21.1");

        assertThat(found).hasSize(1);
        assertThat(found.get(0).profileId()).isEqualTo("1.21.1-neoforge-21.1.264");
        assertThat(found.get(0).neoforgeVersion()).isEqualTo("21.1.264");
    }

    @Test
    void testProductionInstallInheritsNeoForgeAndDeploysMod(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Path runtimeMod = fakeRuntimeMod(tempDir);

        InstallerService.InstallResult result = new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1",
            new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264"),
            runtimeMod);

        // Library deployed under libraries/
        assertThat(result.libraryJar()).exists();
        assertThat(result.libraryJar().toString().replace('\\', '/'))
            .contains("libraries/org/trinityloader/trinity-loader/1.0.0");

        // Runtime mod deployed into mods/
        Path deployedMod = tempDir.resolve("mods").resolve("trinity-runtime-all.jar");
        assertThat(deployedMod).exists();

        // Profile inherits from the NeoForge base and carries Trinity arguments
        JsonObject json = JsonParser.parseString(Files.readString(result.profileJson())).getAsJsonObject();
        assertThat(json.get("id").getAsString()).isEqualTo("Trinity-1.21.1");
        assertThat(json.get("inheritsFrom").getAsString()).isEqualTo("1.21.1-neoforge-21.1.264");
        assertThat(json.getAsJsonObject("arguments").getAsJsonArray("game").toString())
            .contains("--trinity.version", "1.0.0");
        assertThat(json.getAsJsonArray("libraries").get(0).getAsJsonObject().get("name").getAsString())
            .isEqualTo("org.trinityloader:trinity-loader:1.0.0");
        // Production profiles do not override the main class (FML owns it).
        assertThat(json.has("mainClass")).isFalse();
    }

    @Test
    void testStandaloneProfileKeepsLauncherMainClass(@TempDir Path tempDir) throws Exception {
        InstallerService.InstallResult result =
            new InstallerService().install(tempDir, "1.0.0", "1.21.1");

        JsonObject json = JsonParser.parseString(Files.readString(result.profileJson())).getAsJsonObject();
        assertThat(json.get("inheritsFrom").getAsString()).isEqualTo("1.21.1");
        assertThat(json.get("mainClass").getAsString())
            .isEqualTo("org.trinityloader.core.TrinityLauncher");
    }

    @Test
    void testProductionInstallRejectsMissingModJar(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);

        assertThatThrownBy(() -> new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1",
            new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264"),
            tempDir.resolve("does-not-exist.jar")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Runtime mod jar not found");
    }
}
