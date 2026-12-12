package org.trinityloader.remapper.mixin;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.zip.ZipFile;

/** Translates reference-map values. Mixin looks up the original selector keys verbatim. */
record MixinRefmap(Map<String, Map<String, String>> selectors, byte[] replacement) {
    static MixinRefmap read(ZipFile zip, String resource, TinyMappingIndex index) throws IOException {
        JsonObject root = MixinConfig.readObject(zip, resource);
        Map<String, Map<String, String>> selectors = new HashMap<>();
        boolean changed = remapTable(root.get("mappings"), index, selectors);
        if (root.get("data") instanceof JsonObject data) {
            for (var context : data.entrySet()) {
                String namespace = context.getKey();
                if (namespace.equals("intermediary") || namespace.endsWith(":intermediary")) {
                    changed |= remapTable(context.getValue(), index, selectors);
                }
            }
        }
        return new MixinRefmap(selectors, changed ? root.toString().getBytes(StandardCharsets.UTF_8) : null);
    }

    private static boolean remapTable(JsonElement table, TinyMappingIndex index, Map<String, Map<String, String>> selectors) {
        boolean changed = false;
        if (table instanceof JsonObject classes) {
            for (var entry : classes.entrySet()) {
                if (!(entry.getValue() instanceof JsonObject mappings)) {
                    continue;
                }
                String mixin = entry.getKey().replace('.', '/');
                var references = selectors.computeIfAbsent(mixin, unused -> new HashMap<>());
                for (var mapping : mappings.entrySet()) {
                    String value = MixinConfig.string(mapping.getValue());
                    if (value == null) {
                        continue;
                    }
                    String key = mapping.getKey();
                    String mapped = index.remapString(value);
                    // If contexts disagree, keep the lookup key in bytecode so Mixin can select its context.
                    references.merge(key, mapped, (first, next) -> first.equals(next) ? first : key);
                    if (!mapped.equals(value)) {
                        mapping.setValue(new JsonPrimitive(mapped));
                        changed = true;
                    }
                }
            }
        }
        return changed;
    }
}
