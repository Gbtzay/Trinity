package net.fabricmc.api;

/**
 * Dedicated client-side entrypoint interface for Fabric mods.
 */
@FunctionalInterface
public interface ClientModInitializer {
    void onInitializeClient();
}
