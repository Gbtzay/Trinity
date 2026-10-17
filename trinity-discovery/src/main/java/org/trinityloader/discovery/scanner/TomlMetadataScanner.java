package org.trinityloader.discovery.scanner;

import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

public class TomlMetadataScanner {

    public List<ModMetadata> scan(Path path) {
        if (path == null || !Files.exists(path)) {
            return Collections.emptyList();
        }

        try {
            if (Files.isDirectory(path)) {
                Path neoPath = path.resolve("META-INF/neoforge.mods.toml");
                if (Files.exists(neoPath)) {
                    try (InputStream is = Files.newInputStream(neoPath)) {
                        return parse(is, ModType.NEOFORGE, path);
                    }
                }
                Path forgePath = path.resolve("META-INF/mods.toml");
                if (Files.exists(forgePath)) {
                    try (InputStream is = Files.newInputStream(forgePath)) {
                        return parse(is, ModType.FORGE, path);
                    }
                }
                return Collections.emptyList();
            }

            String filename = path.getFileName().toString().toLowerCase(Locale.ROOT);
            if (filename.endsWith(".toml")) {
                ModType type = filename.contains("neoforge") ? ModType.NEOFORGE : ModType.FORGE;
                try (InputStream is = Files.newInputStream(path)) {
                    return parse(is, type, path);
                }
            }

            if (filename.endsWith(".jar") || filename.endsWith(".zip")) {
                try (ZipFile zipFile = new ZipFile(path.toFile())) {
                    ZipEntry neoEntry = zipFile.getEntry("META-INF/neoforge.mods.toml");
                    if (neoEntry != null) {
                        try (InputStream is = zipFile.getInputStream(neoEntry)) {
                            return parse(is, ModType.NEOFORGE, path);
                        }
                    }

                    ZipEntry forgeEntry = zipFile.getEntry("META-INF/mods.toml");
                    if (forgeEntry != null) {
                        try (InputStream is = zipFile.getInputStream(forgeEntry)) {
                            return parse(is, ModType.FORGE, path);
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Malformed archive or unreadable file
        }

        return Collections.emptyList();
    }

    public Optional<ModMetadata> scanFirst(Path path) {
        List<ModMetadata> list = scan(path);
        return list.isEmpty() ? Optional.empty() : Optional.of(list.get(0));
    }

    public List<ModMetadata> parse(String tomlString, ModType type, Path sourceFile) {
        TomlParseResult result = Toml.parse(tomlString);
        return extractMods(result, type, sourceFile);
    }

    public List<ModMetadata> parse(InputStream inputStream, ModType type, Path sourceFile) {
        try {
            TomlParseResult result = Toml.parse(inputStream);
            return extractMods(result, type, sourceFile);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    private List<ModMetadata> extractMods(TomlParseResult toml, ModType type, Path sourceFile) {
        if (toml.hasErrors()) {
            // If completely unparseable, return empty
            if (toml.getArray("mods") == null) {
                return Collections.emptyList();
            }
        }

        List<String> mixinConfigs = new ArrayList<>();
        TomlArray mixinsArray = toml.getArray("mixins");
        if (mixinsArray != null) {
            for (int i = 0; i < mixinsArray.size(); i++) {
                TomlTable mixinTable = mixinsArray.getTable(i);
                if (mixinTable != null && mixinTable.isString("config")) {
                    mixinConfigs.add(mixinTable.getString("config"));
                }
            }
        }

        TomlArray modsArray = toml.getArray("mods");
        if (modsArray == null || modsArray.isEmpty()) {
            return Collections.emptyList();
        }

        List<ModMetadata> mods = new ArrayList<>();
        for (int i = 0; i < modsArray.size(); i++) {
            TomlTable modTable = modsArray.getTable(i);
            if (modTable == null) continue;

            String id = modTable.getString("modId");
            if (id == null || id.isBlank()) continue;

            String displayName = modTable.getString("displayName");
            if (displayName == null || displayName.isBlank()) {
                displayName = id;
            }

            String version = modTable.getString("version");
            if (version == null || version.isBlank() || version.contains("${")) {
                version = "1.0.0";
            }

            List<String> entrypoints = new ArrayList<>();
            if (modTable.isString("entrypoint")) {
                entrypoints.add(modTable.getString("entrypoint"));
            } else if (modTable.isArray("entrypoints")) {
                TomlArray epArray = modTable.getArray("entrypoints");
                if (epArray != null) {
                    for (int j = 0; j < epArray.size(); j++) {
                        entrypoints.add(epArray.getString(j));
                    }
                }
            }

            Map<String, String> dependencies = new LinkedHashMap<>();
            TomlArray depArray = toml.getArray("dependencies." + id);
            if (depArray == null && toml.isTable("dependencies")) {
                TomlTable depTable = toml.getTable("dependencies");
                if (depTable != null) {
                    depArray = depTable.getArray(id);
                }
            }
            if (depArray == null) {
                depArray = toml.getArray("dependencies");
            }

            if (depArray != null) {
                for (int j = 0; j < depArray.size(); j++) {
                    TomlTable depEntry = depArray.getTable(j);
                    if (depEntry != null) {
                        String depModId = depEntry.getString("modId");
                        if (depModId != null && !depModId.isBlank()) {
                            // 检查 mandatory 与 type 属性，排除可选依赖
                            Boolean mandatory = depEntry.isBoolean("mandatory") ? depEntry.getBoolean("mandatory") : null;
                            String depType = depEntry.getString("type");

                            boolean isOptional = Boolean.FALSE.equals(mandatory)
                                || "optional".equalsIgnoreCase(depType);

                            if (!isOptional) {
                                String rawRange = depEntry.getString("versionRange");
                                dependencies.put(depModId, normalizeVersionRange(rawRange));
                            }
                        }
                    }
                }
            }

            mods.add(new ModMetadata(
                id,
                displayName,
                version,
                type,
                sourceFile,
                Collections.unmodifiableList(entrypoints),
                Collections.unmodifiableList(mixinConfigs),
                Collections.unmodifiableMap(dependencies)
            ));
        }

        return Collections.unmodifiableList(mods);
    }

    private String normalizeVersionRange(String rawRange) {
        if (rawRange == null || rawRange.isBlank()) {
            return "*";
        }
        String trimmed = rawRange.trim();
        // Normalize maven ranges like [21.1.0,) to >=21.1.0
        if (trimmed.startsWith("[") && trimmed.endsWith(",)")) {
            return ">=" + trimmed.substring(1, trimmed.length() - 2).trim();
        }
        // Normalize exact ranges like [1.21.1] to 1.21.1
        if (trimmed.startsWith("[") && trimmed.endsWith("]") && !trimmed.contains(",")) {
            return trimmed.substring(1, trimmed.length() - 1).trim();
        }
        if (trimmed.startsWith("(") && trimmed.endsWith(",)")) {
            return ">=" + trimmed.substring(1, trimmed.length() - 2).trim();
        }
        return trimmed;
    }
}
