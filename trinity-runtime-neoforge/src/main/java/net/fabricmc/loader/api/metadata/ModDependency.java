package net.fabricmc.loader.api.metadata;

import java.util.Collection;

/**
 * Trinity shim of Fabric API's {@code ModDependency}.
 */
public interface ModDependency {
    Kind kind();

    String modId();

    Collection<String> versionRanges();

    /** Whether the dependency must be present. */
    default boolean isRequired() {
        return kind() == Kind.DEPENDS;
    }

    /** Human-readable reason phrase (mostly used for breaks/conflicts). */
    default String getReason() {
        return "";
    }

    enum Kind {
        DEPENDS,
        RECOMMENDS,
        SUGGESTS,
        BREAKS,
        CONFLICTS
    }
}
