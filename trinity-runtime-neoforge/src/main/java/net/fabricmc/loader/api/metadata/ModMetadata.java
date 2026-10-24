package net.fabricmc.loader.api.metadata;

import net.fabricmc.loader.api.Version;

/**
 * Trinity shim of Fabric API's {@code ModMetadata}. Covers the high-frequency
 * surface real mods use; custom values are not represented.
 */
public interface ModMetadata {
    String getId();

    String getName();

    Version getVersion();
}
