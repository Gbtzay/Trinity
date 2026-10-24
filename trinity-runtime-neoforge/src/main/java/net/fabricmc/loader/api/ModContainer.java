package net.fabricmc.loader.api;

import java.nio.file.Path;

import net.fabricmc.loader.api.metadata.ModMetadata;

/**
 * Trinity shim of Fabric API's {@code ModContainer}.
 */
public interface ModContainer {
    ModMetadata getMetadata();

    /** The directory (or jar root) the mod was loaded from. */
    Path getRootPath();
}
