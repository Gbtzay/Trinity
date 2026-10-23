package net.fabricmc.fabric.api.networking.v1;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import org.trinityloader.runtime.neoforge.bridge.TrinityNetworkingRuntime;

/**
 * Trinity shim of Fabric API's server-side networking (Mojang mappings).
 * Receivers live here; the runtime bridge channel routes inbound
 * {@code trinity:bridge} payloads to them after decoding with the codec that
 * {@link PayloadTypeRegistry} captured.
 */
public final class ServerPlayNetworking {
    private ServerPlayNetworking() {}

    /** Receive context: the server player who sent the payload. */
    public record Context(ServerPlayer player) {}

    /** Handler mirroring Fabric API's {@code PlayPayloadHandler}. */
    public interface PlayPayloadHandler<T> {
        void receive(T payload, Context context);
    }

    private record Inbound(
        StreamCodec<FriendlyByteBuf, CustomPacketPayload> codec,
        PlayPayloadHandler<CustomPacketPayload> handler
    ) {}

    private static final Map<String, Inbound> RECEIVERS = new ConcurrentHashMap<>();

    public static <T extends CustomPacketPayload> void registerGlobalReceiver(
        CustomPacketPayload.Type<T> type,
        StreamCodec<? super FriendlyByteBuf, T> codec,
        PlayPayloadHandler<T> handler
    ) {
        @SuppressWarnings("unchecked")
        StreamCodec<FriendlyByteBuf, CustomPacketPayload> typedCodec =
            (StreamCodec<FriendlyByteBuf, CustomPacketPayload>) codec;
        PlayPayloadHandler<CustomPacketPayload> typedHandler =
            (payload, context) -> handler.receive(castPayload(payload), context);
        Inbound inbound = new Inbound(typedCodec, typedHandler);
        if (RECEIVERS.put(type.id().toString(), inbound) != null) {
            throw new IllegalStateException("Receiver already registered for " + type.id());
        }
    }

    /** Sends a Fabric payload to one player through Trinity's bridge channel. */
    public static void send(ServerPlayer player, CustomPacketPayload payload) {
        PayloadTypeRegistry.Registration registration =
            PayloadTypeRegistry.findS2C(payload.type().id());
        if (registration == null) {
            throw new IllegalStateException(
                "Payload not registered via PayloadTypeRegistry.playS2C(): " + payload.type().id());
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ((StreamCodec<FriendlyByteBuf, CustomPacketPayload>) registration.codec()).encode(buf, payload);
        net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(
            player, TrinityNetworkingRuntime.bridgePayload(payload.type().id(), buf));
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> T castPayload(Object payload) {
        return (T) payload;
    }

    /** Invoked by the runtime bridge for a serverbound payload on {@code channelId}. */
    @SuppressWarnings("unchecked")
    public static void handleInbound(ResourceLocation channelId, byte[] data, Context context) {
        Inbound inbound = RECEIVERS.get(channelId.toString());
        if (inbound == null) {
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        CustomPacketPayload payload = inbound.codec().decode(buf);
        inbound.handler().receive(payload, context);
    }
}
