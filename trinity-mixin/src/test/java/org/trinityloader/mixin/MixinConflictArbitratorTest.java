package org.trinityloader.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;
import org.trinityloader.mixin.arbitrator.MixinConflictArbitrator;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

public class MixinConflictArbitratorTest {
    @Test
    void testDetectAndDowngradeDangerousOverwrite() {
        MethodNode method = new MethodNode();
        method.name = "useWithoutItem";
        method.visibleAnnotations = new ArrayList<>();
        method.visibleAnnotations.add(new AnnotationNode("Lorg/spongepowered/asm/mixin/Overwrite;"));

        MixinConflictArbitrator arbitrator = new MixinConflictArbitrator();
        boolean modified = arbitrator.arbitrateMethod(method);

        assertThat(modified).isTrue();
        assertThat(method.visibleAnnotations)
            .noneMatch(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;"));
    }

    @Test
    void testSanitizeOverwriteStaticMethod() {
        MethodNode method = new MethodNode();
        method.name = "tick";
        method.visibleAnnotations = new ArrayList<>();
        method.visibleAnnotations.add(new AnnotationNode("Lorg/spongepowered/asm/mixin/Overwrite;"));

        boolean modified = MixinConflictArbitrator.sanitizeOverwrite(method);

        assertThat(modified).isTrue();
        assertThat(method.visibleAnnotations)
            .anyMatch(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/injection/Inject;"));
    }

    @Test
    void testNoAnnotationsReturnsFalse() {
        MethodNode method = new MethodNode();
        method.name = "normalMethod";

        MixinConflictArbitrator arbitrator = new MixinConflictArbitrator();
        boolean modified = arbitrator.arbitrateMethod(method);

        assertThat(modified).isFalse();
    }
}
