package org.trinityloader.core;

import org.junit.jupiter.api.Test;
import java.net.URI;
import java.net.URL;
import static org.assertj.core.api.Assertions.assertThat;

public class TrinityClassLoaderTest {
    @Test
    void testClassLoaderHierarchy() {
        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader());
        assertThat(classLoader.getName()).isEqualTo("TrinityGameClassLoader");
    }

    @Test
    void testAddJarUrl() throws Exception {
        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader());
        URL dummy = URI.create("file:///dummy.jar").toURL();
        classLoader.addJarUrl(dummy);
        assertThat(classLoader.getURLs()).contains(dummy);
    }

    @Test
    void testLauncherExecution() {
        // Simple smoke test for launcher main entry point
        TrinityLauncher.main(new String[0]);
    }
}
