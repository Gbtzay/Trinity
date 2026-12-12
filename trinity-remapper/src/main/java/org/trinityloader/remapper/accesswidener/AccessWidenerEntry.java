package org.trinityloader.remapper.accesswidener;

import java.util.Objects;

/**
 * A single access widener instruction, e.g.
 * {@code accessible method net/minecraft/Foo bar (I)V}.
 */
public record AccessWidenerEntry(
    Operation operation,
    TargetType targetType,
    String owner,
    String name,
    String descriptor
) {
    public enum Operation {
        ACCESSIBLE,
        EXTENDABLE,
        MUTABLE,
        TRANSITIVE_ACCESSIBLE,
        TRANSITIVE_EXTENDABLE,
        TRANSITIVE_MUTABLE;

        public boolean isAccessible() {
            return this == ACCESSIBLE || this == TRANSITIVE_ACCESSIBLE;
        }

        public boolean isExtendable() {
            return this == EXTENDABLE || this == TRANSITIVE_EXTENDABLE;
        }

        public boolean isMutable() {
            return this == MUTABLE || this == TRANSITIVE_MUTABLE;
        }

        public boolean isTransitive() {
            return this == TRANSITIVE_ACCESSIBLE
                || this == TRANSITIVE_EXTENDABLE
                || this == TRANSITIVE_MUTABLE;
        }
    }

    public enum TargetType {
        CLASS,
        METHOD,
        FIELD
    }

    public AccessWidenerEntry {
        Objects.requireNonNull(operation, "operation must not be null");
        Objects.requireNonNull(targetType, "targetType must not be null");
        owner = normalizeInternalName(owner);

        if (targetType == TargetType.CLASS) {
            if (name != null || descriptor != null) {
                throw new IllegalArgumentException("Class entries must not declare a name or descriptor");
            }
        } else {
            if (name == null || name.isBlank()) {
                throw new IllegalArgumentException(targetType + " entries require a member name");
            }
            if (descriptor == null || descriptor.isBlank()) {
                throw new IllegalArgumentException(targetType + " entries require a descriptor");
            }
            if (targetType == TargetType.METHOD && !descriptor.startsWith("(")) {
                throw new IllegalArgumentException("Method descriptor must start with '(': " + descriptor);
            }
            if (targetType == TargetType.FIELD && descriptor.startsWith("(")) {
                throw new IllegalArgumentException("Field descriptor must not start with '(': " + descriptor);
            }
        }

        if (targetType == TargetType.FIELD && operation.isExtendable()) {
            throw new IllegalArgumentException("Fields do not support extendable operations");
        }
        if (targetType != TargetType.FIELD && operation.isMutable()) {
            throw new IllegalArgumentException("Only fields support mutable operations");
        }
    }

    static String normalizeInternalName(String value) {
        Objects.requireNonNull(value, "owner must not be null");
        String normalized = value.trim().replace('.', '/');
        if (normalized.startsWith("L") && normalized.endsWith(";") && normalized.length() > 2) {
            normalized = normalized.substring(1, normalized.length() - 1);
        }
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("owner must not be blank");
        }
        return normalized;
    }
}
