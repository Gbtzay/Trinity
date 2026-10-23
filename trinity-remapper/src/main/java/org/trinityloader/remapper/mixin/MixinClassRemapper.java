package org.trinityloader.remapper.mixin;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.AbstractInsnNode;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;
import java.util.Objects;

/**
 * Rewrites the parts of a mixin class that TinyRemapper cannot see:
 * Intermediary member names (shadow fields/methods and their call sites) and
 * string annotation values ({@code @Mixin(targets=...)}, {@code @At(target=...)},
 * injection method references). Class references in signatures and typed
 * annotation values are already handled by the remap stage.
 */
public final class MixinClassRemapper {
    private final TinyMappingIndex index;

    public MixinClassRemapper(TinyMappingIndex index) {
        this.index = Objects.requireNonNull(index, "index must not be null");
    }

    public byte[] remap(byte[] classBytes) {
        Objects.requireNonNull(classBytes, "classBytes must not be null");

        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);

        boolean changed = false;

        for (MethodNode method : node.methods) {
            String mapped = index.remapMethodName(method.name);
            if (mapped != null) {
                method.name = mapped;
                changed = true;
            }
        }
        for (FieldNode field : node.fields) {
            String mapped = index.remapFieldName(field.name);
            if (mapped != null) {
                field.name = mapped;
                changed = true;
            }
        }

        for (MethodNode method : node.methods) {
            for (AbstractInsnNode insn : method.instructions) {
                if (insn instanceof MethodInsnNode methodInsn) {
                    String mapped = index.remapMethodName(methodInsn.name);
                    if (mapped != null) {
                        methodInsn.name = mapped;
                        changed = true;
                    }
                } else if (insn instanceof FieldInsnNode fieldInsn) {
                    String mapped = index.remapFieldName(fieldInsn.name);
                    if (mapped != null) {
                        fieldInsn.name = mapped;
                        changed = true;
                    }
                }
            }
        }

        changed |= remapAnnotationList(node.visibleAnnotations);
        changed |= remapAnnotationList(node.invisibleAnnotations);
        for (MethodNode method : node.methods) {
            changed |= remapAnnotationList(method.visibleAnnotations);
            changed |= remapAnnotationList(method.invisibleAnnotations);
        }
        for (FieldNode field : node.fields) {
            changed |= remapAnnotationList(field.visibleAnnotations);
            changed |= remapAnnotationList(field.invisibleAnnotations);
        }

        if (!changed) {
            return classBytes;
        }

        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private boolean remapAnnotationList(List<AnnotationNode> annotations) {
        if (annotations == null || annotations.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (AnnotationNode annotation : annotations) {
            changed |= remapAnnotationValues(annotation);
        }
        return changed;
    }

    private boolean remapAnnotationValues(AnnotationNode annotation) {
        if (annotation == null || annotation.values == null) {
            return false;
        }
        boolean changed = false;
        List<Object> values = annotation.values;
        for (int i = 0; i < values.size(); i++) {
            Object value = values.get(i);
            if (value instanceof String string) {
                String mapped = index.remapString(string);
                if (!mapped.equals(string)) {
                    values.set(i, mapped);
                    changed = true;
                }
            } else if (value instanceof List<?> nested) {
                @SuppressWarnings("unchecked")
                List<Object> nestedList = (List<Object>) nested;
                for (int j = 0; j < nestedList.size(); j++) {
                    Object item = nestedList.get(j);
                    if (item instanceof String string) {
                        String mapped = index.remapString(string);
                        if (!mapped.equals(string)) {
                            nestedList.set(j, mapped);
                            changed = true;
                        }
                    }
                }
            } else if (value instanceof AnnotationNode nestedAnnotation) {
                changed |= remapAnnotationValues(nestedAnnotation);
            }
        }
        return changed;
    }
}
