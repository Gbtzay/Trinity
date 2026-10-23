package org.trinityloader.remapper.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;

import static org.assertj.core.api.Assertions.assertThat;

public class MixinClassRemapperAnnotationTest {

    private static final TinyMappingIndex INDEX = TinyMappingIndex.parse("""
        tiny\t2\t0\tintermediary\tnamed
        c\tnet/minecraft/class_1799\tnet/minecraft/world/item/ItemStack
        \tm\t()I\tmethod_7947\tgetCount
        \tf\tI\tfield_7799\tcount
        """);

    /**
     * Mirrors the real fixture: Type-based @Mixin value, string-based @Inject,
     * shadow field. Reproduces the field-rename + annotation-remap passes.
     */
    private byte[] buildFixtureMixin() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V16, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
            "com/example/mod/mixin/ItemStackMixin", null, "java/lang/Object", null);
        writer.visitSource("ItemStackMixin.java", null);

        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", true);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, org.objectweb.asm.Type.getType("Lnet/minecraft/class_1799;"));
        value.visitEnd();
        mixin.visitEnd();

        writer.visitField(Opcodes.ACC_PRIVATE, "field_7799", "I", null, null)
            .visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();

        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE,
            "trinity$fixture$onGetCount",
            "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V", null, null);
        AnnotationVisitor inject = handler.visitAnnotation(
            "Lorg/spongepowered/asm/mixin/injection/Inject;", true);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "method_7947");
        methods.visitEnd();
        AnnotationVisitor at = inject.visitArray("at");
        AnnotationVisitor atEntry = at.visitAnnotation(null, "Lorg/spongepowered/asm/mixin/injection/At;");
        atEntry.visit("value", "HEAD");
        atEntry.visitEnd();
        at.visitEnd();
        inject.visitEnd();

        handler.visitCode();
        handler.visitVarInsn(Opcodes.ALOAD, 0);
        handler.visitFieldInsn(Opcodes.GETFIELD, "com/example/mod/mixin/ItemStackMixin", "field_7799", "I");
        handler.visitInsn(Opcodes.POP);
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(1, 2);
        handler.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    private ClassNode remapAndRead() {
        byte[] out = new MixinClassRemapper(INDEX).remap(buildFixtureMixin());
        ClassNode node = new ClassNode();
        new ClassReader(out).accept(node, 0);
        return node;
    }

    @Test
    void testClassLevelMixinAnnotationSurvives() {
        ClassNode node = remapAndRead();

        assertThat(node.visibleAnnotations).isNotNull();
        assertThat(node.visibleAnnotations)
            .anyMatch(a -> "Lorg/spongepowered/asm/mixin/Mixin;".equals(a.desc));
    }

    @Test
    void testMixinValueArrayKeepsTypeElement() {
        ClassNode node = remapAndRead();

        AnnotationNode mixin = node.visibleAnnotations.stream()
            .filter(a -> "Lorg/spongepowered/asm/mixin/Mixin;".equals(a.desc))
            .findFirst().orElseThrow();

        // values = ["value", List[Type remapped]]
        assertThat(mixin.values).contains("value");
        int valueIndex = mixin.values.indexOf("value");
        Object array = mixin.values.get(valueIndex + 1);
        assertThat(array).isInstanceOf(java.util.List.class);
        System.out.println("ARRAY ELEMENT CLASSES: " + ((java.util.List<?>) array).stream()
            .map(e -> e == null ? "null" : e.getClass().getName() + ":" + e).toList());
        assertThat((java.util.List<?>) array).anySatisfy(
            element -> assertThat(element.toString()).contains("net/minecraft/world/item/ItemStack"));
    }

    @Test
    void testInjectAnnotationSurvivesWithRemappedMethod() {
        ClassNode node = remapAndRead();

        MethodNode handler = node.methods.stream()
            .filter(m -> m.name.equals("trinity$fixture$onGetCount"))
            .findFirst().orElseThrow();

        assertThat(handler.visibleAnnotations).isNotNull();
        AnnotationNode inject = handler.visibleAnnotations.stream()
            .filter(a -> "Lorg/spongepowered/asm/mixin/injection/Inject;".equals(a.desc))
            .findFirst().orElseThrow();
        assertThat(inject.values).contains("method", java.util.List.of("getCount"));
    }

    private record MethodNodeHolder(MethodNode node) {}
}
