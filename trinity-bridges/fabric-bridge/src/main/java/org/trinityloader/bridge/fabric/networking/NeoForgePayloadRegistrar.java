package org.trinityloader.bridge.fabric.networking;

/**
 * Adapter target for NeoForge's {@code RegisterPayloadHandlersEvent}: every
 * Fabric channel registration is forwarded to the native payload registry.
 */
@FunctionalInterface
public interface NeoForgePayloadRegistrar {
    void register(String channelId, PayloadDirection direction, PayloadCodec<?> codec);
}
