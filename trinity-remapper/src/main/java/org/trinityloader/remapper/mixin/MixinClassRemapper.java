package org.trinityloader.remapper.mixin;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Type;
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
    private static final String MIXIN = "Lorg/spongepowered/asm/mixin/";
    private static final String INJECTION = MIXIN + "injection/";
    private final TinyMappingIndex index;
    private Map<String, Map<String, String>> targetRemaps = Map.of();

    public MixinClassRemapper(TinyMappingIndex index) {
        this.index = Objects.requireNonNull(index, "index must not be null");
    }

    /** Installs the original selector keys and their targets, indexed by mixin internal name. */
    public void setTargetRemaps(Map<String, Map<String, String>> targetRemaps) {
        this.targetRemaps = targetRemaps == null ? Map.of() : targetRemaps;
    }

    public byte[] remap(byte[] classBytes) {
        Objects.requireNonNull(classBytes, "classBytes must not be null");

        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);
        Map<String, String> selectors = targetRemaps.getOrDefault(node.name, Map.of());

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

        changed |= remapAnnotationList(node.visibleAnnotations, selectors);
        changed |= remapAnnotationList(node.invisibleAnnotations, selectors);
        for (MethodNode method : node.methods) {
            changed |= remapAnnotationList(method.visibleAnnotations, selectors);
            changed |= remapAnnotationList(method.invisibleAnnotations, selectors);
        }
        for (FieldNode field : node.fields) {
            changed |= remapAnnotationList(field.visibleAnnotations, selectors);
            changed |= remapAnnotationList(field.invisibleAnnotations, selectors);
        }

        if (!changed) {
            return classBytes;
        }

        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private boolean remapAnnotationList(List<AnnotationNode> annotations, Map<String, String> selectors) {
        if (annotations == null || annotations.isEmpty()) {
            return false;
        }
        boolean changed = false;
        for (AnnotationNode annotation : annotations) {
            changed |= remapAnnotationValues(annotation, selectors, true);
        }
        return changed;
    }

    private boolean remapAnnotationValues(AnnotationNode annotation, Map<String, String> selectors, boolean enabled) {
        if (annotation == null || annotation.values == null) {
            return false;
        }
        boolean changed = false;
        List<Object> values = annotation.values;
        for (int i = 0; i < values.size(); i += 2) {
            if ("remap".equals(values.get(i)) && values.get(i + 1) instanceof Boolean remap) {
                enabled = remap;
            }
        }
        for (int i = 0; i < values.size(); i += 2) {
            String key = (String) values.get(i);
            Object remapped = remapSingleValue(values.get(i + 1), annotation.desc, key, selectors, enabled);
            if (remapped != null) {
                values.set(i + 1, remapped);
                changed = true;
            }
        }
        return changed;
    }

    /**
     * Remaps one annotation value. Returns the replacement, or {@code null}
     * when the value was unchanged.
     */
    private Object remapSingleValue(Object value, String annotation, String key, Map<String, String> selectors, boolean enabled) {
        if (value instanceof String string) {
            return enabled ? remapSelector(annotation, key, string, selectors) : null;
        }
        if (value instanceof Type type) {
            String mapped = index.remapString(type.getDescriptor());
            return mapped.equals(type.getDescriptor()) ? null : Type.getType(mapped);
        }
        if (value instanceof List<?> nested) {
            @SuppressWarnings("unchecked")
            List<Object> nestedList = (List<Object>) nested;
            List<Object> replacement = null;
            for (int j = 0; j < nestedList.size(); j++) {
                Object remapped = remapSingleValue(nestedList.get(j), annotation, key, selectors, enabled);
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
            return remapAnnotationValues(nestedAnnotation, selectors, enabled)
                ? nestedAnnotation : null;
        }
        return null;
    }

    private String remapSelector(String annotation, String key, String source, Map<String, String> selectors) {
        String mapped;
        if (annotation.equals(MIXIN + "Mixin;") && key.equals("targets")) {
            String lookup = selectors.get(source);
            if (lookup == null) {
                String alternate = source.contains("/") ? source.replace('/', '.') : source.replace('.', '/');
                lookup = selectors.getOrDefault(alternate, source);
            }
            mapped = index.remapString(lookup);
            mapped = source.contains(".") ? mapped.replace('/', '.') : mapped.replace('.', '/');
        } else if ((key.equals("method") && (annotation.startsWith(INJECTION)
                || annotation.startsWith("Lcom/llamalad7/mixinextras/injector/")))
                || (annotation.equals(INJECTION + "At;") && key.equals("target"))) {
            mapped = index.remapString(selectors.getOrDefault(source, source));
        } else if ((key.equals("value") && (annotation.equals(MIXIN + "gen/Accessor;")
                || annotation.equals(MIXIN + "gen/Invoker;") || annotation.equals(INJECTION + "Desc;")))
                || (annotation.equals(MIXIN + "Shadow;") && key.equals("aliases"))) {
            // Accessors and aliases take member names. The refmap can qualify that name with an owner and descriptor.
            mapped = TinyMappingIndex.memberName(index.remapString(selectors.getOrDefault(source, source)));
        } else {
            return null;
        }
        // With a live refmap Mixin looks up the baked string once more. Preserve
        // the source key if the replacement itself is a different lookup key.
        return mapped.equals(source) || selectors.containsKey(mapped) ? null : mapped;
    }
}
