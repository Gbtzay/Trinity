package net.fabricmc.api;

/**
 * Standard entrypoint interface for Fabric mods.
 * Invoked during early game initialization on both client and server sides.
 */
@FunctionalInterface
public interface ModInitializer {
    void onInitialize();
}
