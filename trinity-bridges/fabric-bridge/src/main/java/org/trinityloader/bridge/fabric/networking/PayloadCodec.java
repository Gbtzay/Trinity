package org.trinityloader.bridge.fabric.networking;

/**
 * Encodes and decodes a payload for one channel. Implementations usually wrap
 * Minecraft's {@code StreamCodec}, but the bridge itself stays transport-agnostic.
 */
public interface PayloadCodec<T> {
    byte[] encode(T payload);

    T decode(byte[] data);
}
