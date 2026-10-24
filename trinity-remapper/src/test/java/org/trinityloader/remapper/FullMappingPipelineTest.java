package org.trinityloader.remapper;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.trinityloader.remapper.engine.BuiltinMappingResolver;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * M1 acceptance: a jar written entirely in intermediary names (pulled from the
 * generated full mapping, well beyond the embedded subset) must come out of
 * the remap pipeline as pure Mojmap with zero intermediary references.
 */
public class FullMappingPipelineTest {

    /** Intermediary/named pairs verified to exist only in the full mapping. */
    private record Pair(String intermediaryClass, String namedClass,
                        String intermediaryMethod, String namedMethod, String methodDesc) {}

    private static List<Pair> selectPairs(Path mapping) throws Exception {
        List<Pair> pairs = new ArrayList<>();
        try (var reader = Files.newBufferedReader(mapping)) {
            String line;
            String currentInter = null;
            String currentNamed = null;
            while ((line = reader.readLine()) != null && pairs.size() < 3) {
                if (line.startsWith("c\t")) {
                    String[] t = line.split("\t", -1);
                    currentInter = t[1];
                    currentNamed = t[2];
                } else if (line.startsWith("\tm\t") && currentInter != null
                    && currentInter.startsWith("net/minecraft/class_")
                    && currentNamed.startsWith("net/minecraft/")) {
                    String[] t = line.substring(1).split("\t", -1);
                    // m <interDesc> <interName> <namedName>
                    if (t.length >= 4 && t[1].startsWith("(") && !t[1].contains("class_")) {
                        pairs.add(new Pair(currentInter, currentNamed, t[2], t[3], t[1]));
                    }
                }
            }
        }
        return pairs;
    }

    /** Dummy intermediary class declaring the referenced method. */
    private static byte[] buildTarget(Pair p) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC, p.intermediaryClass(),
            null, "java/lang/Object", null);
        var target = writer.visitMethod(Opcodes.ACC_STATIC,
            p.intermediaryMethod(), p.methodDesc(), null, null);
        target.visitCode();
        target.visitInsn(Opcodes.RETURN);
        target.visitMaxs(0, 0);
        target.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] buildClass(Pair p) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
            "test/Synth", null, "java/lang/Object", null);
        var clinit = writer.visitMethod(Opcodes.ACC_STATIC, "<clinit>", "()V", null, null);
        clinit.visitCode();
        // Reference the intermediary class + method directly.
        clinit.visitMethodInsn(Opcodes.INVOKESTATIC, p.intermediaryClass(),
            p.intermediaryMethod(), p.methodDesc(), false);
        clinit.visitInsn(Opcodes.RETURN);
        clinit.visitMaxs(0, 0);
        clinit.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void testFullMappingRemovesAllIntermediaryReferences(@TempDir Path tempDir) throws Exception {
        Path mapping = BuiltinMappingResolver.getOrExtractMapping("1.21.1");
        Assumptions.assumeTrue(mapping.getFileName().toString().contains("full"),
            "full generated mapping not on the classpath (generateFullMappings did not run)");

        List<Pair> pairs = selectPairs(mapping);
        assertThat(pairs).hasSize(3);

        // Jar with one class per pair plus materialized intermediary target
        // classes: TinyRemapper applies member mappings only to classes it can
        // resolve (see TrinityRemapEngine.withClasspathJars).
        Path input = tempDir.resolve("synthetic.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(input))) {
            for (int i = 0; i < pairs.size(); i++) {
                out.putNextEntry(new ZipEntry("test/Synth" + i + ".class"));
                out.write(buildClass(pairs.get(i)));
                out.closeEntry();
                out.putNextEntry(new ZipEntry(pairs.get(i).intermediaryClass() + ".class"));
                out.write(buildTarget(pairs.get(i)));
                out.closeEntry();
            }
        }

        Path output = tempDir.resolve("remapped.jar");
        new TrinityRemapEngine(mapping, "intermediary", "named").remap(input, output);

        try (ZipFile zip = new ZipFile(output.toFile())) {
            var entries = zip.entries();
            int checked = 0;
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                byte[] bytes;
                try (InputStream in = zip.getInputStream(entry)) {
                    bytes = in.readAllBytes();
                }
                String text = new String(bytes, java.nio.charset.StandardCharsets.ISO_8859_1);
                assertThat(text)
                    .as("%s must not reference intermediary names", entry.getName())
                    .doesNotContain("class_");
                for (Pair p : pairs) {
                    if (text.contains(p.namedClass())) {
                        assertThat(text).contains(p.namedMethod());
                        checked++;
                    }
                }
            }
            assertThat(checked).as("named class references found").isGreaterThan(0);
        }
    }

    @Test
    void testFullMappingCompleteness() throws Exception {
        Path mapping = BuiltinMappingResolver.getOrExtractMapping("1.21.1");
        Assumptions.assumeTrue(mapping.getFileName().toString().contains("full"),
            "full generated mapping not on the classpath");

        int classes = 0;
        try (var reader = Files.newBufferedReader(mapping)) {
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.startsWith("c\t")) {
                    classes++;
                }
            }
        }
        // 1.21.1 has ~8k mapped classes; the embedded subset has ~20.
        assertThat(classes).isGreaterThan(5000);
    }
}
