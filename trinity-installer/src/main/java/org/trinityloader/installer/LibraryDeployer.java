package org.trinityloader.installer;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Objects;
import java.util.jar.Attributes;
import java.util.jar.JarOutputStream;
import java.util.jar.Manifest;

/**
 * Deploys the Trinity loader library into the standard .minecraft/libraries/ directory
 * following Maven coordinate hierarchy conventions.
 */
public class LibraryDeployer {
    public static final String GROUP_PATH = "org/trinityloader";
    public static final String ARTIFACT_ID = "trinity-loader";

    public static Path deployLibrary(Path dotMinecraftDir, String trinityVersion) throws IOException {
        InputStream is = LibraryDeployer.class.getClassLoader().getResourceAsStream("payload/trinity-loader.jar");
        if (is != null) {
            try (is) {
                return deployLibrary(dotMinecraftDir, trinityVersion, is);
            }
        }

        // Development/Standalone mode fallback: generate self-contained manifest jar
        Manifest manifest = new Manifest();
        manifest.getMainAttributes().put(Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().put(new Attributes.Name("Implementation-Title"), "Trinity-Loader");
        manifest.getMainAttributes().put(new Attributes.Name("Implementation-Version"), trinityVersion);
        manifest.getMainAttributes().put(Attributes.Name.MAIN_CLASS, "org.trinityloader.core.TrinityLauncher");

        java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
        try (JarOutputStream jos = new JarOutputStream(baos, manifest)) {
            // Placeholder manifest entry
        }
        return deployLibrary(dotMinecraftDir, trinityVersion, new ByteArrayInputStream(baos.toByteArray()));
    }

    public static Path deployLibrary(Path dotMinecraftDir, String trinityVersion, InputStream sourceJarStream) throws IOException {
        Objects.requireNonNull(dotMinecraftDir, "dotMinecraftDir cannot be null");
        Objects.requireNonNull(trinityVersion, "trinityVersion cannot be null");
        Objects.requireNonNull(sourceJarStream, "sourceJarStream cannot be null");

        Path libDir = dotMinecraftDir.resolve("libraries")
                .resolve(GROUP_PATH.replace('/', java.io.File.separatorChar))
                .resolve(ARTIFACT_ID)
                .resolve(trinityVersion);
        Files.createDirectories(libDir);

        return deployLibraryStream(libDir, ARTIFACT_ID + "-" + trinityVersion + ".jar", sourceJarStream);
    }

    /**
     * Copies an already-built jar into the Maven-convention library layout
     * under the given artifact id, with brief retries for Windows file locks
     * held by a running game process.
     */
    public static Path deployLibraryFile(Path dotMinecraftDir, String version,
                                         String artifactId, Path sourceJar)
        throws IOException, InterruptedException {
        Path libDir = dotMinecraftDir.resolve("libraries")
            .resolve(GROUP_PATH.replace('/', java.io.File.separatorChar))
            .resolve(artifactId)
            .resolve(version);
        Files.createDirectories(libDir);
        Path targetJar = libDir.resolve(sourceJar.getFileName().toString());
        IOException last = null;
        for (int attempt = 0; attempt < 5; attempt++) {
            try (InputStream in = Files.newInputStream(sourceJar)) {
                return deployLibraryStream(libDir, targetJar.getFileName().toString(), in);
            } catch (java.nio.file.FileSystemException e) {
                last = e;
                Thread.sleep(500);
            }
        }
        throw last;
    }

    /** Shared copy-then-atomic-move used by both deployment paths. */
    private static Path deployLibraryStream(Path libDir, String jarFileName, InputStream source)
        throws IOException {
        Path targetJar = libDir.resolve(jarFileName);
        Path tempFile = libDir.resolve(jarFileName + ".tmp");
        Files.copy(source, tempFile, StandardCopyOption.REPLACE_EXISTING);
        Files.move(tempFile, targetJar, StandardCopyOption.REPLACE_EXISTING);
        return targetJar;
    }
}
