package org.trinityloader.installer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ProfileGenerator {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public Path generateProfile(Path dotMinecraftDir, String trinityVersion, String mcVersion) throws IOException {
        Objects.requireNonNull(dotMinecraftDir, "dotMinecraftDir cannot be null");
        Objects.requireNonNull(trinityVersion, "trinityVersion cannot be null");
        Objects.requireNonNull(mcVersion, "mcVersion cannot be null");

        String profileName = "Trinity-" + mcVersion;
        Path versionDir = dotMinecraftDir.resolve("versions").resolve(profileName);
        Files.createDirectories(versionDir);

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", profileName);
        root.put("inheritsFrom", mcVersion);
        root.put("type", "release");
        root.put("mainClass", "org.trinityloader.core.TrinityLauncher");

        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("game", List.of("--trinity.version", trinityVersion));
        root.put("arguments", arguments);

        List<Map<String, Object>> libraries = List.of(
            Map.of("name", "org.trinityloader:trinity-loader:" + trinityVersion)
        );
        root.put("libraries", libraries);

        Path jsonPath = versionDir.resolve(profileName + ".json");
        Files.writeString(jsonPath, gson.toJson(root));
        return jsonPath;
    }
}
