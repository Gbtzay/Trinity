package org.trinityloader.remapper.engine;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Builds a complete {@code intermediary -> Mojmap} tiny v2 mapping file.
 *
 * <p>Inputs are joined on the shared <em>official (obfuscated)</em> namespace:
 * Fabric's intermediary mappings map official→intermediary, Mojang's ProGuard
 * mappings map Mojmap→official. The merged output uses intermediary as the
 * source namespace (member rows carry the intermediary name, an
 * intermediary-namespaced descriptor, and the Mojmap name), matching what
 * {@code TrinityRemapEngine} and {@code TinyMappingIndex} consume.</p>
 *
 * <p>Usage: {@code FullMappingGenerator <intermediary.tiny> <client.txt>
 * <server.txt> <output.tiny>}</p>
 */
public final class FullMappingGenerator {

    /** memberKey(owner, name, desc) in the OFFICIAL namespace. */
    private static String key(String owner, String name, String desc) {
        return owner + '#' + name + '#' + desc;
    }

    private static final class InterSide {
        final Map<String, String> classes = new LinkedHashMap<>();       // official -> intermediary
        final Map<String, String> methods = new LinkedHashMap<>();       // key -> intermediary
        final Map<String, String> fields = new LinkedHashMap<>();        // key -> intermediary
    }

