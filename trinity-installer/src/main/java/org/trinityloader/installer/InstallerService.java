package org.trinityloader.installer;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Shared installation workflow used by both the CLI and the graphical installer.
 */
public final class InstallerService {

    public record InstallResult(
        Path dotMinecraft,
        String trinityVersion,
        String minecraftVersion,
        Path libraryJar,
        Path profileJson
    ) {}

    public InstallResult install(Path dotMinecraft, String trinityVersion, String minecraftVersion)
        throws IOException {
        Objects.requireNonNull(dotMinecraft, "dotMinecraft cannot be null");
        requireVersion(trinityVersion, "trinityVersion");
        requireVersion(minecraftVersion, "minecraftVersion");

        Path targetDir = dotMinecraft.toAbsolutePath().normalize();
        Path libraryJar = LibraryDeployer.deployLibrary(targetDir, trinityVersion);
        Path profileJson = new ProfileGenerator().generateProfile(targetDir, trinityVersion, minecraftVersion);

        return new InstallResult(
            targetDir, trinityVersion, minecraftVersion, libraryJar, profileJson);
    }

    private static void requireVersion(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
