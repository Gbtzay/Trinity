package org.trinityloader.remapper.accesswidener;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldNode;
import org.objectweb.asm.tree.InnerClassNode;
import org.objectweb.asm.tree.MethodNode;

import java.util.List;
import java.util.Objects;

/**
 * Applies access widener rules to class bytecode with ASM.
 * The class namespace is expected to match the namespace of the widener.
 */
public final class AccessWidenerTransformer {
    private static final int VISIBILITY_MASK = Opcodes.ACC_PRIVATE | Opcodes.ACC_PROTECTED | Opcodes.ACC_PUBLIC;

    private final AccessWidener accessWidener;

    public AccessWidenerTransformer(AccessWidener accessWidener) {
        this.accessWidener = Objects.requireNonNull(accessWidener, "accessWidener must not be null");
    }

    public boolean appliesTo(String internalClassName) {
        return internalClassName != null && !accessWidener.entriesFor(internalClassName).isEmpty();
    }

    public byte[] transform(byte[] classBytes) {
        Objects.requireNonNull(classBytes, "classBytes must not be null");

        ClassNode node = new ClassNode();
        new ClassReader(classBytes).accept(node, 0);

        List<AccessWidenerEntry> entries = accessWidener.entriesFor(node.name);
        if (entries.isEmpty()) {
            return classBytes;
        }

        boolean changed = false;
        for (AccessWidenerEntry entry : entries) {
            switch (entry.targetType()) {
                case CLASS -> {
                    changed |= applyClassEntry(node, entry);
                    changed |= applyInnerClassEntry(node, node.name, entry);
                }
                case METHOD -> {
                    for (MethodNode method : node.methods) {
                        if (method.name.equals(entry.name()) && method.desc.equals(entry.descriptor())) {
                            changed |= applyMethodEntry(method, entry);
                        }
                    }
                }
                case FIELD -> {
                    for (FieldNode field : node.fields) {
                        if (field.name.equals(entry.name()) && field.desc.equals(entry.descriptor())) {
                            changed |= applyFieldEntry(field, entry);
                        }
                    }
                }
            }
        }

        if (!changed) {
            return classBytes;
        }

        ClassWriter writer = new ClassWriter(0);
        node.accept(writer);
        return writer.toByteArray();
    }

    private static boolean applyClassEntry(ClassNode node, AccessWidenerEntry entry) {
        int original = node.access;
        if (entry.operation().isAccessible()) {
            node.access = makePublic(node.access);
        } else if (entry.operation().isExtendable()) {
            node.access = makeExtendable(node.access);
        }
        return node.access != original;
    }

    private static boolean applyInnerClassEntry(ClassNode node, String owner, AccessWidenerEntry entry) {
        boolean changed = false;
        for (InnerClassNode inner : node.innerClasses) {
            if (!owner.equals(inner.name)) {
                continue;
            }
            int original = inner.access;
            if (entry.operation().isAccessible()) {
                inner.access = makePublic(inner.access);
            } else if (entry.operation().isExtendable()) {
                inner.access = makeExtendable(inner.access);
            }
            changed |= inner.access != original;
        }
        return changed;
    }

    private static boolean applyMethodEntry(MethodNode method, AccessWidenerEntry entry) {
        int original = method.access;
        if (entry.operation().isAccessible()) {
            method.access = makePublic(method.access);
        } else if (entry.operation().isExtendable()) {
            // Extendable methods become non-final and at least protected when previously private.
            method.access &= ~Opcodes.ACC_FINAL;
            if ((method.access & Opcodes.ACC_PRIVATE) != 0) {
                method.access = (method.access & ~Opcodes.ACC_PRIVATE) | Opcodes.ACC_PROTECTED;
            }
        }
        return method.access != original;
    }

    private static boolean applyFieldEntry(FieldNode field, AccessWidenerEntry entry) {
        int original = field.access;
        if (entry.operation().isAccessible()) {
            field.access = makePublic(field.access);
        } else if (entry.operation() == AccessWidenerEntry.Operation.MUTABLE) {
            field.access &= ~Opcodes.ACC_FINAL;
        }
        return field.access != original;
    }

    private static int makePublic(int access) {
        return (access & ~VISIBILITY_MASK) | Opcodes.ACC_PUBLIC;
    }

    private static int makeExtendable(int access) {
        int result = access & ~Opcodes.ACC_FINAL;
        if ((result & (Opcodes.ACC_PUBLIC | Opcodes.ACC_PROTECTED)) == 0) {
            result = (result & ~Opcodes.ACC_PRIVATE) | Opcodes.ACC_PROTECTED;
        }
        return result;
    }
}