    private static final class NamedSide {
        final Map<String, String> classesOffToNamed = new LinkedHashMap<>(); // official -> mojmap
        final Map<String, String> classesNamedToOff = new HashMap<>();       // mojmap -> official
        final Map<String, String> methods = new LinkedHashMap<>();           // key(official) -> mojmap
        final Map<String, String> fields = new LinkedHashMap<>();            // key(official) -> mojmap
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 4) {
            throw new IllegalArgumentException(
                "Usage: FullMappingGenerator <intermediary.tiny-or-jar> <client.txt> <server.txt> <output.tiny> [reverse.tiny]");
        }
        Path intermediary = Path.of(args[0]);
        if (intermediary.toString().endsWith(".jar")) {
            Path extracted = Path.of(args[3]).resolveSibling("intermediary-extracted.tiny");
            extractIntermediary(intermediary, extracted);
            intermediary = extracted;
        }
        int written = generate(intermediary, Path.of(args[1]), Path.of(args[2]), Path.of(args[3]));
        System.out.println("[FullMappings] classes written: " + written);
        if (args.length >= 5) {
            writeReversed(intermediary, Path.of(args[1]), Path.of(args[2]), Path.of(args[4]));
        }
    }

    /**
     * Emits the reversed tiny file (named -> intermediary), with descriptors
     * in the named namespace. Used to build an intermediary-namespaced game
     * jar for TinyRemapper's classpath: member mapping requires hierarchy
     * resolution against classes in the SAME namespace as the input.
     */
    static void writeReversed(Path intermediaryTiny, Path proguardClient, Path proguardServer, Path output)
        throws IOException {
        InterSide inter = new InterSide();
        parseIntermediary(intermediaryTiny, inter);
        NamedSide named = new NamedSide();
        parseProGuard(Files.readAllLines(proguardClient, StandardCharsets.UTF_8), named);
        parseProGuard(Files.readAllLines(proguardServer, StandardCharsets.UTF_8), named);

        // named -> intermediary for descriptor conversion
        Map<String, String> namedToInter = new LinkedHashMap<>();
        for (var e : inter.classes.entrySet()) {
            namedToInter.put(e.getValue(), e.getKey());
        }

        Map<String, List<String[]>> methodsByNamedOwner = new LinkedHashMap<>();
        for (var e : inter.methods.entrySet()) {
            String k = e.getKey();
            int first = k.indexOf('#');
            int last = k.lastIndexOf('#');
            String namedOwner = named.classesOffToNamed.get(k.substring(0, first));
            if (namedOwner == null) {
                continue;
            }
            methodsByNamedOwner.computeIfAbsent(namedOwner, o -> new ArrayList<>())
                .add(new String[] {k.substring(first + 1, last), k.substring(last + 1), e.getValue()});
        }
        Map<String, List<String[]>> fieldsByNamedOwner = new LinkedHashMap<>();
        for (var e : inter.fields.entrySet()) {
            String k = e.getKey();
            int first = k.indexOf('#');
            int last = k.lastIndexOf('#');
            String namedOwner = named.classesOffToNamed.get(k.substring(0, first));
            if (namedOwner == null) {
                continue;
            }
            fieldsByNamedOwner.computeIfAbsent(namedOwner, o -> new ArrayList<>())
                .add(new String[] {k.substring(first + 1, last), k.substring(last + 1), e.getValue()});
        }

        int classRows = 0;
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            writer.write("tiny\t2\t0\tnamed\tintermediary\n");
            for (var e : inter.classes.entrySet()) {
                String namedName = named.classesOffToNamed.get(e.getKey());
                if (namedName == null) {
                    continue;
                }
                writer.write("c\t" + namedName + "\t" + e.getValue() + "\n");
                classRows++;
                for (String[] method : methodsByNamedOwner.getOrDefault(namedName, List.of())) {
                    String namedMethod = named.methods.get(key(e.getKey(), method[0], method[1]));
                    if (namedMethod == null) {
                        continue;
                    }
                    // desc is official here (from the intermediary side); to be a
                    // named-namespace descriptor, convert official -> named.
                    String namedDesc = convertDesc(method[1], named.classesOffToNamed);
                    writer.write("\tm\t" + namedDesc + "\t" + namedMethod + "\t" + method[2] + "\n");
                }
                for (String[] field : fieldsByNamedOwner.getOrDefault(namedName, List.of())) {
                    String namedField = named.fields.get(key(e.getKey(), field[0], field[1]));
                    if (namedField == null) {
                        continue;
                    }
                    String namedDesc = convertDesc(field[1], named.classesOffToNamed);
                    writer.write("\tf\t" + namedDesc + "\t" + namedField + "\t" + field[2] + "\n");
                }
            }
        }
        System.out.println("[FullMappings] reversed file classes: " + classRows);
    }

    /** @return the number of class rows written. */
    public static int generate(Path intermediaryTiny, Path proguardClient, Path proguardServer, Path output)
        throws IOException {
        InterSide inter = new InterSide();
        parseIntermediary(intermediaryTiny, inter);

        NamedSide named = new NamedSide();
        List<String> clientLines = Files.readAllLines(proguardClient, StandardCharsets.UTF_8);
        List<String> serverLines = Files.readAllLines(proguardServer, StandardCharsets.UTF_8);
        parseProGuard(clientLines, named);
        parseProGuard(serverLines, named);

        return writeMerged(inter, named, output);
    }

    /** Extracts {@code mappings/mappings.tiny} from the intermediary artifact jar. */
    public static Path extractIntermediary(Path intermediaryJar, Path targetTiny) throws IOException {
        try (ZipFile zip = new ZipFile(intermediaryJar.toFile())) {
            ZipEntry entry = zip.getEntry("mappings/mappings.tiny");
            if (entry == null) {
                throw new IOException("mappings/mappings.tiny not found in " + intermediaryJar);
            }
            Files.createDirectories(targetTiny.toAbsolutePath().getParent());
            try (var in = zip.getInputStream(entry)) {
                Files.copy(in, targetTiny, StandardCopyOption.REPLACE_EXISTING);
            }
        }
        return targetTiny;
    }

    // ------------------------------------------------------------------
    // Intermediary (tiny v1, flat rows, namespaces: official -> intermediary)
    // ------------------------------------------------------------------

    /**
     * Parses Fabric's intermediary mappings. The artifact ships tiny v1 with
     * flat rows and the official owner encoded per member:
     *
     * <pre>
     * v1  official intermediary
     * CLASS    &lt;officialClass&gt; &lt;intermediaryClass&gt;
     * FIELD    &lt;officialOwner&gt; &lt;officialDesc&gt; &lt;officialName&gt; &lt;intermediaryName&gt;
     * METHOD   &lt;officialOwner&gt; &lt;officialDesc&gt; &lt;officialName&gt; &lt;intermediaryName&gt;
     * </pre>
     */
    private static void parseIntermediary(Path tiny, InterSide out) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(tiny, StandardCharsets.UTF_8)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty() || line.charAt(0) == '#') {
                    continue;
                }
                String[] tokens = line.split("\t", -1);
                switch (tokens[0]) {
                    case "v1" -> { /* header */ }
                    case "CLASS" -> {
                        if (tokens.length >= 3) {
                            out.classes.put(slashed(tokens[1]), tokens[2]);
                        }
                    }
                    case "METHOD" -> {
                        // METHOD officialOwner officialDesc officialName intermediaryName
                        if (tokens.length >= 5) {
                            String owner = slashed(tokens[1]);
                            // Unobfuscated classes have no CLASS row (Fabric's
                            // intermediary only assigns IDs to obfuscated
                            // classes); their official name IS their
                            // intermediary name, so register the identity.
                            out.classes.putIfAbsent(owner, owner);
                            out.methods.put(key(owner, tokens[3], tokens[2]), tokens[4]);
                        }
                    }
                    case "FIELD" -> {
                        if (tokens.length >= 5) {
                            String owner = slashed(tokens[1]);
                            out.classes.putIfAbsent(owner, owner);
                            out.fields.put(key(owner, tokens[3], tokens[2]), tokens[4]);
                        }
                    }
                    default -> { /* unknown rows ignored */ }
                }
            }
        }
    }

    // ------------------------------------------------------------------
    // Mojang ProGuard (named -> official)
    // ------------------------------------------------------------------

    private static void parseProGuard(List<String> lines, NamedSide out) {
        // Pass 1: class rows (needed to translate member type references).
        for (String raw : lines) {
            if (raw.isEmpty() || raw.charAt(0) == '#') {
                continue;
            }
            if (Character.isWhitespace(raw.charAt(0))) {
                continue; // member line
            }
            int arrow = raw.indexOf("->");
            if (arrow < 0 || !raw.endsWith(":")) {
                continue;
            }
            String named = raw.substring(0, arrow).trim();
            String official = raw.substring(arrow + 2, raw.length() - 1).trim();
            String namedSlashed = slashed(named);
            String officialSlashed = slashed(official);
            out.classesNamedToOff.put(namedSlashed, officialSlashed);
            out.classesOffToNamed.putIfAbsent(officialSlashed, namedSlashed);
        }

        // Pass 2: member rows.
        String currentOfficial = null;
        for (String raw : lines) {
            if (raw.isEmpty() || raw.charAt(0) == '#') {
                continue;
            }
            if (!Character.isWhitespace(raw.charAt(0))) {
                int arrow = raw.indexOf("->");
                if (arrow >= 0 && raw.endsWith(":")) {
                    currentOfficial = slashed(raw.substring(arrow + 2, raw.length() - 1).trim());
                }
                continue;
            }
            if (currentOfficial == null) {
                continue;
            }
            String line = stripLineNumbers(raw.trim());
            int arrow = line.indexOf("->");
            if (arrow < 0) {
                continue;
            }
            String signature = line.substring(0, arrow).trim();
            String officialName = line.substring(arrow + 2).trim();
            int paren = signature.indexOf('(');
            if (paren < 0) {
                // Field: <type> <name>
                int space = signature.lastIndexOf(' ');
                if (space <= 0) {
                    continue;
                }
                String namedType = stripGenerics(signature.substring(0, space).trim());
                String fieldName = signature.substring(space + 1).trim();
                String desc = "L" + mapType(namedType, out.classesNamedToOff) + ";";
                out.fields.putIfAbsent(key(currentOfficial, officialName, desc), fieldName);
            } else {
                // Method: <retType> <name>(<args>) -> <officialName>
                int space = signature.lastIndexOf(' ', paren);
                if (space <= 0) {
                    continue;
                }
                String namedRet = stripGenerics(signature.substring(0, space).trim());
                int close = signature.lastIndexOf(')');
                String namedArgs = signature.substring(paren + 1, close);
                String methodName = signature.substring(space + 1, paren).trim();
                String desc = methodDesc(namedArgs, namedRet, out.classesNamedToOff);
                out.methods.putIfAbsent(key(currentOfficial, officialName, desc), methodName);
            }
        }
    }

    private static String stripLineNumbers(String line) {
        // ProGuard emits optional "12:34:" line-number prefixes on methods.
        int colon1 = line.indexOf(':');
        if (colon1 > 0 && line.indexOf(':', colon1 + 1) >= 0) {
            String head = line.substring(0, line.indexOf(':', colon1 + 1) + 1);
            if (head.matches("\\d+:\\d+:")) {
                return line.substring(head.length());
            }
        }
        return line;
    }

    private static String stripGenerics(String type) {
        int open = type.indexOf('<');
        return open >= 0 ? type.substring(0, open).trim() : type;
    }

    private static final Map<String, String> PRIMITIVES = Map.of(
        "void", "V", "boolean", "Z", "byte", "B", "short", "S",
        "char", "C", "int", "I", "long", "J", "float", "F", "double", "D");

    /** Converts one ProGuard type token to an internal name (no L/;). */
    private static String mapType(String type, Map<String, String> namedToOff) {
        int dims = 0;
        while (type.endsWith("[]")) {
            dims++;
            type = type.substring(0, type.length() - 2);
        }
        String primitive = PRIMITIVES.get(type);
        String internal = primitive != null
            ? primitive
            : namedToOff.getOrDefault(slashed(stripGenerics(type)), slashed(stripGenerics(type)));
        return "[".repeat(dims) + internal;
    }

    private static String methodDesc(String namedArgs, String namedRet, Map<String, String> namedToOff) {
        StringBuilder desc = new StringBuilder("(");
        if (!namedArgs.isBlank()) {
            for (String arg : splitArgs(namedArgs)) {
                desc.append(toDesc(arg, namedToOff));
            }
        }
        desc.append(')');
        desc.append(toDesc(namedRet, namedToOff));
        return desc.toString();
    }

    /** Splits a ProGuard argument list on commas outside generics. */
    private static List<String> splitArgs(String args) {
        List<String> parts = new ArrayList<>();
        int depth = 0;
        StringBuilder current = new StringBuilder();
        for (int i = 0; i < args.length(); i++) {
            char c = args.charAt(i);
            if (c == '<') {
                depth++;
            } else if (c == '>') {
                depth--;
            } else if (c == ',' && depth == 0) {
                parts.add(current.toString().trim());
                current.setLength(0);
                continue;
            }
            current.append(c);
        }
        if (!current.isEmpty()) {
            parts.add(current.toString().trim());
        }
        return parts;
    }

    private static String toDesc(String type, Map<String, String> namedToOff) {
        String mapped = mapType(type, namedToOff);
        return mapped.startsWith("[") || mapped.length() == 1
            ? mapped
            : "L" + mapped + ";";
    }

    private static String slashed(String name) {
        return name.replace('.', '/');
    }

    // ------------------------------------------------------------------
    // Join + emit
    // ------------------------------------------------------------------

    private static int writeMerged(InterSide inter, NamedSide named, Path output) throws IOException {
        // Class-name conversion for descriptors: official -> intermediary.
        Map<String, String> offToInter = inter.classes;

        // Owner rekeying: members are keyed by official owner; group them per owner.
        Map<String, List<String[]>> methodsByOwner = new LinkedHashMap<>();
        for (var entry : inter.methods.entrySet()) {
            String k = entry.getKey();
            int first = k.indexOf('#');
            int last = k.lastIndexOf('#');
            methodsByOwner.computeIfAbsent(k.substring(0, first), o -> new ArrayList<>())
                .add(new String[] {k.substring(first + 1, last), k.substring(last + 1), entry.getValue()});
        }
        Map<String, List<String[]>> fieldsByOwner = new LinkedHashMap<>();
        for (var entry : inter.fields.entrySet()) {
            String k = entry.getKey();
            int first = k.indexOf('#');
            int last = k.lastIndexOf('#');
            fieldsByOwner.computeIfAbsent(k.substring(0, first), o -> new ArrayList<>())
                .add(new String[] {k.substring(first + 1, last), k.substring(last + 1), entry.getValue()});
        }

        int classRows = 0;
        int methodRows = 0;
        int fieldRows = 0;
        Files.createDirectories(output.toAbsolutePath().getParent());
        try (BufferedWriter writer = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
            writer.write("tiny\t2\t0\tintermediary\tnamed\n");
            for (var classEntry : inter.classes.entrySet()) {
                String official = classEntry.getKey();
                String namedName = named.classesOffToNamed.get(official);
                if (namedName == null) {
                    continue;
                }
                writer.write("c\t" + classEntry.getValue() + "\t" + namedName + "\n");
                classRows++;

                for (String[] method : methodsByOwner.getOrDefault(official, List.of())) {
                    String namedMethod = named.methods.get(key(official, method[0], method[1]));
                    if (namedMethod == null) {
                        continue;
                    }
                    // Tiny v2 member rows are DESC-first: m <desc> <srcName> <dstName>
                    writer.write("\tm\t" + convertDesc(method[1], offToInter) + "\t"
                        + method[2] + "\t" + namedMethod + "\n");
                    methodRows++;
                }
                for (String[] field : fieldsByOwner.getOrDefault(official, List.of())) {
                    String namedField = named.fields.get(key(official, field[0], field[1]));
                    if (namedField == null) {
                        continue;
                    }
                    writer.write("\tf\t" + convertDesc(field[1], offToInter) + "\t"
                        + field[2] + "\t" + namedField + "\n");
                    fieldRows++;
                }
            }
        }
        System.out.println("[FullMappings] merged: classes=" + classRows
            + ", methods=" + methodRows + ", fields=" + fieldRows);
        return classRows;
    }

    /** Replaces class names inside a descriptor using the given map. */
    static String convertDesc(String desc, Map<String, String> map) {
        StringBuilder out = new StringBuilder(desc.length());
        int i = 0;
        while (i < desc.length()) {
            char c = desc.charAt(i);
            if (c == 'L') {
                int end = desc.indexOf(';', i);
                if (end < 0) {
                    out.append(desc.substring(i));
                    break;
                }
                String cls = desc.substring(i + 1, end);
                out.append('L').append(map.getOrDefault(cls, cls)).append(';');
                i = end + 1;
            } else {
                out.append(c);
                i++;
            }
        }
        return out.toString();
    }
}
