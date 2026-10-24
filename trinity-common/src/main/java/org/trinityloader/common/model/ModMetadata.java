package org.trinityloader.common.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record ModMetadata(
    String id,
    String name,
    String version,
    ModType type,
    Path sourceFile,
    List<String> entrypoints,
    List<String> mixinConfigs,
    Map<String, String> dependencies,
    String accessWidener,
    Map<String, List<String>> entrypointsByKey
) {
    /** Fabric's standard lifecycle entrypoint keys; third-party keys are skipped. */
    public static final String KEY_MAIN = "main";
    public static final String KEY_CLIENT = "client";
    public static final String KEY_SERVER = "server";

    public ModMetadata(
        String id,
        String name,
        String version,
        ModType type,
        Path sourceFile,
        List<String> entrypoints,
        List<String> mixinConfigs,
        Map<String, String> dependencies
    ) {
        this(id, name, version, type, sourceFile, entrypoints, mixinConfigs, dependencies, null);
    }

    public ModMetadata(
        String id,
        String name,
        String version,
        ModType type,
        Path sourceFile,
        List<String> entrypoints,
        List<String> mixinConfigs,
        Map<String, String> dependencies,
        String accessWidener
    ) {
        this(id, name, version, type, sourceFile, entrypoints, mixinConfigs, dependencies,
            accessWidener, entrypoints == null ? Map.of() : Map.of(KEY_MAIN, entrypoints));
    }

    public ModMetadata {
        entrypoints = entrypoints == null ? List.of() : List.copyOf(entrypoints);
        mixinConfigs = mixinConfigs == null ? List.of() : List.copyOf(mixinConfigs);
        dependencies = dependencies == null ? Map.of() : Map.copyOf(dependencies);
        entrypointsByKey = entrypointsByKey == null
            ? Map.of(KEY_MAIN, entrypoints)
            : normalizeKeys(entrypointsByKey);
        if (accessWidener != null && accessWidener.isBlank()) {
            accessWidener = null;
        }
    }

    private static Map<String, List<String>> normalizeKeys(Map<String, List<String>> byKey) {
        var builder = new java.util.LinkedHashMap<String, List<String>>();
        byKey.forEach((key, classes) -> {
            if (key != null && classes != null && !classes.isEmpty()) {
                builder.put(key, List.copyOf(classes));
            }
        });
        return Map.copyOf(builder);
    }

    /**
     * Lifecycle entrypoints grouped by key, as dispatched by
     * {@code FabricLifecycleManager}. Mods without explicit keys dispatch all
     * entrypoints as {@code main}.
     */
    public Map<String, List<String>> lifecycleEntrypoints() {
        return entrypointsByKey;
    }

    public boolean hasAccessWidener() {
        return accessWidener != null;
    }
}
