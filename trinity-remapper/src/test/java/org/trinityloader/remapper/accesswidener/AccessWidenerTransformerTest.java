package org.trinityloader.remapper.accesswidener;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodNode;

import static org.assertj.core.api.Assertions.assertThat;

public class AccessWidenerTransformerTest {

    private static byte[] buildTargetClass() {
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        writer.visit(Opcodes.V21, Opcodes.ACC_SUPER | Opcodes.ACC_FINAL,
            "demo/Target", null, "java/lang/Object", null);
        writer.visitField(Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "count", "I", null, null).visitEnd();

        MethodVisitor method = writer.visitMethod(
            Opcodes.ACC_PRIVATE | Opcodes.ACC_FINAL, "secret", "()V", null, null);
        method.visitCode();
        method.visitInsn(Opcodes.RETURN);
        method.visitMaxs(0, 0);
        method.visitEnd();
        writer.visitEnd();
        return writer.toByteArray();
    }

    private static ClassNode read(byte[] bytes) {
        ClassNode node = new ClassNode();
        new ClassReader(bytes).accept(node, 0);
        return node;
    }

    @Test
    void testAppliesAccessAndFinalityChanges() {
        AccessWidener widener = AccessWidener.parse("""
            accessWidener v2 named
            accessible class demo/Target
            extendable class demo/Target
            accessible field demo/Target count I
            mutable field demo/Target count I
            accessible method demo/Target secret ()V
            """);
        AccessWidenerTransformer transformer = new AccessWidenerTransformer(widener);

        assertThat(transformer.appliesTo("demo/Target")).isTrue();

        ClassNode node = read(transformer.transform(buildTargetClass()));

        assertThat(node.access & Opcodes.ACC_PUBLIC).isNotZero();
        assertThat(node.access & Opcodes.ACC_FINAL).isZero();

        FieldNode field = node.fields.get(0);
        assertThat(field.access & Opcodes.ACC_PUBLIC).isNotZero();
        assertThat(field.access & Opcodes.ACC_FINAL).isZero();

        MethodNode method = node.methods.get(0);
        assertThat(method.access & Opcodes.ACC_PUBLIC).isNotZero();
    }

    @Test
    void testExtendableMethodBecomesProtectedWhenPrivate() {
        AccessWidener widener = AccessWidener.parse("""
            accessWidener v2 named
            extendable method demo/Target secret ()V
            """);
        AccessWidenerTransformer transformer = new AccessWidenerTransformer(widener);

        ClassNode node = read(transformer.transform(buildTargetClass()));

        MethodNode method = node.methods.get(0);
        assertThat(method.access & Opcodes.ACC_PRIVATE).isZero();
        assertThat(method.access & Opcodes.ACC_PROTECTED).isNotZero();
        assertThat(method.access & Opcodes.ACC_FINAL).isZero();
    }

    @Test
    void testUnmatchedClassReturnsOriginalBytes() {
        AccessWidener widener = AccessWidener.parse("""
            accessWidener v2 named
            accessible class demo/Other
            """);
        AccessWidenerTransformer transformer = new AccessWidenerTransformer(widener);
        byte[] original = buildTargetClass();

        assertThat(transformer.appliesTo("demo/Target")).isFalse();
        assertThat(transformer.transform(original)).isSameAs(original);
    }

    @Test
    void testUnmatchedMemberIsIgnored() {
        AccessWidener widener = AccessWidener.parse("""
            accessWidener v2 named
            accessible method demo/Target missing ()V
            """);
        AccessWidenerTransformer transformer = new AccessWidenerTransformer(widener);
        byte[] original = buildTargetClass();

        assertThat(transformer.transform(original)).isSameAs(original);
    }
}
