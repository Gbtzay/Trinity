package org.trinityloader.mixin.arbitrator;

import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;

public class MixinConflictArbitrator {
    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    public boolean arbitrateMethod(MethodNode method) {
        return sanitizeOverwrite(method);
    }

    public static boolean sanitizeOverwrite(MethodNode method) {
        if (method == null || method.visibleAnnotations == null) {
            return false;
        }
        boolean replaced = false;
        for (int i = 0; i < method.visibleAnnotations.size(); i++) {
            AnnotationNode node = method.visibleAnnotations.get(i);
            if (node != null && OVERWRITE_DESC.equals(node.desc)) {
                // 动态将硬性 Overwrite 替换为安全的 Inject 声明节点
                AnnotationNode injectNode = new AnnotationNode(INJECT_DESC);
                injectNode.values = List.of("cancellable", true);
                method.visibleAnnotations.set(i, injectNode);
                replaced = true;
            }
        }
        return replaced;
    }
}
