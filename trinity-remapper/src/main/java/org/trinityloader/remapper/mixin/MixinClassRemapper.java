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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
    /**
     * Per-mixin-class string-target remaps extracted from the mod's refmaps
     * (yarn -> intermediary for targets the pattern-based remapper cannot
     * see, e.g. synthetic yarn nested classes). Key: mixin class internal
     * name; inner map: original string -> replacement.
     */
    private Map<String, Map<String, String>> targetRemaps = Map.of();

    public MixinClassRemapper(TinyMappingIndex index) {
        this.index = Objects.requireNonNull(index, "index must not be null");
    }

    /** Installs refmap-derived target remaps (call before remapping classes). */
    public void setTargetRemaps(Map<String, Map<String, String>> targetRemaps) {
        this.targetRemaps = targetRemaps == null ? Map.of() : targetRemaps;
    }

    private String currentClassName;

    public byte[] remap(byte[] classBytes) {
        Objects.requireNonNull(classBytes, "classBytes must not be null");

        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        currentClassName = node.name;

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
            Object remapped = remapSingleValue(values.get(i));
            if (remapped != null) {
                values.set(i, remapped);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Remaps one annotation value. Returns the replacement, or {@code null}
     * when the value was unchanged.
     */
    private Object remapSingleValue(Object value) {
        if (value instanceof String string) {
            String mapped = index.remapString(string);
            if (!mapped.equals(string)) {
                return mapped;
            }
            // Fall back to the refmap: whole-class target strings in yarn form
            // (e.g. net.minecraft.server.world.ServerWorld$ServerEntityHandler)
            // carry no class_NNNN token and are invisible to the pattern-based
            // remapper.
            var perClass = targetRemaps.get(currentClassName);
            if (perClass != null) {
                String viaRefmap = perClass.get(string);
                if (viaRefmap != null && !viaRefmap.equals(string)) {
                    return viaRefmap.replace('/', '.').equals(string) ? viaRefmap : viaRefmap;
                }
            }
            return null;
        }
        if (value instanceof org.objectweb.asm.Type type) {
            // TinyRemapper leaves annotation Type values untouched; class
            // targets like @Mixin(class_1799.class) must be remapped here.
            String mapped = index.remapString(type.getDescriptor());
            return mapped.equals(type.getDescriptor())
                ? null
                : org.objectweb.asm.Type.getType(mapped);
        }
        if (value instanceof List<?> nested) {
            @SuppressWarnings("unchecked")
            List<Object> nestedList = (List<Object>) nested;
            List<Object> replacement = null;
            for (int j = 0; j < nestedList.size(); j++) {
                Object remapped = remapSingleValue(nestedList.get(j));
                if (remapped != null) {
                    if (replacement == null) {
                        replacement = new ArrayList<>(nestedList);
                    }
                    replacement.set(j, remapped);
                }
            }
            return replacement;
        }
        if (value instanceof AnnotationNode nestedAnnotation) {
            return remapAnnotationValues(nestedAnnotation)
                ? nestedAnnotation : null;
        }
        return null;
    }
}
