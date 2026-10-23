package org.trinityloader.bridge.fabric.networking;

/**
 * Sink for adapted payload registrations. The runtime implementation wraps
 * NeoForge's {@code PayloadRegistrar} and opens the matching play channels.
 */
@FunctionalInterface
public interface NeoForgePayloadRegistry {
    void register(NeoForgePayloadRegistration registration);
}
