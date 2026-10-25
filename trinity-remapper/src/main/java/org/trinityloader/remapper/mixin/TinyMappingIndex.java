package org.trinityloader.remapper.mixin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lookup index over a tiny v2 mapping file, keyed by Intermediary identifiers.
 * Intermediary names ({@code class_2248}, {@code method_7947}, {@code field_1724})
 * are globally unique, so bare-name lookups are unambiguous.
 */
public final class TinyMappingIndex {
    private static final Pattern CLASS_ID = Pattern.compile(
        "(?<![A-Za-z0-9_$.])(L?)((?:[a-z][a-z0-9_]*[/.])*class_\\d+)");
    private static final Pattern METHOD_ID = Pattern.compile("method_\\d+");
    private static final Pattern FIELD_ID = Pattern.compile("field_\\d+");

    private final Map<String, String> classesByIntermediary = new HashMap<>();
    private final Map<String, String> classesBareById = new HashMap<>();
    private final Map<String, String> methodsByIntermediary = new HashMap<>();
    private final Map<String, String> fieldsByIntermediary = new HashMap<>();

    private TinyMappingIndex() {}

    /** An index with no entries; lookups pass their input through. */
    public static TinyMappingIndex empty() {
        return new TinyMappingIndex();
    }

    public static TinyMappingIndex load(Path tinyFile) throws IOException {
        Objects.requireNonNull(tinyFile, "tinyFile must not be null");
        return parse(Files.readString(tinyFile, StandardCharsets.UTF_8));
    }

    public static TinyMappingIndex parse(String content) {
        Objects.requireNonNull(content, "content must not be null");
        TinyMappingIndex index = new TinyMappingIndex();

        String currentClassIntermediary = null;
        for (String rawLine : content.split("\\R", -1)) {
            if (rawLine.isEmpty() || rawLine.charAt(0) == '#') {
                continue;
            }
            boolean member = rawLine.charAt(0) == '\t';
            String line = member ? rawLine.substring(1) : rawLine;
            String[] tokens = line.split("\t", -1);
            if (tokens.length == 0 || tokens[0].isEmpty()) {
                continue;
            }

            switch (tokens[0]) {
                case "c" -> {
                    if (tokens.length >= 3) {
                        currentClassIntermediary = tokens[1];
                        String mapped = unescape(tokens[2]);
                        index.classesByIntermediary.put(tokens[1], mapped);
                        int lastSlash = tokens[1].lastIndexOf('/');
                        if (lastSlash >= 0) {
                            index.classesBareById.put(tokens[1].substring(lastSlash + 1), mapped);
                        }
                    }
                }
                case "m" -> {
                    // Spec row: m <intermediaryDesc> <intermediaryName> <namedName>
                    if (tokens.length >= 4) {
                        index.methodsByIntermediary.putIfAbsent(tokens[2], unescape(tokens[3]));
                    }
                }
                case "f" -> {
                    if (tokens.length >= 4) {
                        index.fieldsByIntermediary.putIfAbsent(tokens[2], unescape(tokens[3]));
                    }
                }
                default -> {
                    // Parameter (p) and comment lines are irrelevant here.
                }
            }
        }
        return index;
    }

    private static String unescape(String value) {
        if (value.indexOf('\\') < 0) {
            return value;
        }
        return value.replace("\\r", "\r")
            .replace("\\n", "\n")
            .replace("\\0", "\0")
            .replace("\\\\", "\\");
    }

    /** @return the Mojang-mapped internal name, or {@code null} when unknown. */
    public String remapClass(String intermediaryInternalName) {
        return classesByIntermediary.get(intermediaryInternalName);
    }

    public String remapMethodName(String intermediaryName) {
        return methodsByIntermediary.get(intermediaryName);
    }

    public String remapFieldName(String intermediaryName) {
        return fieldsByIntermediary.get(intermediaryName);
    }

    /**
     * Replaces every Intermediary class, method and field identifier found in
     * the given string (annotation values, refmap JSON, descriptors embedded in
     * strings). Identifiers not present in the index are left untouched.
     */
    public String remapString(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String result = replaceClassReferences(value);
        result = replaceAll(result, METHOD_ID, methodsByIntermediary);
        result = replaceAll(result, FIELD_ID, fieldsByIntermediary);
        return result;
    }

    /**
     * Replaces full intermediary class references ({@code net/minecraft/class_1799}
     * or dotted source form) with the mapped name in the same separator style,
     * leaving the surrounding text (e.g. the {@code L...;} descriptor frame) intact.
     */
    private String replaceClassReferences(String input) {
        if (classesByIntermediary.isEmpty()) {
            return input;
        }
        Matcher matcher = CLASS_ID.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        while (matcher.find()) {
            String descriptorPrefix = matcher.group(1);
            String matchedName = matcher.group(2);
            String replacement = matchedName;

            String normalized = matchedName.replace('.', '/');
            String mapped = classesByIntermediary.get(normalized);
            if (mapped == null) {
                mapped = classesBareById.get(bareId(normalized));
            }
            if (mapped != null) {
                String styleMapped = matchedName.indexOf('.') >= 0 ? mapped.replace('/', '.') : mapped;
                replacement = descriptorPrefix + styleMapped;
            }
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    private static String bareId(String internalName) {
        int lastSlash = internalName.lastIndexOf('/');
        return lastSlash >= 0 ? internalName.substring(lastSlash + 1) : internalName;
    }

    private static String replaceAll(String input, Pattern pattern, Map<String, String> mapping) {
        if (mapping.isEmpty()) {
            return input;
        }
        Matcher matcher = pattern.matcher(input);
        StringBuilder sb = new StringBuilder(input.length());
        while (matcher.find()) {
            String replacement = mapping.getOrDefault(matcher.group(), matcher.group());
            matcher.appendReplacement(sb, Matcher.quoteReplacement(replacement));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    public int classCount() {
        return classesByIntermediary.size();
    }

    public int methodCount() {
        return methodsByIntermediary.size();
    }

    public int fieldCount() {
        return fieldsByIntermediary.size();
    }
}
