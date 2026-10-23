package org.trinityloader.bridge.fabric.networking;

/**
 * Sends encoded payloads to the active NeoForge connection. The concrete
 * implementation is supplied by the runtime once network channels are attached.
 */
@FunctionalInterface
public interface PacketTransport {
    void send(String channelId, PayloadDirection direction, byte[] payload);
}
