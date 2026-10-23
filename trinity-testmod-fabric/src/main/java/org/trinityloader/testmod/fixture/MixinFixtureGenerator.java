package org.trinityloader.testmod.fixture;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.MethodVisitor;
import org.objectweb.asm.Opcodes;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Build-time generator producing an <em>intermediary-named</em> mixin class,
 * standing in for a real Loom-compiled Fabric mod. The generated
 * {@code ItemStackMixin} targets {@code net/minecraft/class_1799} and injects
 * into {@code method_7947}; Trinity's remap pipeline must translate all of
 * these before the Mixin engine can apply it against Mojmap classes.
 *
 * <p>Constraints learned from the P2 probe:
 * <ul>
 *   <li>the class must be straight-line (no branches) since {@code ClassWriter(0)}
 *       does not emit StackMapTable frames required at class version 50+;</li>
 *   <li>the class version must stay within the host mixin environment's
 *       supported range (JAVA_16 = major 60);</li>
 *   <li>the mixin config must not declare a {@code compatibilityLevel} above
 *       the host environment maximum, otherwise the level state corrupts.</li>
 * </ul>
 */
public final class MixinFixtureGenerator {
    private static final String MIXIN_CLASS = "com/example/mod/mixin/ItemStackMixin";

    public static void main(String[] args) throws Exception {
        Path outDir = Path.of(args[0]);
        Path classFile = outDir.resolve(MIXIN_CLASS + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, buildItemStackMixin());
        System.out.println("[Fixture] Generated " + classFile);
    }

    private static byte[] buildItemStackMixin() {
        // COMPUTE_FRAMES: the handler has a branch; the merge points only
        // involve int/boolean states, so frame computation is self-contained.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V16, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
            MIXIN_CLASS, null, "java/lang/Object", null);
        writer.visitSource("ItemStackMixin.java", null);

        // @Mixin(class_1799.class) -- Type-based target; TinyRemapper remaps it.
        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, org.objectweb.asm.Type.getType("Lnet/minecraft/class_1799;"));
        value.visitEnd();
        mixin.visitEnd();

        // Shadow of ItemStack.count, written in intermediary form; proves the
        // member rename pass of MixinClassRemapper.
        FieldVisitor shadow = writer.visitField(Opcodes.ACC_PRIVATE, "field_7799", "I", null, null);
        shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", false).visitEnd();
        shadow.visitEnd();

        // @Unique one-shot log flag (private static; Mixin forbids non-private statics).
        FieldVisitor flag = writer.visitField(
            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, "trinity$fixture$logged", "Z", null, null);
        flag.visitAnnotation("Lorg/spongepowered/asm/mixin/Unique;", false).visitEnd();
        flag.visitEnd();

        // @Inject(method = { "method_7947" }, at = @At("HEAD")) -- string method
        // reference; proves the annotation remap pass of MixinClassRemapper.
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE,
            "trinity$fixture$onGetCount", "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V",
            null, null);
        AnnotationVisitor inject = handler.visitAnnotation("Lorg/spongepowered/asm/mixin/injection/Inject;", false);
        AnnotationVisitor methods = inject.visitArray("method");
        methods.visit(null, "method_7947");
        methods.visitEnd();
        AnnotationVisitor at = inject.visitAnnotation("at", "Lorg/spongepowered/asm/mixin/injection/At;");
        at.visit("value", "HEAD");
        at.visitEnd();
        inject.visitEnd();

        // Straight-line body: read the shadow field (resolved against
        // ItemStack.count at merge time) and return. No branches, so the class
        // is valid without StackMapTable frames.
        handler.visitCode();
        handler.visitVarInsn(Opcodes.ALOAD, 0);
        handler.visitFieldInsn(Opcodes.GETFIELD, MIXIN_CLASS, "field_7799", "I");
        handler.visitInsn(Opcodes.POP);
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(1, 2);
        handler.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }
}
