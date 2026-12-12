package org.trinityloader.remapper.accesswidener;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * Parsed {@code .accesswidener} descriptor. Supports the v1 and v2 formats:
 *
 * <pre>
 * accessWidener v2 named
 * accessible class net/minecraft/SomeClass
 * extendable method net/minecraft/SomeClass someMethod ()V
 * mutable field net/minecraft/SomeClass someField I
 * </pre>
 */
public final class AccessWidener {
    public static final String HEADER_KEYWORD = "accessWidener";

    private final int version;
    private final String namespace;
    private final List<AccessWidenerEntry> entries;
    private final Map<String, List<AccessWidenerEntry>> entriesByOwner;

    private AccessWidener(int version, String namespace, List<AccessWidenerEntry> entries) {
        this.version = version;
        this.namespace = namespace;
        this.entries = List.copyOf(entries);
        Map<String, List<AccessWidenerEntry>> byOwner = new LinkedHashMap<>();
        for (AccessWidenerEntry entry : this.entries) {
            byOwner.computeIfAbsent(entry.owner(), key -> new ArrayList<>()).add(entry);
        }
        byOwner.replaceAll((key, value) -> List.copyOf(value));
        this.entriesByOwner = Collections.unmodifiableMap(byOwner);
    }

    public static AccessWidener parse(Path file) throws IOException {
        Objects.requireNonNull(file, "file must not be null");
        return parse(Files.readString(file, StandardCharsets.UTF_8));
    }

    public static AccessWidener parse(String content) {
        Objects.requireNonNull(content, "content must not be null");

        String[] lines = content.split("\\R", -1);
        int version = 0;
        String namespace = null;
        List<AccessWidenerEntry> entries = new ArrayList<>();
        int lineNumber = 0;

        for (String rawLine : lines) {
            lineNumber++;
            String line = rawLine;
            int commentStart = line.indexOf('#');
            if (commentStart >= 0) {
                line = line.substring(0, commentStart);
            }
            line = line.trim();
            if (line.isEmpty()) {
                continue;
            }

            String[] tokens = line.split("\\s+");
            if (namespace == null) {
                version = parseHeader(tokens, lineNumber, rawLine);
                namespace = tokens[2];
                continue;
            }

            entries.add(parseEntry(tokens, version, lineNumber, rawLine));
        }

        if (namespace == null) {
            throw new IllegalArgumentException("Missing accessWidener header");
        }
        return new AccessWidener(version, namespace, entries);
    }

    public static AccessWidener merge(Collection<AccessWidener> wideners) {
        Objects.requireNonNull(wideners, "wideners must not be null");
        int version = 0;
        String namespace = null;
        Set<AccessWidenerEntry> merged = new LinkedHashSet<>();
        for (AccessWidener widener : wideners) {
            if (widener == null) {
                continue;
            }
            if (namespace == null) {
                namespace = widener.namespace;
                version = widener.version;
            } else if (!namespace.equals(widener.namespace)) {
                throw new IllegalArgumentException(
                    "Cannot merge access wideners with different namespaces: " + namespace + " vs " + widener.namespace);
            }
            version = Math.max(version, widener.version);
            merged.addAll(widener.entries);
        }
        if (namespace == null) {
            throw new IllegalArgumentException("No access wideners supplied");
        }
        return new AccessWidener(version, namespace, List.copyOf(merged));
    }

    private static int parseHeader(String[] tokens, int lineNumber, String rawLine) {
        if (tokens.length != 3 || !HEADER_KEYWORD.equals(tokens[0])) {
            throw new IllegalArgumentException(
                "Invalid accessWidener header at line " + lineNumber + ": " + rawLine);
        }
        int version = switch (tokens[1]) {
            case "v1" -> 1;
            case "v2" -> 2;
            default -> throw new IllegalArgumentException(
                "Unsupported accessWidener version at line " + lineNumber + ": " + tokens[1]);
        };
        return version;
    }

    private static AccessWidenerEntry parseEntry(String[] tokens, int version, int lineNumber, String rawLine) {
        if (tokens.length < 3) {
            throw new IllegalArgumentException("Malformed accessWidener entry at line " + lineNumber + ": " + rawLine);
        }

        AccessWidenerEntry.Operation operation = switch (tokens[0]) {
            case "accessible" -> AccessWidenerEntry.Operation.ACCESSIBLE;
            case "extendable" -> AccessWidenerEntry.Operation.EXTENDABLE;
            case "mutable" -> AccessWidenerEntry.Operation.MUTABLE;
            case "transitive-accessible" -> AccessWidenerEntry.Operation.TRANSITIVE_ACCESSIBLE;
            case "transitive-extendable" -> AccessWidenerEntry.Operation.TRANSITIVE_EXTENDABLE;
            case "transitive-mutable" -> AccessWidenerEntry.Operation.TRANSITIVE_MUTABLE;
            default -> throw new IllegalArgumentException(
                "Unknown access operation at line " + lineNumber + ": " + tokens[0]);
        };

        if (version < 2 && operation.isTransitive()) {
            throw new IllegalArgumentException(
                "Transitive operations require accessWidener v2 (line " + lineNumber + ")");
        }

        AccessWidenerEntry.TargetType targetType = switch (tokens[1]) {
            case "class" -> AccessWidenerEntry.TargetType.CLASS;
            case "method" -> AccessWidenerEntry.TargetType.METHOD;
            case "field" -> AccessWidenerEntry.TargetType.FIELD;
            default -> throw new IllegalArgumentException(
                "Unknown access target at line " + lineNumber + ": " + tokens[1]);
        };

        if (targetType == AccessWidenerEntry.TargetType.CLASS) {
            if (tokens.length != 3) {
                throw new IllegalArgumentException(
                    "Class entries take exactly one target (line " + lineNumber + "): " + rawLine);
            }
            return new AccessWidenerEntry(operation, targetType, tokens[2], null, null);
        }

        if (tokens.length != 5) {
            throw new IllegalArgumentException(
                targetType + " entries require owner, name and descriptor (line " + lineNumber + "): " + rawLine);
        }
        return new AccessWidenerEntry(operation, targetType, tokens[2], tokens[3], tokens[4]);
    }

    public List<AccessWidenerEntry> entriesFor(String internalClassName) {
        if (internalClassName == null) {
            return List.of();
        }
        String normalized = AccessWidenerEntry.normalizeInternalName(internalClassName);
        return entriesByOwner.getOrDefault(normalized, List.of());
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public int version() {
        return version;
    }

    public String namespace() {
        return namespace;
    }

    public List<AccessWidenerEntry> entries() {
        return entries;
    }
}
