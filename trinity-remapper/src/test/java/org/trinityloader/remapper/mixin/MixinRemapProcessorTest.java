package org.trinityloader.remapper.mixin;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

public class MixinRemapProcessorTest {
    private static final TinyMappingIndex INDEX = TinyMappingIndex.parse("""
        tiny\t2\t0\tintermediary\tnamed
        c\tnet/minecraft/class_1799\tnet/minecraft/world/item/ItemStack
        \tm\t()I\tmethod_7947\tgetCount
        \tf\tI\tfield_7799\tcount
        """);

    private static final String MIXINS_JSON = """
        {
          "required": true,
          "package": "com.example.mod.mixin",
          "compatibilityLevel": "JAVA_21",
          "refmap": "trinity-test-refmap.json",
          "mixins": ["ExampleMixin"],
          "client": [],
          "injectors": { "defaultRequire": 1 }
        }
        """;

    private static final String REFMAP_JSON = """
        {
          "mappings": {
            "com/example/mod/mixin/ExampleMixin": {
              "handler": "Lnet/minecraft/class_1799;method_7947()I"
            }
          }
        }
        """;

    private static byte[] mixinClassBytes() {
        org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
        writer.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_SUPER,
            "com/example/mod/mixin/ExampleMixin", null, "java/lang/Object", null);
        writer.visitField(org.objectweb.asm.Opcodes.ACC_PRIVATE, "field_7799", "I", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static byte[] plainClassBytes() {
        org.objectweb.asm.ClassWriter writer = new org.objectweb.asm.ClassWriter(0);
        writer.visit(org.objectweb.asm.Opcodes.V21, org.objectweb.asm.Opcodes.ACC_SUPER,
            "com/example/mod/Plain", null, "java/lang/Object", null);
        writer.visitField(org.objectweb.asm.Opcodes.ACC_PRIVATE, "field_7799", "I", null, null).visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static Path createJar(Path dir) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{}".getBytes(StandardCharsets.UTF_8));
        entries.put("mod.mixins.json", MIXINS_JSON.getBytes(StandardCharsets.UTF_8));
        entries.put("trinity-test-refmap.json", REFMAP_JSON.getBytes(StandardCharsets.UTF_8));
        entries.put("com/example/mod/mixin/ExampleMixin.class", mixinClassBytes());
        entries.put("com/example/mod/Plain.class", plainClassBytes());

        Files.createDirectories(dir);
        Path jar = dir.resolve("input.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        return jar;
    }

    private static String readEntry(Path jar, String name) throws IOException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            ZipEntry entry = zip.getEntry(name);
            assertThat(entry).as("entry %s", name).isNotNull();
            try (InputStream in = zip.getInputStream(entry)) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        }
    }

    @Test
    void testRemapsMixinClassAndRefmapOnly(@TempDir Path tempDir) throws IOException {
        Path input = createJar(tempDir);
        Path output = tempDir.resolve("output.jar");

        new MixinRemapProcessor().apply(input, output, INDEX);

        // Mixin class fields remapped; plain class untouched
        try (ZipFile zip = new ZipFile(output.toFile())) {
            ClassNodeHolder mixin = readClass(zip, "com/example/mod/mixin/ExampleMixin.class");
            assertThat(mixin.node.fields.get(0).name).isEqualTo("count");
            ClassNodeHolder plain = readClass(zip, "com/example/mod/Plain.class");
            assertThat(plain.node.fields.get(0).name).isEqualTo("field_7799");
        }

        // Refmap text remapped
        assertThat(readEntry(output, "trinity-test-refmap.json"))
            .contains("Lnet/minecraft/world/item/ItemStack;getCount()I");

        // Config itself has no intermediary ids; stays valid
        assertThat(readEntry(output, "mod.mixins.json")).contains("\"package\": \"com.example.mod.mixin\"");
        assertThat(readEntry(output, "fabric.mod.json")).isEqualTo("{}");
    }

    @Test
    void testJarWithoutMixinsPassesThrough(@TempDir Path tempDir) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();
        entries.put("fabric.mod.json", "{}".getBytes(StandardCharsets.UTF_8));
        Path jar = tempDir.resolve("plain.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                out.putNextEntry(new ZipEntry(entry.getKey()));
                out.write(entry.getValue());
                out.closeEntry();
            }
        }
        Path output = tempDir.resolve("out.jar");

        new MixinRemapProcessor().apply(jar, output, INDEX);

        assertThat(readEntry(output, "fabric.mod.json")).isEqualTo("{}");
    }

    private record ClassNodeHolder(org.objectweb.asm.tree.ClassNode node) {}

    private static ClassNodeHolder readClass(ZipFile zip, String name) throws IOException {
        try (InputStream in = zip.getInputStream(zip.getEntry(name))) {
            org.objectweb.asm.tree.ClassNode node = new org.objectweb.asm.tree.ClassNode();
            new org.objectweb.asm.ClassReader(in.readAllBytes()).accept(node, 0);
            return new ClassNodeHolder(node);
        }
    }
}
