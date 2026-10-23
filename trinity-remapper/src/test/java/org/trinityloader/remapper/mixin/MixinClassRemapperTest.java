package org.trinityloader.remapper.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodInsnNode;

import static org.assertj.core.api.Assertions.assertThat;

public class MixinClassRemapperTest {
    private static final TinyMappingIndex INDEX = TinyMappingIndex.parse("""
        tiny\t2\t0\tintermediary\tnamed
        c\tnet/minecraft/class_1799\tnet/minecraft/world/item/ItemStack
        \tm\t()I\tmethod_7947\tgetCount
        \tf\tI\tfield_7799\tcount
        """);

    private static byte[] buildMixinClass() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_SUPER, "com/example/mod/mixin/ExampleMixin",
            null, "java/lang/Object", null);
        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        mixin.visit("targets", "net/minecraft/class_1799");
        mixin.visitEnd();

        org.objectweb.asm.FieldVisitor shadowField =
            writer.visitField(Opcodes.ACC_PRIVATE, "field_7799", "I", null, null);
        shadowField.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false).visitEnd();
        shadowField.visitEnd();

        org.objectweb.asm.MethodVisitor mv = writer.visitMethod(
            Opcodes.ACC_PUBLIC, "handler", "()V", null, null);
        AnnotationVisitor inject = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", false);
        inject.visit("method", "method_7947");
        inject.visitEnd();
        mv.visitCode();
        mv.visitVarInsn(Opcodes.ALOAD, 0);
        mv.visitFieldInsn(Opcodes.GETFIELD, "com/example/mod/mixin/ExampleMixin", "field_7799", "I");
        mv.visitInsn(Opcodes.POP);
        mv.visitInsn(Opcodes.RETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();

        org.objectweb.asm.MethodVisitor call = writer.visitMethod(
            Opcodes.ACC_PUBLIC, "callShadow", "()I", null, null);
        call.visitCode();
        call.visitVarInsn(Opcodes.ALOAD, 0);
        call.visitMethodInsn(Opcodes.INVOKEVIRTUAL,
            "net/minecraft/world/item/ItemStack", "method_7947", "()I", false);
        call.visitInsn(Opcodes.IRETURN);
        call.visitMaxs(1, 1);
        call.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }

    @Test
    void testRemapsMembersInstructionsAndAnnotationStrings() {
        MixinClassRemapper remapper = new MixinClassRemapper(INDEX);

        ClassNode node = new ClassNode();
        new ClassReader(remapper.remap(buildMixinClass())).accept(node, 0);

        // Shadow field renamed
        assertThat(node.fields.get(0).name).isEqualTo("count");

        // @Mixin targets string remapped
        assertThat(node.invisibleAnnotations.get(0).values).contains("targets",
            "net/minecraft/world/item/ItemStack");

        // Method + call-site names remapped
        assertThat(node.methods).extracting(m -> m.name)
            .containsExactlyInAnyOrder("handler", "callShadow");
        boolean callSiteRemapped = false;
        for (org.objectweb.asm.tree.MethodNode m : node.methods) {
            for (org.objectweb.asm.tree.AbstractInsnNode insn : m.instructions) {
                if (insn instanceof MethodInsnNode callSite
                    && callSite.name.equals("getCount")
                    && callSite.owner.equals("net/minecraft/world/item/ItemStack")) {
                    callSiteRemapped = true;
                }
            }
        }
        assertThat(callSiteRemapped).as("shadow call site remapped to getCount").isTrue();

        // @Inject method reference remapped
        assertThat(node.methods)
            .filteredOn(m -> m.name.equals("handler"))
            .singleElement()
            .satisfies(m -> assertThat(m.invisibleAnnotations.get(0).values)
                .contains("method", "getCount"));

        // Handler method's own instructions contain no intermediary refs
        assertThat(node.methods)
            .filteredOn(m -> m.name.equals("handler"))
            .singleElement()
            .satisfies(m -> assertThat(m.instructions)
                .noneMatch(insn -> insn instanceof MethodInsnNode call && call.name.startsWith("method_")));
    }

    @Test
    void testClassWithoutIntermediaryReferencesIsUnchanged() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_SUPER, "com/example/mod/Plain", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE, "plainField", "I", null, null).visitEnd();
        writer.visitEnd();
        byte[] original = writer.toByteArray();

        byte[] result = new MixinClassRemapper(INDEX).remap(original);

        assertThat(result).isSameAs(original);
    }

    @Test
    void testShadowAnnotationOnMethodIsRemapped() {
        ClassWriter writer = new ClassWriter(0);
        writer.visit(Opcodes.V21, Opcodes.ACC_SUPER, "com/example/mod/mixin/OtherMixin",
            null, "java/lang/Object", null);
        org.objectweb.asm.MethodVisitor mv = writer.visitMethod(
            Opcodes.ACC_PUBLIC, "method_7947", "()I", null, null);
        AnnotationVisitor shadow = mv.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false);
        shadow.visitEnd();
        mv.visitCode();
        mv.visitInsn(Opcodes.ICONST_0);
        mv.visitInsn(Opcodes.IRETURN);
        mv.visitMaxs(1, 1);
        mv.visitEnd();
        writer.visitEnd();

        ClassNode node = new ClassNode();
        new ClassReader(new MixinClassRemapper(INDEX).remap(writer.toByteArray())).accept(node, 0);

        assertThat(node.methods.get(0).name).isEqualTo("getCount");
    }
}
