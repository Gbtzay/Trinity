package org.trinityloader.discovery.scanner;

import org.tomlj.Toml;
import org.tomlj.TomlArray;
import org.tomlj.TomlParseResult;
import org.tomlj.TomlTable;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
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
        try {
            TomlParseResult result = Toml.parse(tomlString);
            return extractMods(result, type, sourceFile);
        } catch (LinkageError e) {
            return parseFallback(tomlString, type, sourceFile);
        }
    }

    public List<ModMetadata> parse(InputStream inputStream, ModType type, Path sourceFile) {
        try {
            String content = new String(inputStream.readAllBytes(), StandardCharsets.UTF_8);
            return parse(content, type, sourceFile);
        } catch (Exception e) {
            return Collections.emptyList();
        }
    }

    /**
     * Zero-dependency fallback parser for {@code META-INF/mods.toml} and
     * {@code META-INF/neoforge.mods.toml} when {@code org.tomlj} is absent
     * (e.g. packaged dedicated servers that do not ship tomlj on the module path).
     */
    List<ModMetadata> parseFallback(String tomlString, ModType type, Path sourceFile) {
        if (tomlString == null || tomlString.isBlank()) {
            return Collections.emptyList();
        }
        List<Map<String, String>> modTables = new ArrayList<>();
        List<String> mixinConfigs = new ArrayList<>();
        Map<String, List<Map<String, String>>> depsByMod = new LinkedHashMap<>();
        List<Map<String, String>> globalDeps = new ArrayList<>();

        String section = "";
        Map<String, String> currentTable = null;
        boolean inTripleQuote = false;
        String tripleDelimiter = null;

        for (String rawLine : tomlString.split("\\R")) {
            if (inTripleQuote) {
                if (rawLine.contains(tripleDelimiter)) {
                    inTripleQuote = false;
                    tripleDelimiter = null;
                }
                continue;
            }
            String line = stripTomlComment(rawLine).trim();
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("[[") && line.endsWith("]]")) {
                section = line.substring(2, line.length() - 2).trim();
                currentTable = new LinkedHashMap<>();
                if ("mods".equals(section)) {
                    modTables.add(currentTable);
                } else if (section.startsWith("dependencies.")) {
                    String depTarget = unquoteToml(section.substring("dependencies.".length()).trim());
                    depsByMod.computeIfAbsent(depTarget, k -> new ArrayList<>()).add(currentTable);
                } else if ("dependencies".equals(section)) {
                    globalDeps.add(currentTable);
                }
                continue;
            }
            if (line.startsWith("[") && line.endsWith("]")) {
                section = line.substring(1, line.length() - 1).trim();
                currentTable = null;
                continue;
            }
            int eq = line.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = line.substring(0, eq).trim();
            String val = line.substring(eq + 1).trim();
            if ((val.startsWith("\"\"\"") && !val.substring(3).contains("\"\"\""))
                || (val.startsWith("'''") && !val.substring(3).contains("'''"))) {
                inTripleQuote = true;
                tripleDelimiter = val.substring(0, 3);
                continue;
            }
            String unquoted = unquoteToml(val);
            if ("mixins".equals(section) && "config".equals(key) && !unquoted.isBlank()) {
                mixinConfigs.add(unquoted);
            } else if (currentTable != null) {
                currentTable.put(key, unquoted);
            }
        }

        if (modTables.isEmpty()) {
            return Collections.emptyList();
        }
        List<ModMetadata> mods = new ArrayList<>();
        for (Map<String, String> modTable : modTables) {
            String id = modTable.get("modId");
            if (id == null || id.isBlank()) {
                continue;
            }
            String displayName = modTable.get("displayName");
            if (displayName == null || displayName.isBlank()) {
                displayName = id;
            }
            String version = modTable.get("version");
            if (version == null || version.isBlank() || version.contains("${")) {
                version = "1.0.0";
            }
            Map<String, String> dependencies = new LinkedHashMap<>();
            List<Map<String, String>> depEntries = depsByMod.getOrDefault(id, globalDeps);
            for (Map<String, String> depEntry : depEntries) {
                String depModId = depEntry.get("modId");
                if (depModId == null || depModId.isBlank()) {
                    continue;
                }
                boolean isOptional = "false".equalsIgnoreCase(depEntry.get("mandatory"))
                    || "optional".equalsIgnoreCase(depEntry.get("type"));
                if (!isOptional) {
                    dependencies.put(depModId, normalizeVersionRange(depEntry.get("versionRange")));
                }
            }
            mods.add(new ModMetadata(
                id,
                displayName,
                version,
                type,
                sourceFile,
                Collections.emptyList(),
                Collections.unmodifiableList(mixinConfigs),
                Collections.unmodifiableMap(dependencies)
            ));
        }
        return Collections.unmodifiableList(mods);
    }

    private static String stripTomlComment(String line) {
        boolean inDouble = false;
        boolean inSingle = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (c == '"' && !inSingle && (i == 0 || line.charAt(i - 1) != '\\')) {
                inDouble = !inDouble;
            } else if (c == '\'' && !inDouble) {
                inSingle = !inSingle;
            } else if (c == '#' && !inDouble && !inSingle) {
                return line.substring(0, i);
            }
        }
        return line;
    }

    private static String unquoteToml(String value) {
        String trimmed = value.trim();
        if (trimmed.length() >= 6 && ((trimmed.startsWith("\"\"\"") && trimmed.endsWith("\"\"\""))
            || (trimmed.startsWith("'''") && trimmed.endsWith("'''")))) {
            return trimmed.substring(3, trimmed.length() - 3);
        }
        if (trimmed.length() >= 2 && ((trimmed.startsWith("\"") && trimmed.endsWith("\""))
            || (trimmed.startsWith("'") && trimmed.endsWith("'")))) {
            return trimmed.substring(1, trimmed.length() - 1);
        }
        return trimmed;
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
        boolean startsBracket = trimmed.startsWith("[") || trimmed.startsWith("(");
        boolean endsBracket = trimmed.endsWith("]") || trimmed.endsWith(")");
        if (startsBracket && endsBracket && trimmed.length() >= 2) {
            char open = trimmed.charAt(0);
            char close = trimmed.charAt(trimmed.length() - 1);
            String inner = trimmed.substring(1, trimmed.length() - 1).trim();
            int comma = inner.indexOf(',');
            if (comma < 0) {
                // Exact range like [1.21.1]
                return inner.isEmpty() ? "*" : inner;
            }
            String low = inner.substring(0, comma).trim();
            String high = inner.substring(comma + 1).trim();
            List<String> clauses = new ArrayList<>(2);
            if (!low.isEmpty()) {
                clauses.add((open == '[' ? ">=" : ">") + low);
            }
            if (!high.isEmpty()) {
                clauses.add((close == ']' ? "<=" : "<") + high);
            }
            return clauses.isEmpty() ? "*" : String.join(" ", clauses);
        }
        return trimmed;
    }
}
