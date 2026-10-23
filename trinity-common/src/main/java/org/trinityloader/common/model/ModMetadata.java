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
    String accessWidener
) {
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

    public ModMetadata {
        entrypoints = entrypoints == null ? List.of() : List.copyOf(entrypoints);
        mixinConfigs = mixinConfigs == null ? List.of() : List.copyOf(mixinConfigs);
        dependencies = dependencies == null ? Map.of() : Map.copyOf(dependencies);
        if (accessWidener != null && accessWidener.isBlank()) {
            accessWidener = null;
        }
    }

    public boolean hasAccessWidener() {
        return accessWidener != null;
    }
}
