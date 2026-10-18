package org.trinityloader.installer;

import org.junit.jupiter.api.Test;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class MinecraftPathDetectorTest {
    @Test
    void testDetectDefaultPathReturnsNonNull() {
        Path defaultPath = MinecraftPathDetector.detectDefault();
        assertThat(defaultPath).isNotNull();
        assertThat(defaultPath.toString()).contains(".minecraft");
    }

    @Test
    void testExplicitSystemPropertyOverride() {
        String original = System.getProperty("trinity.dotMinecraft");
        try {
            System.setProperty("trinity.dotMinecraft", "/custom/test/path/.minecraft");
            Path detected = MinecraftPathDetector.detectDefault();
            assertThat(detected).isEqualTo(Path.of("/custom/test/path/.minecraft"));
        } finally {
            if (original != null) {
                System.setProperty("trinity.dotMinecraft", original);
            } else {
                System.clearProperty("trinity.dotMinecraft");
            }
        }
    }
}
