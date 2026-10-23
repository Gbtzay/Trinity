package org.trinityloader.installer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.jar.JarFile;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class InstallerServiceTest {

    @Test
    void testInstallsLibraryAndProfile(@TempDir Path tempDir) throws Exception {
        InstallerService.InstallResult result =
            new InstallerService().install(tempDir, "1.2.3", "1.21.1");

        assertThat(result.dotMinecraft()).isEqualTo(tempDir.toAbsolutePath().normalize());
        assertThat(result.libraryJar()).exists();
        assertThat(result.libraryJar().toString().replace('\\', '/'))
            .contains("libraries/org/trinityloader/trinity-loader/1.2.3");

        try (JarFile jar = new JarFile(result.libraryJar().toFile())) {
            assertThat(jar.getManifest().getMainAttributes().getValue("Main-Class"))
                .isEqualTo("org.trinityloader.core.TrinityLauncher");
            assertThat(jar.getManifest().getMainAttributes().getValue("Implementation-Version"))
                .isEqualTo("1.2.3");
        }

        assertThat(result.profileJson()).exists();
        JsonObject json = JsonParser.parseString(Files.readString(result.profileJson())).getAsJsonObject();
        assertThat(json.get("id").getAsString()).isEqualTo("Trinity-1.21.1");
        assertThat(json.get("inheritsFrom").getAsString()).isEqualTo("1.21.1");
        assertThat(json.get("mainClass").getAsString())
            .isEqualTo("org.trinityloader.core.TrinityLauncher");
        assertThat(json.getAsJsonObject("arguments").getAsJsonArray("game").toString())
            .contains("--trinity.version", "1.2.3");
        assertThat(json.getAsJsonArray("libraries").get(0).getAsJsonObject().get("name").getAsString())
            .isEqualTo("org.trinityloader:trinity-loader:1.2.3");
    }

    @Test
    void testReinstallIsIdempotent(@TempDir Path tempDir) throws Exception {
        InstallerService service = new InstallerService();

        InstallerService.InstallResult first = service.install(tempDir, "1.0.0", "1.21.1");
        InstallerService.InstallResult second = service.install(tempDir, "1.0.0", "1.21.1");

        assertThat(second.libraryJar()).isEqualTo(first.libraryJar());
        assertThat(second.profileJson()).isEqualTo(first.profileJson());
        assertThat(second.libraryJar()).exists();
        assertThat(second.profileJson()).exists();
    }

    @Test
    void testInvalidArgumentsAreRejected(@TempDir Path tempDir) {
        assertThatThrownBy(() -> new InstallerService().install(tempDir, " ", "1.21.1"))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("trinityVersion");
        assertThatThrownBy(() -> new InstallerService().install(tempDir, "1.0.0", ""))
            .isInstanceOf(IllegalArgumentException.class)
            .hasMessageContaining("minecraftVersion");
        assertThatThrownBy(() -> new InstallerService().install(null, "1.0.0", "1.21.1"))
            .isInstanceOf(NullPointerException.class);
    }
}
