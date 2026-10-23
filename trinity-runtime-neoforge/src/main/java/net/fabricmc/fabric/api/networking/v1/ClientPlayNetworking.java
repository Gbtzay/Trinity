package net.fabricmc.fabric.api.networking.v1;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.ResourceLocation;
import org.trinityloader.runtime.neoforge.bridge.TrinityNetworkingRuntime;

/**
 * Trinity shim of Fabric API's client-side networking (Mojang mappings).
 * Client-side only: the class is never loaded on a dedicated server because
 * dispatch routes clientbound bridge payloads exclusively through this class
 * and server code never references it.
 */
public final class ClientPlayNetworking {
    private ClientPlayNetworking() {}

    /** Handler mirroring Fabric API's client {@code PlayPayloadHandler}. */
    public interface PlayPayloadHandler<T> {
        void receive(T payload);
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
            (payload) -> handler.receive(castPayload(payload));
        Inbound inbound = new Inbound(typedCodec, typedHandler);
        if (RECEIVERS.put(type.id().toString(), inbound) != null) {
            throw new IllegalStateException("Receiver already registered for " + type.id());
        }
    }

    /** Sends a Fabric payload to the server through Trinity's bridge channel. */
    public static void send(CustomPacketPayload payload) {
        PayloadTypeRegistry.Registration registration =
            PayloadTypeRegistry.findC2S(payload.type().id());
        if (registration == null) {
            throw new IllegalStateException(
                "Payload not registered via PayloadTypeRegistry.playC2S(): " + payload.type().id());
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ((StreamCodec<FriendlyByteBuf, CustomPacketPayload>) registration.codec()).encode(buf, payload);
        Minecraft.getInstance().getConnection().send(
            new net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket(
                TrinityNetworkingRuntime.bridgePayload(payload.type().id(), buf)));
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> T castPayload(Object payload) {
        return (T) payload;
    }

    /** Invoked by the runtime bridge for a clientbound payload on {@code channelId}. */
    @SuppressWarnings("unchecked")
    public static void handleInbound(ResourceLocation channelId, byte[] data) {
        Inbound inbound = RECEIVERS.get(channelId.toString());
        if (inbound == null) {
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        CustomPacketPayload payload = inbound.codec().decode(buf);
        inbound.handler().receive(payload);
    }
}
