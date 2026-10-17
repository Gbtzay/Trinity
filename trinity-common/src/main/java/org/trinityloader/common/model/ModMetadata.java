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
    Map<String, String> dependencies
) {}
