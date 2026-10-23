package org.trinityloader.bridge.fabric.networking;

/**
 * Invoked by the NeoForge payload handler when a packet arrives. The dispatcher
 * decodes the raw bytes and forwards them to the Fabric-side listener.
 */
@FunctionalInterface
public interface PayloadDispatcher {
    void dispatch(byte[] payload);
}
