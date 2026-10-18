package net.fabricmc.api;

/**
 * Dedicated server-side entrypoint interface for Fabric mods.
 */
@FunctionalInterface
public interface DedicatedServerModInitializer {
    void onInitializeServer();
}
