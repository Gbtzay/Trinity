package org.trinityloader.installer;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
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
        Path profileJson,
        Path backupDir,
        String runtimeModSha256,
        String earlyLocatorSha256
    ) {
        public InstallResult(
            Path dotMinecraft,
            String trinityVersion,
            String minecraftVersion,
            Path libraryJar,
            Path profileJson
        ) {
            this(dotMinecraft, trinityVersion, minecraftVersion, libraryJar, profileJson, null, null, null);
        }

        public String rollbackHint() {
            if (backupDir == null) {
                return null;
            }
            return "Previous Trinity files were backed up to " + backupDir.toAbsolutePath()
                + ". To roll back, restore the jars under " + backupDir.resolve("mods").toAbsolutePath()
                + " into " + dotMinecraft.resolve("mods").toAbsolutePath()
                + " and restore profile.json into " + profileJson.toAbsolutePath() + ".";
        }
    }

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
     * deploys the runtime mod and early locator jars into {@code mods/}.
     */
    public InstallResult installProduction(
        Path dotMinecraft,
        String trinityVersion,
        String mcVersion,
        NeoForgeInstall base,
        Path runtimeModJarSource,
        Path earlyLocatorJarSource
    ) throws IOException {
        return installProduction(dotMinecraft, trinityVersion, mcVersion, base,
            runtimeModJarSource, earlyLocatorJarSource, null, null);
    }

    /**
     * Production install with optional SHA-256 verification and automatic
     * upgrade backup of any prior Trinity runtime/locator jars and profile.
     */
    public InstallResult installProduction(
        Path dotMinecraft,
        String trinityVersion,
        String mcVersion,
        NeoForgeInstall base,
        Path runtimeModJarSource,
        Path earlyLocatorJarSource,
        String expectedRuntimeSha256,
        String expectedEarlyLocatorSha256
    ) throws IOException {
        Objects.requireNonNull(dotMinecraft, "dotMinecraft cannot be null");
        requireVersion(trinityVersion, "trinityVersion");
        requireVersion(mcVersion, "minecraftVersion");
        Objects.requireNonNull(base, "base cannot be null");
        Objects.requireNonNull(runtimeModJarSource, "runtimeModJarSource cannot be null");
        Objects.requireNonNull(earlyLocatorJarSource, "earlyLocatorJarSource cannot be null");
        if (!Files.isRegularFile(runtimeModJarSource)) {
            throw new IllegalArgumentException("Runtime mod jar not found: " + runtimeModJarSource);
        }
        if (!Files.isRegularFile(earlyLocatorJarSource)) {
            throw new IllegalArgumentException("Early locator jar not found: " + earlyLocatorJarSource);
        }

        String runtimeSha = sha256Hex(runtimeModJarSource);
        String locatorSha = sha256Hex(earlyLocatorJarSource);
        verifyExpectedChecksum("runtime mod jar", runtimeSha, expectedRuntimeSha256);
        verifyExpectedChecksum("early locator jar", locatorSha, expectedEarlyLocatorSha256);

        Path targetDir = dotMinecraft.toAbsolutePath().normalize();
        Path modsDir = targetDir.resolve("mods");
        Path runtimeModJar = modsDir.resolve(runtimeModJarSource.getFileName().toString());
        Path earlyLocatorJar = modsDir.resolve(earlyLocatorJarSource.getFileName().toString());
        if (runtimeModJar.equals(earlyLocatorJar)) {
            throw new IllegalArgumentException("Runtime mod and early locator jar names must differ");
        }

        Path backupDir = backupExistingProductionInstall(targetDir, mcVersion, modsDir);

        // 1. Trinity libraries on the version classpath. The runtime
        //    dependencies (tomlj, antlr4) ship inside the installer payload
        //    when present, or are copied from the running classpath; the
        //    profile references them so launchers put them on the classpath.
        Path libraryJar = LibraryDeployer.deployLibrary(targetDir, trinityVersion);
        deployRuntimeDependency(targetDir, "tomlj", "1.1.1", "tomlj-1.1.1.jar");
        deployRuntimeDependency(targetDir, "antlr4-runtime", "4.13.1", "antlr4-runtime-4.13.1.jar");

        // 2. Runtime mod and its service-layer locator are separate artifacts.
        Files.createDirectories(modsDir);
        removeStaleTrinityJars(modsDir, runtimeModJar, earlyLocatorJar);
        try (InputStream in = Files.newInputStream(runtimeModJarSource)) {
            Files.copy(in, runtimeModJar, StandardCopyOption.REPLACE_EXISTING);
        }
        try (InputStream in = Files.newInputStream(earlyLocatorJarSource)) {
            Files.copy(in, earlyLocatorJar, StandardCopyOption.REPLACE_EXISTING);
        }
        verifyExpectedChecksum("deployed runtime mod jar", sha256Hex(runtimeModJar), runtimeSha);
        verifyExpectedChecksum("deployed early locator jar", sha256Hex(earlyLocatorJar), locatorSha);

        // 3. Profile inheriting from the NeoForge base.
        ProfileGenerator.DeployedArtifacts artifacts = new ProfileGenerator().generateProductionProfile(
            targetDir, trinityVersion, mcVersion, base.profileId(), runtimeModJar);

        return new InstallResult(
            targetDir, trinityVersion, mcVersion, libraryJar, artifacts.profileJson(),
            backupDir, runtimeSha, locatorSha);
    }

    public static String sha256Hex(Path file) throws IOException {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            try (InputStream in = Files.newInputStream(file)) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) > 0) {
                    md.update(buf, 0, n);
                }
            }
            return HexFormat.of().formatHex(md.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static void verifyExpectedChecksum(String label, String actual, String expected) {
        if (expected == null || expected.isBlank()) {
            return;
        }
        String normalized = expected.trim().toLowerCase(Locale.ROOT);
        if (!normalized.equals(actual)) {
            throw new IllegalArgumentException("SHA-256 mismatch for " + label
                + ": expected " + normalized + ", got " + actual);
        }
    }

    private static boolean isTrinityManagedModJar(Path path) {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        return name.endsWith(".jar")
            && (name.startsWith("trinity-runtime-") || name.startsWith("trinity-early-locator-"));
    }

    private static Path backupExistingProductionInstall(Path targetDir, String mcVersion, Path modsDir)
        throws IOException {
        List<Path> existingJars = new ArrayList<>();
        if (Files.isDirectory(modsDir)) {
            try (var stream = Files.list(modsDir)) {
                stream.filter(Files::isRegularFile)
                    .filter(InstallerService::isTrinityManagedModJar)
                    .forEach(existingJars::add);
            }
        }
        Path existingProfile = targetDir.resolve("versions")
            .resolve("Trinity-" + mcVersion)
            .resolve("Trinity-" + mcVersion + ".json");
        boolean hasProfile = Files.isRegularFile(existingProfile);
        if (existingJars.isEmpty() && !hasProfile) {
            return null;
        }
        String stamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss-SSS"));
        Path backupDir = targetDir.resolve(".trinity").resolve("backups").resolve("upgrade-" + stamp);
        if (!existingJars.isEmpty()) {
            Path backupMods = backupDir.resolve("mods");
            Files.createDirectories(backupMods);
            for (Path jar : existingJars) {
                Files.copy(jar, backupMods.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            }
        }
        if (hasProfile) {
            Files.createDirectories(backupDir);
            Files.copy(existingProfile, backupDir.resolve("profile.json"), StandardCopyOption.REPLACE_EXISTING);
        }
        return backupDir;
    }

    private static void removeStaleTrinityJars(Path modsDir, Path newRuntime, Path newLocator)
        throws IOException {
        if (!Files.isDirectory(modsDir)) {
            return;
        }
        try (var stream = Files.list(modsDir)) {
            List<Path> stale = stream.filter(Files::isRegularFile)
                .filter(InstallerService::isTrinityManagedModJar)
                .filter(p -> !p.equals(newRuntime) && !p.equals(newLocator))
                .toList();
            for (Path p : stale) {
                Files.deleteIfExists(p);
            }
        }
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
