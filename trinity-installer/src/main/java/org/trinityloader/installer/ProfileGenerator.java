package org.trinityloader.installer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ProfileGenerator {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    /** Deployment layout the installer produces. */
    public record DeployedArtifacts(Path libraryJar, Path runtimeModJar, Path profileJson) {}

    public Path generateProfile(Path dotMinecraftDir, String trinityVersion, String mcVersion) throws IOException {
        return generateProfile(dotMinecraftDir, trinityVersion, mcVersion,
            defaultBaseProfile(mcVersion), false, null).profileJson();
    }

    /**
     * Production profile: inherits from the installed NeoForge base profile,
     * adds Trinity's libraries and JVM/program arguments.
     *
     * @param baseProfileId the NeoForge version id to inherit (e.g. {@code 1.21.1-neoforge-21.1.264})
     * @param runtimeModJar the runtime mod jar to reference; when non-null the
     *                      caller deploys it into {@code mods/} and it is not
     *                      listed as a library
     */
    public DeployedArtifacts generateProductionProfile(
        Path dotMinecraftDir,
        String trinityVersion,
        String mcVersion,
        String baseProfileId,
        Path runtimeModJar
    ) throws IOException {
        return generateProfile(dotMinecraftDir, trinityVersion, mcVersion,
            baseProfileId, true, runtimeModJar);
    }

    private DeployedArtifacts generateProfile(
        Path dotMinecraftDir,
        String trinityVersion,
        String mcVersion,
        String baseProfileId,
        boolean production,
        Path runtimeModJar
    ) throws IOException {
        Objects.requireNonNull(dotMinecraftDir, "dotMinecraftDir cannot be null");
        Objects.requireNonNull(trinityVersion, "trinityVersion cannot be null");
        Objects.requireNonNull(mcVersion, "mcVersion cannot be null");

        String profileName = "Trinity-" + mcVersion;
        Path versionDir = dotMinecraftDir.resolve("versions").resolve(profileName);
        Files.createDirectories(versionDir);

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", profileName);
        root.put("inheritsFrom", production ? baseProfileId : mcVersion);
        root.put("type", "release");

        Map<String, Object> arguments = new LinkedHashMap<>();
        List<Object> gameArgs = new ArrayList<>();
        gameArgs.add("--trinity.version");
        gameArgs.add(trinityVersion);
        arguments.put("game", gameArgs);
        root.put("arguments", arguments);

        List<Map<String, Object>> libraries = new ArrayList<>();
        libraries.add(Map.of("name", "org.trinityloader:trinity-loader:" + trinityVersion));
        // Trinity runtime dependencies the game does not provide: the TOML
        // scanner (NeoForge mods.toml) and its ANTLR runtime. Deployed by the
        // installer next to trinity-loader and resolved from the version
        // classpath by the launcher.
        libraries.add(Map.of("name", "org.tomlj:tomlj:1.1.1"));
        libraries.add(Map.of("name", "org.antlr:antlr4-runtime:4.13.1"));
        root.put("libraries", libraries);

        // In production, FML owns the main class through the inherited
        // NeoForge profile; Trinity participates as a mod on the classpath.
        if (!production) {
            root.put("mainClass", "org.trinityloader.core.TrinityLauncher");
        }

        Path jsonPath = versionDir.resolve(profileName + ".json");
        Files.writeString(jsonPath, gson.toJson(root));
        return new DeployedArtifacts(null, runtimeModJar, jsonPath);
    }

    /** Default vanilla base profile id (standalone/dry-run mode). */
    public static String defaultBaseProfile(String mcVersion) {
        return mcVersion;
    }
}
