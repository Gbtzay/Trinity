package org.trinityloader.bridge.fabric.networking;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import java.util.regex.Pattern;

/**
 * Bridges Fabric's custom payload channels onto NeoForge's payload handler
 * registry. Channels are registered once, then encoded payloads can be sent in
 * either direction and incoming bytes are decoded and dispatched to the
 * registered handler.
 */
public final class FabricNetworkingBridge {
    /** Matches vanilla's resource-location grammar: {@code namespace:path}. */
    private static final Pattern CHANNEL_PATTERN =
        Pattern.compile("^[a-z0-9_.-]+:[a-z0-9/._-]+$");

    public static final int MAX_CHANNEL_LENGTH = 128;
    /** Vanilla rejects payloads larger than 1 MiB. */
    public static final int MAX_PAYLOAD_SIZE = 1_048_576;

    private final PacketTransport transport;
    private final Map<String, ChannelRegistration> registrations = new ConcurrentHashMap<>();

    public FabricNetworkingBridge(PacketTransport transport) {
        this.transport = Objects.requireNonNull(transport, "transport must not be null");
    }

    public <T> void register(
        String channelId,
        PayloadDirection direction,
        PayloadCodec<T> codec,
        Consumer<T> clientToServerHandler,
        Consumer<T> serverToClientHandler
    ) {
        validateChannelId(channelId);
        Objects.requireNonNull(direction, "direction must not be null");
        Objects.requireNonNull(codec, "codec must not be null");
        if (clientToServerHandler == null && serverToClientHandler == null) {
            throw new IllegalArgumentException("At least one payload handler must be provided for " + channelId);
        }

        @SuppressWarnings("unchecked")
        Consumer<Object> c2s = (Consumer<Object>) clientToServerHandler;
        @SuppressWarnings("unchecked")
        Consumer<Object> s2c = (Consumer<Object>) serverToClientHandler;

        ChannelRegistration registration =
            new ChannelRegistration(channelId, direction, codec, c2s, s2c);
        ChannelRegistration existing = registrations.putIfAbsent(channelId, registration);
        if (existing != null) {
            throw new IllegalStateException("Channel already registered: " + channelId);
        }
    }

    public <T> void sendToServer(String channelId, T payload) {
        send(channelId, PayloadDirection.C2S, payload);
    }

    public <T> void sendToClient(String channelId, T payload) {
        send(channelId, PayloadDirection.S2C, payload);
    }

    public void receiveFromClient(String channelId, byte[] data) {
        dispatch(channelId, PayloadDirection.C2S, data);
    }

    public void receiveFromServer(String channelId, byte[] data) {
        dispatch(channelId, PayloadDirection.S2C, data);
    }

    public ChannelRegistration getRegistration(String channelId) {
        return registrations.get(channelId);
    }

    public Collection<ChannelRegistration> registrations() {
        return List.copyOf(registrations.values());
    }

    public int size() {
        return registrations.size();
    }

    public void clear() {
        registrations.clear();
    }

    /**
     * Forwards every registration to NeoForge's native payload registry so the
     * game opens the matching channels.
     */
    public void drainTo(NeoForgePayloadRegistrar registrar) {
        Objects.requireNonNull(registrar, "registrar must not be null");
        for (ChannelRegistration registration : registrations.values()) {
            registrar.register(registration.channelId(), registration.direction(), registration.codec());
        }
    }

    private <T> void send(String channelId, PayloadDirection direction, T payload) {
        ChannelRegistration registration = requireRegistration(channelId);
        if (!registration.direction().allows(direction)) {
            throw new IllegalStateException(
                "Channel " + channelId + " does not allow " + direction + " payloads");
        }
        Objects.requireNonNull(payload, "payload must not be null");

        byte[] encoded;
        try {
            encoded = encode(registration.codec(), payload);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Failed to encode payload on channel " + channelId, e);
        }
        if (encoded == null) {
            throw new IllegalStateException("Codec returned null for channel " + channelId);
        }
        if (encoded.length > MAX_PAYLOAD_SIZE) {
            throw new IllegalArgumentException(
                "Payload on " + channelId + " exceeds " + MAX_PAYLOAD_SIZE + " bytes: " + encoded.length);
        }
        transport.send(channelId, direction, encoded);
    }

    private void dispatch(String channelId, PayloadDirection direction, byte[] data) {
        ChannelRegistration registration = requireRegistration(channelId);
        if (!registration.direction().allows(direction)) {
            throw new IllegalStateException(
                "Channel " + channelId + " does not accept " + direction + " payloads");
        }
        Objects.requireNonNull(data, "data must not be null");
        if (data.length > MAX_PAYLOAD_SIZE) {
            throw new IllegalArgumentException(
                "Payload on " + channelId + " exceeds " + MAX_PAYLOAD_SIZE + " bytes: " + data.length);
        }

        Consumer<Object> handler = direction == PayloadDirection.C2S
            ? registration.clientToServerHandler()
            : registration.serverToClientHandler();
        if (handler == null) {
            return;
        }

        Object payload;
        try {
            payload = decode(registration.codec(), data);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Failed to decode payload on channel " + channelId, e);
        }
        handler.accept(payload);
    }

    private ChannelRegistration requireRegistration(String channelId) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        ChannelRegistration registration = registrations.get(channelId);
        if (registration == null) {
            throw new IllegalArgumentException("Unknown channel: " + channelId);
        }
        return registration;
    }

    @SuppressWarnings("unchecked")
    private static <T> byte[] encode(PayloadCodec<?> codec, Object payload) {
        return ((PayloadCodec<T>) codec).encode((T) payload);
    }

    @SuppressWarnings("unchecked")
    private static <T> T decode(PayloadCodec<?> codec, byte[] data) {
        return ((PayloadCodec<T>) codec).decode(data);
    }

    public static void validateChannelId(String channelId) {
        Objects.requireNonNull(channelId, "channelId must not be null");
        if (channelId.length() > MAX_CHANNEL_LENGTH) {
            throw new IllegalArgumentException(
                "Channel id exceeds " + MAX_CHANNEL_LENGTH + " characters: " + channelId);
        }
        if (!CHANNEL_PATTERN.matcher(channelId).matches()) {
            throw new IllegalArgumentException(
                "Invalid channel id (expected lowercase namespace:path): " + channelId);
        }
        if (channelId.startsWith("minecraft:")) {
            throw new IllegalArgumentException("The minecraft namespace is reserved: " + channelId);
        }
    }
}
