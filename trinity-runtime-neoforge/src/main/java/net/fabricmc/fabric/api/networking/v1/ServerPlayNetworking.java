package net.fabricmc.fabric.api.networking.v1;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.trinityloader.runtime.neoforge.bridge.TrinityNetworkingRuntime;

/**
 * Trinity shim of Fabric API's server-side networking (Mojang mappings).
 * Shape matches the real 1.21.1 API: two-argument
 * {@code registerGlobalReceiver(Type, PlayPayloadHandler)} returning boolean,
 * with codecs supplied by {@link PayloadTypeRegistry}.
 */
public final class ServerPlayNetworking {
    private ServerPlayNetworking() {}

    /** Receive context mirroring the real Fabric API context. */
    public interface Context {
        MinecraftServer server();

        ServerPlayer player();

        PacketSender responseSender();
    }

    /** Handler mirroring Fabric API's {@code PlayPayloadHandler}. */
    public interface PlayPayloadHandler<T> {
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

    /** Invoked by the runtime bridge for a serverbound payload on {@code channelId}. */
    @SuppressWarnings("unchecked")
    public static void handleInbound(ResourceLocation channelId, byte[] data, ServerPlayer player) {
        PlayPayloadHandler<CustomPacketPayload> handler = RECEIVERS.get(channelId.toString());
        if (handler == null) {
            return;
        }
        PayloadTypeRegistry.Registration registration = PayloadTypeRegistry.findC2S(channelId);
        if (registration == null) {
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        CustomPacketPayload payload =
            ((StreamCodec<? super FriendlyByteBuf, CustomPacketPayload>) registration.codec()).decode(buf);
        MinecraftServer server = player != null ? player.getServer() : null;
        handler.receive(payload, new Context() {
            @Override
            public MinecraftServer server() {
                return server;
            }

            @Override
            public ServerPlayer player() {
                return player;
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
