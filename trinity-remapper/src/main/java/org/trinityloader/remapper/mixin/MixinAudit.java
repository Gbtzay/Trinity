package org.trinityloader.remapper.mixin;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Pre-flight mixin audit: checks, per mixin configuration, that the classes a
 * mixin targets actually exist among the remap classpath jars (the
 * intermediary-namespaced game jars). A target that is missing there is a
 * mixin that will fail at apply time (or silently no-op); reporting it at
 * transform time turns a runtime surprise into an attributed degradation.
 *
 * <p>Targets are read with ASM from the <b>remapped</b> {@code @Mixin}
 * annotation's {@code value}, which {@link MixinClassRemapper} has already
 * converted to the names the runtime will see. Signature references that are
 * not targets are never inspected, so there are no false positives from
 * ordinary member signatures.</p>
 */
public final class MixinAudit {

    /** One audit finding: a mixin config entry whose target class is absent. */
    public record MissingTarget(String config, String mixinClass, String targetClass) {}

    private final List<Path> classpathJars;
    private final Map<String, Boolean> classPresence = new LinkedHashMap<>();

    public MixinAudit(List<Path> classpathJars) {
        this.classpathJars = classpathJars == null ? List.of() : List.copyOf(classpathJars);
    }

    /**
     * Audits every mixin config in the remapped jar.
     *
     * @return findings for targets that exist nowhere on the classpath
     */
    public List<MissingTarget> audit(Path remappedJar) throws Exception {
        List<MissingTarget> findings = new ArrayList<>();
        try (ZipFile zip = new ZipFile(remappedJar.toFile())) {
            var entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                if (entry.isDirectory() || !entry.getName().endsWith(".mixins.json")) {
                    continue;
                }
                String content;
                try (InputStream in = zip.getInputStream(entry)) {
                    content = new String(in.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                }
                auditConfig(entry.getName(), content, zip, findings);
            }
        }
        return findings;
    }

    private void auditConfig(String configName, String configJson, ZipFile zip,
                             List<MissingTarget> findings) {
        com.google.gson.JsonObject config;
        try {
            config = com.google.gson.JsonParser.parseString(configJson).getAsJsonObject();
        } catch (RuntimeException e) {
            return;
        }
        String pkg = config.has("package") && config.get("package").isJsonPrimitive()
            ? config.get("package").getAsString().replace('.', '/')
            : "";

        for (String key : java.util.List.of("mixins", "client", "server")) {
            com.google.gson.JsonArray list = config.has(key) && config.get(key).isJsonArray()
                ? config.getAsJsonArray(key)
                : new com.google.gson.JsonArray();
            for (com.google.gson.JsonElement element : list) {
                if (!element.isJsonPrimitive()) {
                    continue;
                }
                String entry = element.getAsString();
                int generic = entry.indexOf('<');
                if (generic >= 0) {
                    entry = entry.substring(0, generic);
                }
                String mixinInternal = pkg.isEmpty() ? entry : pkg + "/" + entry;
                List<String> targets = readMixinTargets(zip, mixinInternal);
                for (String target : targets) {
                    if (!classExists(target)) {
                        findings.add(new MissingTarget(configName, mixinInternal, target));
                    }
                }
            }
        }
    }

    /**
     * Reads the {@code value} of the {@code @Mixin} annotation with ASM and
     * normalizes targets to internal names. Wildcard and nested-annotation
     * forms resolve to empty strings and are skipped by the caller.
     */
    private List<String> readMixinTargets(ZipFile zip, String mixinInternal) {
        List<String> targets = new ArrayList<>();
        try {
            ZipEntry entry = zip.getEntry(mixinInternal + ".class");
            if (entry == null) {
                return targets;
            }
            byte[] data;
            try (InputStream in = zip.getInputStream(entry)) {
                data = in.readAllBytes();
            }
            ClassReader reader = new ClassReader(data);
            reader.accept(new ClassVisitor(Opcodes.ASM9) {
                @Override
                public AnnotationVisitor visitAnnotation(String descriptor, boolean visible) {
                    if (!"Lorg/spongepowered/asm/mixin/Mixin;".equals(descriptor)) {
                        return null;
                    }
                    return new AnnotationVisitor(Opcodes.ASM9) {
                        @Override
                        public void visit(String name, Object value) {
                            addTarget(value);
                        }

                        @Override
                        public AnnotationVisitor visitArray(String name) {
                            return new AnnotationVisitor(Opcodes.ASM9) {
                                @Override
                                public void visit(String unused, Object value) {
                                    addTarget(value);
                                }
                            };
                        }

                        private void addTarget(Object value) {
                            if (value instanceof org.objectweb.asm.Type type) {
                                targets.add(type.getInternalName());
                            } else if (value instanceof String s) {
                                // String form: internal name, or ".class" suffix,
                                // possibly a wildcard trailing '*'.
                                String t = s.endsWith(".class")
                                    ? s.substring(0, s.length() - 6)
                                    : s;
                                targets.add(t);
                            }
                        }
                    };
                }
            }, 0);
        } catch (Exception e) {
            // unreadable class: no findings from this mixin
        }
        return targets;
    }

    private boolean classExists(String internalName) {
        if (internalName.isEmpty() || internalName.endsWith("*")) {
            return true; // wildcard targets can't be pre-checked statically
        }
        Boolean cached = classPresence.get(internalName);
        if (cached != null) {
            return cached;
        }
        boolean exists = false;
        String resource = internalName + ".class";
        for (Path jar : classpathJars) {
            try (ZipFile zip = new ZipFile(jar.toFile())) {
                if (zip.getEntry(resource) != null) {
                    exists = true;
                    break;
                }
            } catch (Exception ignored) {
                // unreadable jar: treat as non-authoritative
            }
        }
        classPresence.put(internalName, exists);
        return exists;
    }
}
