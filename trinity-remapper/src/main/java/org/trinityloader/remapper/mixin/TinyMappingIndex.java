package org.trinityloader.remapper.mixin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Lookup index over the intermediary-to-Mojmap tiny v2 mapping file.
 */
public final class TinyMappingIndex {
    private static final Pattern OBJECT_TYPE = Pattern.compile("L([\\w$/.]+);");
    private static final String FIELD_TYPE = "\\[*(?:[BCDFIJSZ]|L[\\w$/.]+;)";
    private static final String METHOD_TYPE = "\\((?:" + FIELD_TYPE + ")*\\)(?:V|" + FIELD_TYPE + ")";
    private static final Pattern DESCRIPTOR = Pattern.compile(METHOD_TYPE + "|" + FIELD_TYPE);
    // Mixin MemberInfo accepts both Lowner;name and owner.name, optional
    // quantifiers, and either a method descriptor or a colon-prefixed field type.
    private static final Pattern MEMBER = Pattern.compile(
        "(?:L([\\w$/.]+);|([\\w$/.]+)\\.)?([\\w$<>]+)([+*]|\\{[\\d,]*\\})?(" + METHOD_TYPE + "|:" + FIELD_TYPE + ")?");

    private final Map<String, String> classesByIntermediary = new HashMap<>();
    private final Map<String, String> classesBareById = new HashMap<>();
    private final Set<String> namedClasses = new HashSet<>();
    private final Map<String, String> methodsByIntermediary = new HashMap<>();
    private final Map<String, String> fieldsByIntermediary = new HashMap<>();
    private final Map<String, String> qualifiedMembers = new HashMap<>();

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
                        index.namedClasses.add(mapped);
                        int lastSlash = tokens[1].lastIndexOf('/');
                        if (lastSlash >= 0) {
                            index.classesBareById.put(tokens[1].substring(lastSlash + 1), mapped);
                        }
                    }
                }
                case "m", "f" -> {
                    if (tokens.length >= 4 && currentClassIntermediary != null) {
                        boolean field = tokens[0].equals("f");
                        String mapped = unescape(tokens[3]);
                        (field ? index.fieldsByIntermediary : index.methodsByIntermediary).putIfAbsent(tokens[2], mapped);
                        String selector = "L" + currentClassIntermediary + ";" + tokens[2] + (field ? ":" : "") + tokens[1];
                        index.qualifiedMembers.put(selector, mapped);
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

    public String remapQualifiedFieldName(String ownerIntermediary, String fieldName, String descriptor) {
        String key = "L" + ownerIntermediary.replace('.', '/') + ";" + fieldName + ":" + descriptor;
        String qualified = qualifiedMembers.get(key);
        if (qualified != null) {
            return qualified;
        }
        String mapped = remapFieldName(fieldName);
        return mapped != null ? mapped : fieldName;
    }

    public String remapQualifiedMethodName(String ownerIntermediary, String methodName, String descriptor) {
        if ("<init>".equals(methodName) || "<clinit>".equals(methodName)) {
            return methodName;
        }
        String key = "L" + ownerIntermediary.replace('.', '/') + ";" + methodName + descriptor;
        String qualified = qualifiedMembers.get(key);
        if (qualified != null) {
            return qualified;
        }
        String mapped = remapMethodName(methodName);
        return mapped != null ? mapped : methodName;
    }

    /** Translates one Mixin class reference, member selector, or JVM descriptor. */
    public String remapString(String value) {
        if (value == null || value.isEmpty()) {
            return value;
        }
        String mappedClass = mapClassName(value);
        if (!mappedClass.equals(value)) {
            return mappedClass;
        }
        if (DESCRIPTOR.matcher(value).matches()) {
            return remapDescriptor(value);
        }
        Matcher member = MEMBER.matcher(value);
        if (!member.matches()) {
            return value;
        }
        String owner = member.group(1) != null ? member.group(1) : member.group(2);
        String name = member.group(3);
        String quantifier = Objects.toString(member.group(4), "");
        String descriptor = Objects.toString(member.group(5), "");
        String mappedName = null;
        String prefix = "";
        if (owner != null) {
            mappedName = qualifiedMembers.get("L" + owner.replace('.', '/') + ";" + name + descriptor);
            String mappedOwner = mapClassName(owner);
            prefix = member.group(1) != null ? "L" + mappedOwner + ";" : mappedOwner + ".";
        }
        if (mappedName == null && (owner == null || isGameClass(owner.replace('.', '/')))) {
            mappedName = descriptor.startsWith(":") ? remapFieldName(name) : remapMethodName(name);
            if (mappedName == null && descriptor.isEmpty()) {
                mappedName = remapFieldName(name);
            }
        }
        return prefix + Objects.requireNonNullElse(mappedName, name) + quantifier + remapDescriptor(descriptor);
    }

    private String mapClassName(String name) {
        String internal = name.replace('.', '/');
        String mapped = classesByIntermediary.get(internal);
        if (mapped == null && internal.indexOf('/') < 0) {
            mapped = classesBareById.get(internal);
        }
        if (mapped == null) {
            return name;
        }
        return name.indexOf('.') < 0 ? mapped : mapped.replace('/', '.');
    }

    boolean isGameClass(String internalName) {
        return classesByIntermediary.containsKey(internalName) || namedClasses.contains(internalName);
    }

    static String memberName(String selector) {
        Matcher member = MEMBER.matcher(selector);
        return member.matches() && member.group(5) != null ? member.group(3) : selector;
    }

    public String remapDescriptor(String descriptor) {
        if (descriptor == null || descriptor.isEmpty()) {
            return descriptor;
        }
        return OBJECT_TYPE.matcher(descriptor).replaceAll(type ->
            Matcher.quoteReplacement("L" + mapClassName(type.group(1)) + ";"));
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
