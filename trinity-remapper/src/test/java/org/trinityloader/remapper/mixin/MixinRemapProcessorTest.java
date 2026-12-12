package org.trinityloader.remapper.mixin;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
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

    private static byte[] mixinClass(String name) {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_ABSTRACT, name, null, "java/lang/Object", null);
        var mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        stringArray(mixin, "targets", "net.minecraft.class_1799");
        mixin.visitEnd();
        writer.visitField(Opcodes.ACC_PRIVATE, "field_7799", "I", null, null)
            .visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true);
        var method = writer.visitMethod(Opcodes.ACC_ABSTRACT, "handler", "()V", null, null);
        var inject = method.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        stringArray(inject, "method", "read");
        inject.visit("id", "method_7947");
        var points = inject.visitArray("at");
        var at = points.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "FIELD");
        at.visit("target", "countAlias");
        stringArray(at, "args", "field_7799");
        at.visitEnd();
        points.visitEnd();
        inject.visitEnd();
        var other = method.visitAnnotation("Lexample/Other;", true);
        other.visit("method", "method_7947");
        other.visit("read", "countAlias");
        other.visitEnd();
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static void stringArray(AnnotationVisitor annotation, String key, String value) {
        var array = annotation.visitArray(key);
        array.visit(null, value);
        array.visitEnd();
    }

    private static Path createJar(Path jar, Map<String, byte[]> entries) throws IOException {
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
        String metadata = "{\"mixins\":[\"mod.mixins.json\"]}";
        Path input = createJar(tempDir.resolve("input.jar"), Map.of(
            "fabric.mod.json", metadata.getBytes(StandardCharsets.UTF_8),
            "mod.mixins.json", MIXINS_JSON.getBytes(StandardCharsets.UTF_8),
            "trinity-test-refmap.json", REFMAP_JSON.getBytes(StandardCharsets.UTF_8),
            "com/example/mod/mixin/ExampleMixin.class", mixinClass("com/example/mod/mixin/ExampleMixin"),
            "com/example/mod/Plain.class", mixinClass("com/example/mod/Plain")));
        Path output = tempDir.resolve("output.jar");

        new MixinRemapProcessor().apply(input, output, INDEX);

        // Mixin class fields remapped; plain class untouched
        try (ZipFile zip = new ZipFile(output.toFile())) {
            assertThat(readClass(zip, "com/example/mod/mixin/ExampleMixin.class").fields.getFirst().name).isEqualTo("count");
            assertThat(readClass(zip, "com/example/mod/Plain.class").fields.getFirst().name).isEqualTo("field_7799");
        }

        // Refmap text remapped
        assertThat(readEntry(output, "trinity-test-refmap.json"))
            .contains("Lnet/minecraft/world/item/ItemStack;getCount()I");

        // Config itself has no intermediary ids; stays valid
        assertThat(readEntry(output, "mod.mixins.json")).contains("\"package\": \"com.example.mod.mixin\"");
        assertThat(readEntry(output, "fabric.mod.json")).isEqualTo(metadata);
    }

    @Test
    void selectsDeclaredConfigsAndTheirClassSpecificRefmaps(@TempDir Path tempDir) throws IOException {
        String metadata = """
            {"mixins":["mod.mixin.json",{"config":"configs/side.json","environment":"client"}]}
            """;
        String serverConfig = """
            {"package":"example","server":["sub.A"],"refmap":"maps/one.json","plugin":"example.field_7799"}
            """;
        String clientConfig = """
            {"package":"example","client":["sub.B"],"refmap":"two.refmap.json"}
            """;
        String classMappings = """
            {"example/sub/A":{"read":"Lnet/minecraft/class_1799;method_7947()I",
              "countAlias":"Lnet/minecraft/class_1799;field_7799:I","method_7947":"method_7947()I"}}
            """;
        String firstRefmap = """
            {"mappings":%s,"data":{"named:intermediary":%s,"named:official":{"example/sub/A":{"read":"a"}}},
             "note":"method_7947"}
            """.formatted(classMappings, classMappings);
        String secondRefmap = """
            {"data":{"named:intermediary":{"example/sub/B":{"read":"method_7947()I"},
              "example/sub/A":{"read":"wrong"}}}}
            """;
        var entries = new LinkedHashMap<String, byte[]>();
        Map.of("fabric.mod.json", metadata, "mod.mixin.json", serverConfig, "configs/side.json", clientConfig,
            "unused.mixins.json", "{\"package\":\"example\",\"mixins\":[\"Unused\"]}",
            "maps/one.json", firstRefmap, "two.refmap.json", secondRefmap, "unused-refmap.json", firstRefmap)
            .forEach((key, value) -> entries.put(key, value.getBytes(StandardCharsets.UTF_8)));
        for (String name : List.of("example/sub/A", "example/sub/B", "example/Unused")) {
            entries.put(name + ".class", mixinClass(name));
        }
        Path output = tempDir.resolve("output.jar");
        new MixinRemapProcessor().apply(createJar(tempDir.resolve("input.jar"), entries), output, INDEX);

        try (ZipFile zip = new ZipFile(output.toFile())) {
            var a = readClass(zip, "example/sub/A.class");
            assertThat(a.fields.getFirst().name).isEqualTo("count");
            var annotations = a.methods.getFirst().visibleAnnotations;
            var inject = annotations.getFirst();
            assertThat(inject.values).contains("method", List.of("Lnet/minecraft/world/item/ItemStack;getCount()I"), "id", "method_7947");
            var at = (AnnotationNode) ((List<?>) inject.values.get(inject.values.indexOf("at") + 1)).getFirst();
            assertThat(at.values).contains("target", "Lnet/minecraft/world/item/ItemStack;count:I", "args", List.of("field_7799"));
            assertThat(annotations.getLast().values).containsExactly("method", "method_7947", "read", "countAlias");
            assertThat(readClass(zip, "example/sub/B.class").methods.getFirst().visibleAnnotations.getFirst().values)
                .contains("method", List.of("getCount()I"));
            assertThat(zip.getInputStream(zip.getEntry("example/Unused.class")).readAllBytes())
                .containsExactly(entries.get("example/Unused.class"));
        }
        assertThat(readEntry(output, "mod.mixin.json")).isEqualTo(serverConfig);
        assertThat(readEntry(output, "unused-refmap.json")).isEqualTo(firstRefmap);
        JsonObject refmap = JsonParser.parseString(readEntry(output, "maps/one.json")).getAsJsonObject();
        var data = refmap.getAsJsonObject("data");
        assertThat(data.get("named:intermediary")).isEqualTo(refmap.get("mappings"));
        assertThat(data.getAsJsonObject("named:official").getAsJsonObject("example/sub/A").get("read").getAsString()).isEqualTo("a");
        assertThat(refmap.getAsJsonObject("mappings").getAsJsonObject("example/sub/A").get("method_7947").getAsString())
            .isEqualTo("getCount()I");
        assertThat(refmap.get("note").getAsString()).isEqualTo("method_7947");
    }

    @Test
    void testJarWithoutMixinsPassesThrough(@TempDir Path tempDir) throws IOException {
        Path jar = createJar(tempDir.resolve("plain.jar"), Map.of("fabric.mod.json", "{}".getBytes(StandardCharsets.UTF_8)));
        Path output = tempDir.resolve("out.jar");

        new MixinRemapProcessor().apply(jar, output, INDEX);

        assertThat(readEntry(output, "fabric.mod.json")).isEqualTo("{}");
    }

    @Test
    void auditFindsTheTargetOfASingularConfigWithADottedMixinName(@TempDir Path tempDir) throws Exception {
        String config = "{\"package\":\"example\",\"mixins\":[\"sub.A\"]}";
        Path jar = createJar(tempDir.resolve("standalone.jar"), Map.of(
            "mod.mixin.json", config.getBytes(StandardCharsets.UTF_8), "example/sub/A.class", mixinClass("example/sub/A")));
        Path output = new MixinRemapProcessor().apply(jar, tempDir.resolve("out.jar"), INDEX);
        String target = "net/minecraft/world/item/ItemStack";
        assertThat(new MixinAudit(List.of()).audit(output))
            .containsExactly(new MixinAudit.MissingTarget("mod.mixin.json", "example/sub/A", target));
        Path game = createJar(tempDir.resolve("game.jar"), Map.of(target + ".class", mixinClass(target)));
        assertThat(new MixinAudit(List.of(game)).audit(output)).isEmpty();
    }

    private static ClassNode readClass(ZipFile zip, String name) throws IOException {
        try (InputStream in = zip.getInputStream(zip.getEntry(name))) {
            ClassNode node = new ClassNode();
            new ClassReader(in).accept(node, 0);
            return node;
        }
    }
}
