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
    @Test
    void failedUpgradeRestoresAlreadyReplacedFiles(@TempDir Path root) throws Exception {
        var service = new InstallerService();
        var base = new InstallerService.NeoForgeInstall("neoforge-21.1.264", "21.1.264");
        Path runtime = fakeRuntimeMod(root);
        Path locator = fakeEarlyLocator(root);
        var first = service.installProduction(root, "1.0.0-rc.1", "1.21.1", base, runtime, locator);
        String previousProfile = Files.readString(first.profileJson());
        String previousLibrary = InstallerService.sha256Hex(first.libraryJar());
        Path conflict = Files.createDirectory(root.resolve("mods/trinity-early-locator-new.jar"));
        Path nextLocator = Files.copy(locator, root.resolve(conflict.getFileName()));
        Files.writeString(runtime, "changed payload");
        assertThatThrownBy(() -> service.installProduction(
            root, "1.0.0-rc.1", "1.21.1", base, runtime, nextLocator))
            .isInstanceOf(java.io.IOException.class).hasMessageContaining("non-regular");
        assertThat(conflict).isDirectory();
        assertThat(InstallerService.sha256Hex(first.libraryJar())).isEqualTo(previousLibrary);
        assertThat(Files.readString(first.profileJson())).isEqualTo(previousProfile);
        assertThat(InstallerService.sha256Hex(root.resolve("mods").resolve(runtime.getFileName())))
            .isEqualTo(first.runtimeModSha256());
    }

    @Test
    void repeatedInstallAndBadChecksumPreserveInstance(@TempDir Path root) throws Exception {
        var service = new InstallerService();
        var base = new InstallerService.NeoForgeInstall("neoforge-21.1.264", "21.1.264");
        Path runtime = fakeRuntimeMod(root);
        Path locator = fakeEarlyLocator(root);
        for (String name : List.of("config/test.toml", "saves/world/level.dat", "mods/other.jar")) {
            Path file = root.resolve(name);
            Files.createDirectories(file.getParent());
            Files.writeString(file, "original");
        }
        var first = service.installProduction(root, "1.0.0", "1.21.1", base, runtime, locator);
        Path installed = root.resolve("mods").resolve(runtime.getFileName());
        Path installedLocator = root.resolve("mods").resolve(locator.getFileName());
        var second = service.installProduction(root, "1.0.0", "1.21.1", base, installed, installedLocator);
        assertThat(second.runtimeModSha256()).isEqualTo(first.runtimeModSha256());
        assertThatThrownBy(() -> service.installProduction(root, "1.0.1", "1.21.1", base,
            runtime, locator, first.runtimeModSha256(), "0".repeat(64)))
            .hasMessageContaining("SHA-256 mismatch");
        assertThat(InstallerService.sha256Hex(installedLocator)).isEqualTo(first.earlyLocatorSha256());
        assertThat(Files.readString(first.profileJson())).contains("1.0.0").doesNotContain("1.0.1");
        for (String name : List.of("config/test.toml", "saves/world/level.dat", "mods/other.jar")) {
            assertThat(Files.readString(root.resolve(name))).isEqualTo("original");
        }
    }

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

    private static Path fakeEarlyLocator(Path dir) throws Exception {
        Path jar = dir.resolve("trinity-early-locator-all.jar");
        try (JarOutputStream out = new JarOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry(
                "META-INF/services/net.neoforged.neoforgespi.locating.IDependencyLocator"));
            out.write("org.trinityloader.runtime.neoforge.locator.TrinityEarlyLocator\n"
                .getBytes());
            out.closeEntry();
        }
        return jar;
    }

    @Test
    void testProductionInstallDeploysRuntimeAndEarlyLocator(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Path runtimeMod = fakeRuntimeMod(tempDir);
        Path earlyLocator = fakeEarlyLocator(tempDir);

        InstallerService.InstallResult result = new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1",
            new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264"),
            runtimeMod, earlyLocator);

        assertThat(result.libraryJar()).exists();
        Path modsDir = tempDir.resolve("mods");
        assertThat(modsDir.resolve("trinity-runtime-all.jar")).exists();
        assertThat(modsDir.resolve("trinity-early-locator-all.jar")).exists();

        JsonObject json = JsonParser.parseString(Files.readString(result.profileJson())).getAsJsonObject();
        assertThat(json.get("id").getAsString()).isEqualTo("Trinity-1.21.1");
        assertThat(json.get("inheritsFrom").getAsString()).isEqualTo("1.21.1-neoforge-21.1.264");
        assertThat(json.getAsJsonObject("arguments").getAsJsonArray("game").toString())
            .contains("--trinity.version", "1.0.0");
        assertThat(json.getAsJsonArray("libraries").get(0).getAsJsonObject().get("name").getAsString())
            .isEqualTo("org.trinityloader:trinity-loader:1.0.0");
        assertThat(json.has("mainClass")).isFalse();
    }

    @Test
    void testProductionInstallRejectsMissingRuntimeModJar(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Path earlyLocator = fakeEarlyLocator(tempDir);

        assertThatThrownBy(() -> new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1",
            new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264"),
            tempDir.resolve("does-not-exist.jar"), earlyLocator))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Runtime mod jar not found");
    }

    @Test
    void testProductionInstallRejectsMissingEarlyLocatorJar(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Path runtimeMod = fakeRuntimeMod(tempDir);

        assertThatThrownBy(() -> new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1",
            new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264"),
            runtimeMod, tempDir.resolve("does-not-exist.jar")))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("Early locator jar not found");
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
    void testProductionInstallVerifiesSha256AndRejectsMismatch(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Path runtimeMod = fakeRuntimeMod(tempDir);
        Path earlyLocator = fakeEarlyLocator(tempDir);
        String runtimeSha = InstallerService.sha256Hex(runtimeMod);
        String locatorSha = InstallerService.sha256Hex(earlyLocator);
        var base = new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264");

        assertThatThrownBy(() -> new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1", base, runtimeMod, earlyLocator,
            "0000000000000000000000000000000000000000000000000000000000000000", locatorSha))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("SHA-256 mismatch");
        assertThat(tempDir.resolve("mods")).doesNotExist();

        InstallerService.InstallResult ok = new InstallerService().installProduction(
            tempDir, "1.0.0", "1.21.1", base, runtimeMod, earlyLocator, runtimeSha, locatorSha);
        assertThat(ok.runtimeModSha256()).isEqualTo(runtimeSha);
        assertThat(ok.earlyLocatorSha256()).isEqualTo(locatorSha);
        assertThat(ok.backupDir()).isNull();
    }

    @Test
    void testProductionUpgradeBacksUpAndRemovesStaleJars(@TempDir Path tempDir) throws Exception {
        fakeNeoForgeInstall(tempDir);
        Path v1Dir = Files.createDirectories(tempDir.resolve("src-v1"));
        Path v2Dir = Files.createDirectories(tempDir.resolve("src-v2"));
        Path runtimeV1 = v1Dir.resolve("trinity-runtime-1.0.0-all.jar");
        Path locatorV1 = v1Dir.resolve("trinity-early-locator-1.0.0-all.jar");
        Files.copy(fakeRuntimeMod(v1Dir), runtimeV1);
        Files.copy(fakeEarlyLocator(v1Dir), locatorV1);
        Path runtimeV2 = v2Dir.resolve("trinity-runtime-1.0.1-all.jar");
        Path locatorV2 = v2Dir.resolve("trinity-early-locator-1.0.1-all.jar");
        Files.copy(fakeRuntimeMod(v2Dir), runtimeV2);
        Files.copy(fakeEarlyLocator(v2Dir), locatorV2);
        var base = new InstallerService.NeoForgeInstall("1.21.1-neoforge-21.1.264", "21.1.264");

        InstallerService service = new InstallerService();
        service.installProduction(tempDir, "1.0.0", "1.21.1", base, runtimeV1, locatorV1);
        assertThatThrownBy(() -> service.installProduction(
            tempDir, "1.0.1", "1.21.1", base, runtimeV2, locatorV1))
            .hasMessageContaining("same release");
        assertThat(tempDir.resolve("mods").resolve(runtimeV1.getFileName())).isRegularFile();
        InstallerService.InstallResult upgraded =
            service.installProduction(tempDir, "1.0.1", "1.21.1", base, runtimeV2, locatorV2);

        Path modsDir = tempDir.resolve("mods");
        assertThat(modsDir.resolve("trinity-runtime-1.0.1-all.jar")).exists();
        assertThat(modsDir.resolve("trinity-early-locator-1.0.1-all.jar")).exists();
        assertThat(modsDir.resolve("trinity-runtime-1.0.0-all.jar")).doesNotExist();
        assertThat(modsDir.resolve("trinity-early-locator-1.0.0-all.jar")).doesNotExist();
        assertThat(upgraded.backupDir()).isNotNull().isDirectory();
        assertThat(upgraded.backupDir().resolve("mods").resolve("trinity-runtime-1.0.0-all.jar")).exists();
        assertThat(upgraded.backupDir().resolve("profile.json")).exists();
        assertThat(upgraded.rollbackHint()).contains("restore");
    }
}
