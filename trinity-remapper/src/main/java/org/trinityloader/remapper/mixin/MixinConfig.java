package org.trinityloader.remapper.mixin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/** A config resource, the mixin classes it declares on either side, and its refmap resource. */
record MixinConfig(String name, Set<String> classes, String refmap) {
    static List<MixinConfig> read(ZipFile zip) throws IOException {
        Set<String> names = new LinkedHashSet<>();
        if (zip.getEntry("fabric.mod.json") != null) {
            JsonElement declarations = readObject(zip, "fabric.mod.json").get("mixins");
            if (declarations != null && declarations.isJsonArray()) {
                declarations.getAsJsonArray().forEach(entry -> addDeclaration(names, entry));
            } else {
                addDeclaration(names, declarations);
            }
        } else {
            // Standalone mixin jars do not have Fabric metadata.
            zip.stream().map(ZipEntry::getName)
                .filter(name -> name.endsWith(".mixins.json") || name.endsWith(".mixin.json"))
                .forEach(names::add);
        }

        List<MixinConfig> configs = new ArrayList<>();
        for (String name : names) {
            JsonObject config = readObject(zip, name);
            String pkg = string(config.get("package"));
            Set<String> classes = new LinkedHashSet<>();
            for (String key : List.of("mixins", "client", "server")) {
                JsonElement list = config.get(key);
                if (list == null || !list.isJsonArray()) {
                    continue;
                }
                for (JsonElement element : list.getAsJsonArray()) {
                    String entry = string(element);
                    if (entry != null) {
                        int generic = entry.indexOf('<');
                        String relative = generic >= 0 ? entry.substring(0, generic) : entry;
                        classes.add((pkg == null || pkg.isEmpty() ? relative : pkg + "." + relative).replace('.', '/'));
                    }
                }
            }
            configs.add(new MixinConfig(name, classes, string(config.get("refmap"))));
        }
        return configs;
    }

    private static void addDeclaration(Set<String> names, JsonElement entry) {
        String name = string(entry instanceof JsonObject object ? object.get("config") : entry);
        if (name != null) {
            names.add(name);
        }
    }

    static String string(JsonElement element) {
        return element != null && element.isJsonPrimitive() && element.getAsJsonPrimitive().isString()
            ? element.getAsString() : null;
    }

    static JsonObject readObject(ZipFile zip, String name) throws IOException {
        ZipEntry entry = zip.getEntry(name);
        if (entry != null) {
            try (var reader = new InputStreamReader(zip.getInputStream(entry), StandardCharsets.UTF_8)) {
                if (JsonParser.parseReader(reader) instanceof JsonObject object) {
                    return object;
                }
            } catch (JsonParseException ignored) {
                // Leave malformed resources in the jar for the runtime to diagnose.
            }
        }
        return new JsonObject();
    }
}
