package net.fabricmc.fabric.api.client.networking.v1;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.netty.buffer.Unpooled;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.ServerCommonPacketListener;
import net.minecraft.network.protocol.common.ServerboundCustomPayloadPacket;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import org.trinityloader.runtime.neoforge.bridge.TrinityNetworkingRuntime;

/**
 * Trinity shim of Fabric API's client-side networking (Mojang mappings).
 * Shape matches the real 1.21.1 API in this exact package:
 * two-argument {@code registerGlobalReceiver(Type, PlayPayloadHandler)}
 * returning boolean, with codecs supplied by {@link PayloadTypeRegistry}.
 *
 * <p>Client-only: never loaded on a dedicated server because the bridge only
 * routes clientbound payloads to this class on the client.</p>
 */
public final class ClientPlayNetworking {
    private ClientPlayNetworking() {}

    /** Receive context mirroring the real Fabric API context. */
    public interface Context {
        Minecraft client();

        LocalPlayer player();

        PacketSender responseSender();
    }

    /** Handler mirroring Fabric API's {@code PlayPayloadHandler}. */
    public interface PlayPayloadHandler<T extends CustomPacketPayload> {
        void receive(T payload, Context context);
    }

    private static final Map<String, PlayPayloadHandler<CustomPacketPayload>> RECEIVERS =
        new ConcurrentHashMap<>();

    public static <T extends CustomPacketPayload> boolean registerGlobalReceiver(
        CustomPacketPayload.Type<T> type, PlayPayloadHandler<T> handler) {
        return RECEIVERS.put(type.id().toString(),
            (payload, context) -> handler.receive(castPayload(payload), context)) == null;
    }

    public static PlayPayloadHandler<?> unregisterGlobalReceiver(ResourceLocation channelId) {
        return RECEIVERS.remove(channelId.toString());
    }

    public static Set<ResourceLocation> getGlobalReceivers() {
        java.util.Set<ResourceLocation> out = new java.util.HashSet<>();
        for (String id : RECEIVERS.keySet()) {
            out.add(ResourceLocation.parse(id));
        }
        return out;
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
        Minecraft.getInstance().getConnection().send(new ServerboundCustomPayloadPacket(
            TrinityNetworkingRuntime.bridgePayload(payload.type().id(), buf)));
    }

    /** Invoked by the runtime bridge for a clientbound payload on {@code channelId}. */
    @SuppressWarnings("unchecked")
    public static void handleInbound(ResourceLocation channelId, byte[] data) {
        PlayPayloadHandler<CustomPacketPayload> handler = RECEIVERS.get(channelId.toString());
        if (handler == null) {
            return;
        }
        PayloadTypeRegistry.Registration registration = PayloadTypeRegistry.findS2C(channelId);
        if (registration == null) {
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        CustomPacketPayload payload =
            ((StreamCodec<? super FriendlyByteBuf, CustomPacketPayload>) registration.codec()).decode(buf);
        handler.receive(payload, new Context() {
            @Override
            public Minecraft client() {
                return Minecraft.getInstance();
            }

            @Override
            public LocalPlayer player() {
                return Minecraft.getInstance().player;
            }

            @Override
            public PacketSender responseSender() {
                throw new UnsupportedOperationException("Trinity shim: responseSender not yet wired");
            }
        });
    }

    @SuppressWarnings("unchecked")
    private static <T extends CustomPacketPayload> T castPayload(Object payload) {
        return (T) payload;
    }
}
