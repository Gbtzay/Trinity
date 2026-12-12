package net.fabricmc.loader.api;

import java.util.Collection;

/**
 * Trinity shim of Fabric API's {@code MappingResolver} (real 0.16.x surface).
 * Mapping between intermediary and named (Mojmap) namespaces is backed by
 * Trinity's own tiny index; unknown namespaces pass values through unchanged.
 */
public interface MappingResolver {
    Collection<String> getNamespaces();

    String getCurrentRuntimeNamespace();

    /** Maps a dot-separated class name from {@code fromNamespace} to the runtime namespace. */
    String mapClassName(String fromNamespace, String className);

    String unmapClassName(String targetNamespace, String className);

    String mapFieldName(String namespace, String owner, String name, String descriptor);

    String mapMethodName(String namespace, String owner, String name, String descriptor);

    default String mapFieldName(String fromNamespace, String fieldName, String fieldDescriptor) {
        return mapFieldName(fromNamespace, "", fieldName, fieldDescriptor);
    }

    default String mapMethodName(String fromNamespace, String methodName, String methodDescriptor) {
        return mapMethodName(fromNamespace, "", methodName, methodDescriptor);
    }
}
