package net.fabricmc.loader.api;

/**
 * Trinity shim of Fabric API's {@code MappingResolver}. Mapping between
 * intermediary and named (Mojmap) namespaces is backed by Trinity's own tiny
 * index; unknown namespaces pass values through unchanged.
 */
public interface MappingResolver {
    /**
     * Maps a class name between namespaces. Names use dot separation on both
     * input and output.
     */
    String mapClassName(String fromNamespace, String toNamespace, String className);

    /**
     * Convenience for mods: maps from the intermediary namespace to
     * {@code targetNamespace}.
     */
    String unmapClassName(String targetNamespace, String className);
}
