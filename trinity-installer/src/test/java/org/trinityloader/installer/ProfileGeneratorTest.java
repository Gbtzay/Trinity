package org.trinityloader.installer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class ProfileGeneratorTest {
    @Test
    void testGenerateValidLauncherProfile(@TempDir Path tempDir) throws Exception {
        ProfileGenerator generator = new ProfileGenerator();
        Path profileJson = generator.generateProfile(tempDir, "1.0.0", "1.21.1");

        assertThat(Files.exists(profileJson)).isTrue();
        Path expectedPath = tempDir.resolve("versions").resolve("Trinity-1.21.1").resolve("Trinity-1.21.1.json");
        assertThat(profileJson).isEqualTo(expectedPath);

        String content = Files.readString(profileJson);
        assertThat(content).contains("\"id\": \"Trinity-1.21.1\"");
        assertThat(content).contains("\"inheritsFrom\": \"1.21.1\"");
        assertThat(content).contains("\"type\": \"release\"");
        assertThat(content).contains("org.trinityloader.core.TrinityLauncher");
        assertThat(content).contains("\"game\"");
        assertThat(content).contains("\"--trinity.version\"");
        assertThat(content).contains("\"1.0.0\"");
        assertThat(content).contains("\"libraries\"");
        assertThat(content).contains("org.trinityloader:trinity-loader:1.0.0");
    }

    @Test
    void testGenerateProfileDifferentVersion(@TempDir Path tempDir) throws Exception {
        ProfileGenerator generator = new ProfileGenerator();
        Path profileJson = generator.generateProfile(tempDir, "2.3.4", "1.20.4");

        assertThat(Files.exists(profileJson)).isTrue();
        String content = Files.readString(profileJson);
        assertThat(content).contains("\"id\": \"Trinity-1.20.4\"");
        assertThat(content).contains("\"inheritsFrom\": \"1.20.4\"");
        assertThat(content).contains("\"2.3.4\"");
        assertThat(content).contains("org.trinityloader:trinity-loader:2.3.4");
    }

    @Test
    void testGenerateProfileNullChecks(@TempDir Path tempDir) {
        ProfileGenerator generator = new ProfileGenerator();
        assertThatThrownBy(() -> generator.generateProfile(null, "1.0.0", "1.21.1"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> generator.generateProfile(tempDir, null, "1.21.1"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> generator.generateProfile(tempDir, "1.0.0", null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void testInstallerMainExecution(@TempDir Path tempDir) throws Exception {
        InstallerMain.main(new String[]{tempDir.toString(), "1.0.0", "1.21.1"});

        Path expectedJson = tempDir.resolve("versions").resolve("Trinity-1.21.1").resolve("Trinity-1.21.1.json");
        assertThat(Files.exists(expectedJson)).isTrue();

        Path expectedLib = tempDir.resolve("libraries")
                .resolve("org")
                .resolve("trinityloader")
                .resolve("trinity-loader")
                .resolve("1.0.0")
                .resolve("trinity-loader-1.0.0.jar");
        assertThat(Files.exists(expectedLib)).isTrue();
    }
}
