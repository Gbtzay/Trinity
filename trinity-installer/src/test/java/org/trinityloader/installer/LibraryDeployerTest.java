package org.trinityloader.installer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class LibraryDeployerTest {
    @Test
    void testDeployLibraryCreatesMavenHierarchy(@TempDir Path tempDir) throws Exception {
        byte[] dummyJarBytes = "PK\u0003\u0004dummy-jar-content".getBytes();

        Path deployed = LibraryDeployer.deployLibrary(
                tempDir,
                "1.0.0",
                new ByteArrayInputStream(dummyJarBytes)
        );

        assertThat(Files.exists(deployed)).isTrue();
        assertThat(deployed.getFileName().toString()).isEqualTo("trinity-loader-1.0.0.jar");
        assertThat(deployed.toString()).contains("libraries/org/trinityloader/trinity-loader/1.0.0".replace('/', java.io.File.separatorChar));
        assertThat(Files.readAllBytes(deployed)).isEqualTo(dummyJarBytes);
    }
}
