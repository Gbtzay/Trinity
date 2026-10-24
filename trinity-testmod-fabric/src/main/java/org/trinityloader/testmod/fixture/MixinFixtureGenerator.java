package org.trinityloader.testmod.fixture;

import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.FieldVisitor;
import org.objectweb.asm.Label;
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
 * <p>Constraints learned during the P2/P3 probes:
 * <ul>
 *   <li>retention differs per annotation in the Fabric fork: @Mixin is CLASS
 *       (read via Annotations.getInvisible, pass visible=false) while
 *       @Inject/@Shadow/@Unique are RUNTIME (read via getSingleVisible, pass
 *       visible=true);</li>
 *   <li>class annotations must be visited before any member;</li>
 *   <li>the handler may branch, so use {@code ClassWriter.COMPUTE_FRAMES};</li>
 *   <li>the class version must stay within the host mixin environment's range
 *       (JAVA_16 = major 60);</li>
 *   <li>the mixin config must not declare a {@code compatibilityLevel} above
 *       the host environment maximum;</li>
 *   <li>handler names must be unique across mods (plain {@code trinity$...}
 *       collided with the control mixin during the probe).</li>
 * </ul>
 */
public final class MixinFixtureGenerator {
    private static final String MIXIN_CLASS = "com/example/mod/mixin/ItemStackMixin";
    private static final String LOGGER_FIELD = "trinity$fixture$logged";

    public static void main(String[] args) throws Exception {
        Path outDir = Path.of(args[0]);
        Path classFile = outDir.resolve(MIXIN_CLASS + ".class");
        Files.createDirectories(classFile.getParent());
        Files.write(classFile, buildItemStackMixin());
        System.out.println("[Fixture] Generated " + classFile);
    }

    private static byte[] buildItemStackMixin() {
        // COMPUTE_FRAMES: the handler branches; merge points involve only
        // int/boolean states so frame computation is self-contained.
        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_FRAMES);
        writer.visit(Opcodes.V17, Opcodes.ACC_PUBLIC | Opcodes.ACC_SUPER,
            MIXIN_CLASS, null, "java/lang/Object", null);
        writer.visitSource("ItemStackMixin.java", null);

        // @Mixin(class_1799.class) -- Type-based target; MixinClassRemapper
        // remaps annotation Type values (TinyRemapper leaves them untouched).
        AnnotationVisitor mixin = writer.visitAnnotation("Lorg/spongepowered/asm/mixin/Mixin;", false);  // CLASS retention
        AnnotationVisitor value = mixin.visitArray("value");
        value.visit(null, org.objectweb.asm.Type.getType("Lnet/minecraft/class_1799;"));
        value.visitEnd();
        mixin.visitEnd();

        // Shadow of the real ItemStack.CODEC (field_24671), a genuine 1.21.1
        // intermediary field. The previously used field_7799/count pair was a
        // stale mapping - count became a data component in 1.20.5+.
        FieldVisitor shadow = writer.visitField(
            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC | Opcodes.ACC_FINAL,
            "field_24671", "Lcom/mojang/serialization/Codec;", null, null);
        shadow.visitAnnotation("Lorg/spongepowered/asm/mixin/Shadow;", true).visitEnd();
        shadow.visitEnd();

        // @Unique one-shot log flag (private static; Mixin forbids non-private statics).
        FieldVisitor flag = writer.visitField(
            Opcodes.ACC_PRIVATE | Opcodes.ACC_STATIC, LOGGER_FIELD, "Z", null, null);
        flag.visitAnnotation("Lorg/spongepowered/asm/mixin/Unique;", true).visitEnd();
        flag.visitEnd();

        // @Inject(method = { "method_7947" }, at = { @At("HEAD") })
        MethodVisitor handler = writer.visitMethod(Opcodes.ACC_PRIVATE,
            "trinity$fixture$onGetCount",
            "(Lorg/spongepowered/asm/mixin/injection/callback/CallbackInfoReturnable;)V", null, null);
        AnnotationVisitor inject = handler.visitAnnotation(
            "Lorg/spongepowered/asm/mixin/injection/Inject;", true);  // RUNTIME retention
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
        // One-shot slf4j marker: lands in logs/latest.log for the smoke test.
        Label done = new Label();
        handler.visitFieldInsn(Opcodes.GETSTATIC, MIXIN_CLASS, LOGGER_FIELD, "Z");
        handler.visitJumpInsn(Opcodes.IFNE, done);
        handler.visitInsn(Opcodes.ICONST_1);
        handler.visitFieldInsn(Opcodes.PUTSTATIC, MIXIN_CLASS, LOGGER_FIELD, "Z");
        handler.visitLdcInsn("TrinityMixinFixture");
        handler.visitMethodInsn(Opcodes.INVOKESTATIC, "org/slf4j/LoggerFactory", "getLogger",
            "(Ljava/lang/String;)Lorg/slf4j/Logger;", false);
        handler.visitLdcInsn("[TrinityMixin] ItemStackMixin injected into getCount (Trinity remap pipeline OK)");
        handler.visitMethodInsn(Opcodes.INVOKEINTERFACE, "org/slf4j/Logger", "info",
            "(Ljava/lang/String;)V", true);
        handler.visitLabel(done);
        // Touch the shadow field: proves the merge resolved it against ItemStack.CODEC.
        handler.visitFieldInsn(Opcodes.GETSTATIC, MIXIN_CLASS, "field_24671", "Lcom/mojang/serialization/Codec;");
        handler.visitInsn(Opcodes.POP);
        handler.visitInsn(Opcodes.RETURN);
        handler.visitMaxs(0, 0);
        handler.visitEnd();

        writer.visitEnd();
        return writer.toByteArray();
    }
}
