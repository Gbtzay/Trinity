package org.trinityloader.discovery.scanner;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.io.StringReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class FabricMetadataScanner {

    public Optional<ModMetadata> scan(Path path) {
        if (path == null || !Files.exists(path)) {
            return Optional.empty();
        }

        try {
            if (Files.isDirectory(path)) {
                Path jsonPath = path.resolve("fabric.mod.json");
                if (Files.exists(jsonPath)) {
                    try (InputStream is = Files.newInputStream(jsonPath)) {
                        return Optional.of(parse(is, path));
                    }
                }
                return Optional.empty();
            }

            String filename = path.getFileName().toString().toLowerCase(Locale.ROOT);
            if (filename.equals("fabric.mod.json") || filename.endsWith(".json")) {
                try (InputStream is = Files.newInputStream(path)) {
                    return Optional.of(parse(is, path));
                }
            }

            if (filename.endsWith(".jar") || filename.endsWith(".zip")) {
                try (ZipFile zipFile = new ZipFile(path.toFile())) {
                    ZipEntry entry = zipFile.getEntry("fabric.mod.json");
                    if (entry != null) {
                        try (InputStream is = zipFile.getInputStream(entry)) {
                            return Optional.of(parse(is, path));
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Malformed archive or unreadable file
        }

        return Optional.empty();
    }

    public ModMetadata parse(String jsonString, Path sourceFile) {
        return parse(new StringReader(jsonString), sourceFile);
    }

    public ModMetadata parse(InputStream inputStream, Path sourceFile) {
        return parse(new InputStreamReader(inputStream, StandardCharsets.UTF_8), sourceFile);
    }

    public ModMetadata parse(Reader reader, Path sourceFile) {
        JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();

        String id = json.get("id").getAsString();
        String name = json.has("name") ? json.get("name").getAsString() : id;
        String version = json.has("version") ? json.get("version").getAsString() : "1.0.0";

        List<String> entrypoints = new ArrayList<>();
        Map<String, List<String>> entrypointsByKey = new LinkedHashMap<>();
        if (json.has("entrypoints")) {
            JsonElement epElement = json.get("entrypoints");
            if (epElement.isJsonObject()) {
                // All keys are collected keyed: lifecycle dispatch consumes
                // only main/client/server, while third-party keys (e.g.
                // "jade", "modmenu") serve FabricLoader.getEntrypoints lookups
                // performed by the owning mod's plugin system.
                for (Map.Entry<String, JsonElement> epEntry : epElement.getAsJsonObject().entrySet()) {
                    String key = epEntry.getKey();
                    List<String> classes = new ArrayList<>();
                    collectEntrypoints(epEntry.getValue(), classes);
                    if (!classes.isEmpty()) {
                        entrypointsByKey.put(key, classes);
                        if (key.equals(ModMetadata.KEY_MAIN) || key.equals(ModMetadata.KEY_CLIENT)
                            || key.equals(ModMetadata.KEY_SERVER)) {
                            entrypoints.addAll(classes);
                        }
                    }
                }
            } else if (epElement.isJsonArray()) {
                collectEntrypoints(epElement, entrypoints);
            }
        }

        List<String> mixinConfigs = new ArrayList<>();
        if (json.has("mixins")) {
            JsonElement mixinsElement = json.get("mixins");
            if (mixinsElement.isJsonArray()) {
                for (JsonElement item : mixinsElement.getAsJsonArray()) {
                    if (item.isJsonPrimitive()) {
                        mixinConfigs.add(item.getAsString());
                    } else if (item.isJsonObject() && item.getAsJsonObject().has("config")) {
                        mixinConfigs.add(item.getAsJsonObject().get("config").getAsString());
                    }
                }
            } else if (mixinsElement.isJsonPrimitive()) {
                mixinConfigs.add(mixinsElement.getAsString());
            }
        }

        Map<String, String> dependencies = new LinkedHashMap<>();
        if (json.has("depends") && json.get("depends").isJsonObject()) {
            JsonObject dependsObj = json.getAsJsonObject("depends");
            for (Map.Entry<String, JsonElement> depEntry : dependsObj.entrySet()) {
                JsonElement val = depEntry.getValue();
                if (val.isJsonPrimitive()) {
                    dependencies.put(depEntry.getKey(), val.getAsString());
                } else if (val.isJsonArray() && !val.getAsJsonArray().isEmpty()) {
                    dependencies.put(depEntry.getKey(), val.getAsJsonArray().get(0).getAsString());
                } else {
                    dependencies.put(depEntry.getKey(), "*");
                }
            }
        }

        String accessWidener = json.has("accessWidener") && json.get("accessWidener").isJsonPrimitive()
            ? json.get("accessWidener").getAsString()
            : null;

        return new ModMetadata(
            id,
            name,
            version,
            ModType.FABRIC,
            sourceFile,
            Collections.unmodifiableList(entrypoints),
            Collections.unmodifiableList(mixinConfigs),
            Collections.unmodifiableMap(dependencies),
            accessWidener,
            Collections.unmodifiableMap(entrypointsByKey)
        );
    }

    private void collectEntrypoints(JsonElement element, List<String> entrypoints) {
        if (element.isJsonArray()) {
            for (JsonElement sub : element.getAsJsonArray()) {
                collectEntrypoints(sub, entrypoints);
            }
        } else if (element.isJsonPrimitive()) {
            entrypoints.add(element.getAsString());
        } else if (element.isJsonObject()) {
            JsonObject obj = element.getAsJsonObject();
            if (obj.has("value")) {
                entrypoints.add(obj.get("value").getAsString());
            }
        }
    }
}
