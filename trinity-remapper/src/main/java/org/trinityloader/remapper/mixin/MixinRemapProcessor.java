package org.trinityloader.remapper.mixin;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Objects;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

/**
 * Jar-level mixin remap stage. Scans {@code *.mixins.json} descriptors to find
 * the mod's mixin classes, then:
 *
 * <ul>
 *   <li>rewrites Intermediary identifiers inside mixin classes (via {@link MixinClassRemapper});</li>
 *   <li>textually remaps refmap JSON files and the descriptors themselves;</li>
 *   <li>copies every other entry verbatim.</li>
 * </ul>
 */
public final class MixinRemapProcessor {

    public Path apply(Path inputJar, Path outputJar, TinyMappingIndex index) throws IOException {
        Objects.requireNonNull(inputJar, "inputJar must not be null");
        Objects.requireNonNull(outputJar, "outputJar must not be null");
        Objects.requireNonNull(index, "index must not be null");
        if (!Files.isRegularFile(inputJar)) {
            throw new IllegalArgumentException("Input jar does not exist: " + inputJar);
        }

        Set<String> mixinClassNames = collectMixinClasses(inputJar);
        MixinClassRemapper classRemapper = new MixinClassRemapper(index);
        // Refmaps carry the yarn->intermediary target mappings for string-form
        // @Mixin values (synthetic yarn classes have no class_NNNN token, so
        // the pattern-based remapper cannot see them). Extract per-class
        // target remaps here and let the class remapper consult them.
        Map<String, Map<String, String>> refmapTargets = collectRefmapTargets(inputJar);
        classRemapper.setTargetRemaps(refmapTargets);

        Path parent = outputJar.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }

        try (ZipFile zip = new ZipFile(inputJar.toFile());
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(outputJar))) {
            Set<String> written = new HashSet<>();
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                String name = entry.getName();
                if (!written.add(name)) {
                    continue;
                }

                byte[] data;
                try (InputStream in = zip.getInputStream(entry)) {
                    data = in.readAllBytes();
                }

                if (name.endsWith(".class") && mixinClassNames.contains(name.substring(0, name.length() - 6))) {
                    data = classRemapper.remap(data);
                } else if (isRemappableTextResource(name)) {
                    data = index.remapString(new String(data, StandardCharsets.UTF_8))
                        .getBytes(StandardCharsets.UTF_8);
                }

                ZipEntry outputEntry = new ZipEntry(name);
                long time = entry.getTime();
                if (time != -1) {
                    outputEntry.setTime(time);
                }
                out.putNextEntry(outputEntry);
                out.write(data);
                out.closeEntry();
            }
        }
        return outputJar;
    }


    /**
     * Collects per-mixin-class string-target remaps from every {@code *-refmap.json}
     * in the jar: outer key = mixin class internal name, inner map = original
     * (yarn) target string -> intermediary target string.
     */
    static Map<String, Map<String, String>> collectRefmapTargets(Path jar) throws IOException {
        Map<String, Map<String, String>> out = new java.util.LinkedHashMap<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith("-refmap.json")) {
                    continue;
                }
                JsonObject refmap;
                try (InputStream in = zip.getInputStream(entry)) {
                    refmap = JsonParser.parseString(new String(in.readAllBytes(), StandardCharsets.UTF_8))
                        .getAsJsonObject();
                } catch (RuntimeException e) {
                    continue;
                }
                if (!refmap.has("mappings") || !refmap.get("mappings").isJsonObject()) {
                    continue;
                }
                for (var classEntry : refmap.getAsJsonObject("mappings").entrySet()) {
                    String mixinClass = classEntry.getKey().replace('.', '/');
                    if (!classEntry.getValue().isJsonObject()) {
                        continue;
                    }
                    for (var e2 : classEntry.getValue().getAsJsonObject().entrySet()) {
                        String from = e2.getKey();
                        if (!e2.getValue().isJsonPrimitive()) {
                            continue;
                        }
                        String to = e2.getValue().getAsString();
                        // Only whole-class target entries (dot or slash form, no
                        // parentheses/descriptors).
                        if ((from.contains("/") || from.contains(".")) && !from.contains("(")
                            && (to.contains("/") || to.contains(".")) && !to.contains("(")) {
                            String fromNorm = from.replace('.', '/');
                            String toNorm = to.replace('.', '/');
                            out.computeIfAbsent(mixinClass, k -> new java.util.LinkedHashMap<>())
                                .put(fromNorm, toNorm);
                            // Also map the dotted-source form as written in source.
                            out.computeIfAbsent(mixinClass, k -> new java.util.LinkedHashMap<>())
                                .put(from, to);
                        }
                    }
                }
            }
        }
        return out;
    }

    static boolean isRemappableTextResource(String entryName) {
        if (!entryName.endsWith(".json")) {
            return false;
        }
        return entryName.endsWith(".mixins.json") || entryName.endsWith("-refmap.json")
            || entryName.endsWith("mixins.json");
    }

    // NOTE: do NOT strip `compatibilityLevel` from mixin configs. The level
    // declaration is load-bearing: without it the Mixin environment falls back
    // to JAVA_16 and frame recomputation of modern (V21+) target classes
    // crashes inside ASM's Frame.merge.

    private Set<String> collectMixinClasses(Path jar) throws IOException {
        Set<String> mixinClasses = new HashSet<>();
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".mixins.json")) {
                    continue;
                }
                String content;
                try (InputStream in = zip.getInputStream(entry)) {
                    content = new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
                collectFromConfig(content, mixinClasses);
            }
        }
        return mixinClasses;
    }

    private static void collectFromConfig(String configJson, Set<String> mixinClasses) {
        JsonObject config;
        try {
            config = JsonParser.parseString(configJson).getAsJsonObject();
        } catch (RuntimeException e) {
            return;
        }
        String pkg = config.has("package") && config.get("package").isJsonPrimitive()
            ? config.get("package").getAsString().replace('.', '/')
            : "";

        for (String key : java.util.List.of("mixins", "client", "server")) {
            JsonArray list = config.has(key) && config.get(key).isJsonArray()
                ? config.getAsJsonArray(key)
                : new JsonArray();
            for (JsonElement element : list) {
                if (element.isJsonPrimitive()) {
                    String entry = element.getAsString();
                    int generic = entry.indexOf('<');
                    if (generic >= 0) {
                        entry = entry.substring(0, generic);
                    }
                    mixinClasses.add(pkg.isEmpty() ? entry : pkg + "/" + entry);
                }
            }
        }
    }
}
