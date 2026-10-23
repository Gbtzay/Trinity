package org.trinityloader.bridge.fabric.networking;

import java.util.Objects;

/**
 * A payload type ready to be registered with NeoForge's payload registrar.
 * Both directions carry an optional dispatcher; a dispatcher is present only
 * when a Fabric-side handler exists for that side.
 */
public record NeoForgePayloadRegistration(
    String channelId,
    PayloadDirection direction,
    PayloadCodec<?> codec,
    PayloadDispatcher clientToServerDispatcher,
    PayloadDispatcher serverToClientDispatcher
) {
    public NeoForgePayloadRegistration {
        FabricNetworkingBridge.validateChannelId(channelId);
        Objects.requireNonNull(direction, "direction must not be null");
        Objects.requireNonNull(codec, "codec must not be null");
        if (clientToServerDispatcher == null && serverToClientDispatcher == null) {
            throw new IllegalArgumentException(
                "At least one payload dispatcher is required for " + channelId);
        }
    }

    public String namespace() {
        return channelId.substring(0, channelId.indexOf(':'));
    }

    public String path() {
        return channelId.substring(channelId.indexOf(':') + 1);
    }

    public boolean handlesClientToServer() {
        return clientToServerDispatcher != null;
    }

    public boolean handlesServerToClient() {
        return serverToClientDispatcher != null;
    }
}
