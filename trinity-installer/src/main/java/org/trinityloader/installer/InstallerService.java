package org.trinityloader.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.Objects;

/**
 * Shared installation workflow used by both the CLI and the graphical installer.
 */
public final class InstallerService {

    /** Deployment target identifiers detected on the machine. */
    public record NeoForgeInstall(String profileId, String neoforgeVersion) {}

    public record InstallResult(
        Path dotMinecraft,
        String trinityVersion,
        String minecraftVersion,
        Path libraryJar,
        Path profileJson
    ) {}

    public InstallResult install(Path dotMinecraft, String trinityVersion, String mcVersion)
        throws IOException {
        Objects.requireNonNull(dotMinecraft, "dotMinecraft cannot be null");
        requireVersion(trinityVersion, "trinityVersion");
        requireVersion(mcVersion, "minecraftVersion");

        Path targetDir = dotMinecraft.toAbsolutePath().normalize();
        Path libraryJar = LibraryDeployer.deployLibrary(targetDir, trinityVersion);
        Path profileJson = new ProfileGenerator().generateProfile(targetDir, trinityVersion, mcVersion);

        return new InstallResult(
            targetDir, trinityVersion, mcVersion, libraryJar, profileJson);
    }

    /**
     * Production install: inherits from a detected NeoForge base profile and
     * deploys the runtime mod jar into {@code mods/}.
     */
    public InstallResult installProduction(
        Path dotMinecraft,
        String trinityVersion,
        String mcVersion,
        NeoForgeInstall base,
        Path runtimeModJarSource
    ) throws IOException {
        Objects.requireNonNull(dotMinecraft, "dotMinecraft cannot be null");
        requireVersion(trinityVersion, "trinityVersion");
        requireVersion(mcVersion, "minecraftVersion");
        Objects.requireNonNull(base, "base cannot be null");
        Objects.requireNonNull(runtimeModJarSource, "runtimeModJarSource cannot be null");
        if (!Files.isRegularFile(runtimeModJarSource)) {
            throw new IllegalArgumentException("Runtime mod jar not found: " + runtimeModJarSource);
        }

        Path targetDir = dotMinecraft.toAbsolutePath().normalize();

        // 1. Trinity libraries on the version classpath. The runtime
        //    dependencies (tomlj, antlr4) ship inside the installer payload
        //    when present, or are copied from the running classpath; the
        //    profile references them so launchers put them on the classpath.
        Path libraryJar = LibraryDeployer.deployLibrary(targetDir, trinityVersion);
        deployRuntimeDependency(targetDir, "tomlj", "1.1.1", "tomlj-1.1.1.jar");
        deployRuntimeDependency(targetDir, "antlr4-runtime", "4.13.1", "antlr4-runtime-4.13.1.jar");

        // 2. Runtime mod into mods/ so FML loads Trinity during construction.
        Path modsDir = targetDir.resolve("mods");
        Files.createDirectories(modsDir);
        Path runtimeModJar = modsDir.resolve(runtimeModJarSource.getFileName().toString());
        try (InputStream in = Files.newInputStream(runtimeModJarSource)) {
            Files.copy(in, runtimeModJar, StandardCopyOption.REPLACE_EXISTING);
        }

        // 3. Profile inheriting from the NeoForge base.
        ProfileGenerator.DeployedArtifacts artifacts = new ProfileGenerator().generateProductionProfile(
            targetDir, trinityVersion, mcVersion, base.profileId(), runtimeModJar);

        return new InstallResult(
            targetDir, trinityVersion, mcVersion, libraryJar, artifacts.profileJson());
    }

    /**
     * Detects installed NeoForge versions usable as base profiles, newest
     * match for the given Minecraft version first.
     */
    public List<NeoForgeInstall> detectNeoForgeInstalls(Path dotMinecraft, String mcVersion)
        throws IOException {
        Objects.requireNonNull(dotMinecraft, "dotMinecraft cannot be null");
        Path versionsDir = dotMinecraft.resolve("versions");
        if (!Files.isDirectory(versionsDir)) {
            return List.of();
        }

        String prefix = mcVersion + "-neoforge-";
        java.util.ArrayList<NeoForgeInstall> found = new java.util.ArrayList<>();
        try (var stream = Files.list(versionsDir)) {
            stream.filter(Files::isDirectory)
                .map(dir -> dir.getFileName().toString())
                .filter(name -> name.startsWith(prefix))
                .sorted(String::compareTo)
                .forEach(name -> found.add(new NeoForgeInstall(
                    name, name.substring(prefix.length()))));
        }
        return found;
    }


    /**
     * Deploys one Trinity runtime dependency into the library layout,
     * extracting it from the installer's own classpath (it is on there as an
     * installer dependency) when no bundled payload exists.
     */
    private void deployRuntimeDependency(Path dotMinecraftDir, String artifactId,
                                         String version, String jarName) throws IOException {
        Path libDir = dotMinecraftDir.resolve("libraries")
            .resolve("org").resolve("tomlj".equals(artifactId) ? "tomlj" : artifactId)
            .resolve(artifactId).resolve(version);
        Files.createDirectories(libDir);
        Path target = libDir.resolve(jarName);
        if (Files.exists(target)) {
            return;
        }
        try (InputStream is = InstallerService.class.getClassLoader()
                .getResourceAsStream("payload/" + jarName)) {
            if (is != null) {
                try (is) {
                    Files.copy(is, target, StandardCopyOption.REPLACE_EXISTING);
                    return;
                }
            }
        }
        // Fallback: copy from this installer's own classpath location.
        String resource = "/" + jarName;
        try (InputStream is = InstallerService.class.getResourceAsStream(resource)) {
            if (is != null) {
                try (is) {
                    Files.copy(is, target, StandardCopyOption.REPLACE_EXISTING);
                }
            } else {
                System.out.println("[Trinity] Warning: " + artifactId + " not found in installer payload; "
                    + "the profile references it but the jar must be fetched by the launcher's "
                    + "library resolution or installed manually.");
            }
        }
    }

    private static void requireVersion(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " must not be blank");
        }
    }
}
