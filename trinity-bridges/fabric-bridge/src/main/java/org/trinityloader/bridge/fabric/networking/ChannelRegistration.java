package org.trinityloader.bridge.fabric.networking;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Immutable record of one Fabric channel registration.
 */
public record ChannelRegistration(
    String channelId,
    PayloadDirection direction,
    PayloadCodec<?> codec,
    Consumer<Object> clientToServerHandler,
    Consumer<Object> serverToClientHandler
) {
    public ChannelRegistration {
        Objects.requireNonNull(channelId, "channelId must not be null");
        Objects.requireNonNull(direction, "direction must not be null");
        Objects.requireNonNull(codec, "codec must not be null");
        if (clientToServerHandler == null && serverToClientHandler == null) {
            throw new IllegalArgumentException("At least one payload handler must be provided");
        }
    }

    public boolean hasClientToServerHandler() {
        return clientToServerHandler != null;
    }

    public boolean hasServerToClientHandler() {
        return serverToClientHandler != null;
    }
}
