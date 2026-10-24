package org.trinityloader.remapper.engine;

import net.fabricmc.tinyremapper.IMappingProvider;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Deterministic {@link IMappingProvider} over a tiny v2 mapping file with
 * desc-first member rows ({@code m <srcDesc> <srcName> <dstName>}).
 *
 * <p>Replaces {@code TinyUtils.createTinyMappingProvider}, which proved
 * unreliable for member mappings in this pipeline (classes remapped, methods
 * silently did not, even with a spec-correct minimal file).</p>
 */
public final class TinyFileMappingProvider implements IMappingProvider {
    private static final char SEP = '\u0000';

    private final Map<String, String> classes = new LinkedHashMap<>();
    /** key: owner\0name\0desc(src) -> dstName. Descriptors stay in src ns. */
    private final Map<String, String> methodNames = new LinkedHashMap<>();
    private final Map<String, String> fieldNames = new LinkedHashMap<>();

    public TinyFileMappingProvider(Path tinyFile) throws IOException {
        try (BufferedReader reader = Files.newBufferedReader(tinyFile, StandardCharsets.UTF_8)) {
            String first = reader.readLine();
            if (first != null && first.startsWith("v1\t")) {
                parseV1(reader);
            } else {
                parseV2(first, reader);
            }
        }
    }

    /**
     * Tiny v1 (Fabric intermediary native format), flat rows with the owner
     * encoded per member:
     * {@code METHOD <srcOwner> <srcDesc> <srcName> <dstName>}.
     */
    private void parseV1(BufferedReader reader) throws IOException {
        String line;
        while ((line = reader.readLine()) != null) {
            if (line.isEmpty() || line.charAt(0) == '#') {
                continue;
            }
            String[] t = line.split("\t", -1);
            switch (t[0]) {
                case "CLASS" -> {
                    if (t.length >= 3) {
                        classes.put(t[1], t[2]);
                    }
                }
                case "METHOD" -> {
                    if (t.length >= 5) {
                        methodNames.put(key(t[1], t[3], t[2]), t[4]);
                    }
                }
                case "FIELD" -> {
                    if (t.length >= 5) {
                        fieldNames.put(key(t[1], t[3], t[2]), t[4]);
                    }
                }
                default -> { }
            }
        }
    }

    /** Tiny v2, desc-first member rows: {@code m <srcDesc> <srcName> <dstName>}. */
    private void parseV2(String firstLine, BufferedReader reader) throws IOException {
        String currentSrcClass = null;
        String line = firstLine;
        while (true) {
            if (line != null && !line.isEmpty()) {
                boolean member = line.charAt(0) == '\t';
                String body = member ? line.substring(1) : line;
                String[] t = body.split("\t", -1);
                switch (t[0]) {
                    case "tiny" -> { /* header */ }
                    case "c" -> {
                        if (t.length >= 3) {
                            currentSrcClass = t[1];
                            classes.put(t[1], t[2]);
                        }
                    }
                    case "m" -> {
                        // m <srcDesc> <srcName> <dstName>
                        if (t.length >= 4 && currentSrcClass != null) {
                            methodNames.put(key(currentSrcClass, t[2], t[1]), t[3]);
                        }
                    }
                    case "f" -> {
                        if (t.length >= 4 && currentSrcClass != null) {
                            fieldNames.put(key(currentSrcClass, t[2], t[1]), t[3]);
                        }
                    }
                    default -> { /* parameters/comments ignored */ }
                }
            }
            line = reader.readLine();
            if (line == null) {
                break;
            }
        }
    }

    private static String key(String owner, String name, String desc) {
        return owner + SEP + name + SEP + desc;
    }

    @Override
    public void load(MappingAcceptor acceptor) {
        for (Map.Entry<String, String> entry : classes.entrySet()) {
            acceptor.acceptClass(entry.getKey(), entry.getValue());
        }
        for (Map.Entry<String, String> entry : methodNames.entrySet()) {
            acceptor.acceptMethod(memberOf(entry.getKey()), entry.getValue());
        }
        for (Map.Entry<String, String> entry : fieldNames.entrySet()) {
            acceptor.acceptField(memberOf(entry.getKey()), entry.getValue());
        }
    }

    private static Member memberOf(String key) {
        int first = key.indexOf(SEP);
        int last = key.lastIndexOf(SEP);
        return new Member(
            key.substring(0, first),
            key.substring(first + 1, last),
            key.substring(last + 1));
    }

    public int classCount() {
        return classes.size();
    }

    public int methodCount() {
        return methodNames.size();
    }

    public int fieldCount() {
        return fieldNames.size();
    }
}
