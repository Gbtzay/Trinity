package org.trinityloader.installer;

import java.nio.file.Path;
import java.util.Locale;

/**
 * Automatically discovers the target .minecraft directory on Windows, macOS, and Linux.
 */
public class MinecraftPathDetector {

    public static Path detectDefault() {
        // 1. System property override
        String sysProp = System.getProperty("trinity.dotMinecraft");
        if (sysProp != null && !sysProp.isBlank()) {
            return Path.of(sysProp.trim());
        }

        // 2. Environment variable override
        String envProp = System.getenv("MINECRAFT_PATH");
        if (envProp != null && !envProp.isBlank()) {
            return Path.of(envProp.trim());
        }

        String osName = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        String userHome = System.getProperty("user.home", ".");

        // 3. Windows
        if (osName.contains("win")) {
            String appData = System.getenv("APPDATA");
            if (appData != null && !appData.isBlank()) {
                return Path.of(appData, ".minecraft");
            }
            return Path.of(userHome, "AppData", "Roaming", ".minecraft");
        }

        // 4. macOS
        if (osName.contains("mac") || osName.contains("darwin")) {
            return Path.of(userHome, "Library", "Application Support", "minecraft");
        }

        // 5. Linux / Unix
        return Path.of(userHome, ".minecraft");
    }
}
