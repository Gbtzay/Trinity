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
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;

/**
 * Trinity shim of Fabric API's server-side configuration networking (Mojang
 * mappings). Shape matches the real 1.21.1 API: two-argument
 * {@code registerGlobalReceiver(Type, ConfigurationPacketHandler)} returning
 * boolean, with codecs supplied by {@link PayloadTypeRegistry}'s
 * configuration-phase factories.
 */
public final class ServerConfigurationNetworking {
    private ServerConfigurationNetworking() {}

    /** Receive context mirroring the real Fabric API context. */
    public interface Context {
        MinecraftServer server();

        ServerConfigurationPacketListenerImpl networkHandler();

        PacketSender responseSender();
    }

    /** Handler mirroring Fabric API's {@code ConfigurationPacketHandler}. */
    public interface ConfigurationPacketHandler<T> {
        void receive(T payload, Context context);
    }

    private static final Map<String, ConfigurationPacketHandler<CustomPacketPayload>> RECEIVERS =
        new ConcurrentHashMap<>();

    public static <T extends CustomPacketPayload> boolean registerGlobalReceiver(
        CustomPacketPayload.Type<T> type, ConfigurationPacketHandler<T> handler) {
        return RECEIVERS.put(type.id().toString(),
            (payload, context) -> handler.receive(castPayload(payload), context)) == null;
    }

    public static ConfigurationPacketHandler<?> unregisterGlobalReceiver(ResourceLocation channelId) {
        return RECEIVERS.remove(channelId.toString());
    }

    public static Set<ResourceLocation> getGlobalReceivers() {
        Set<ResourceLocation> out = new java.util.HashSet<>();
        for (String id : RECEIVERS.keySet()) {
            out.add(ResourceLocation.parse(id));
        }
        return out;
    }

    /**
     * Sends a Fabric payload to a configuring player through Trinity's
     * configuration bridge channel.
     */
    public static void send(ServerConfigurationPacketListenerImpl listener, CustomPacketPayload payload) {
        throw new UnsupportedOperationException(
            "Trinity shim: configuration-phase send is not yet bridged");
    }

    /** Invoked by the configuration bridge for a serverbound payload. */
    @SuppressWarnings("unchecked")
    public static void handleInbound(
        ResourceLocation channelId, byte[] data, ServerConfigurationPacketListenerImpl listener) {
        ConfigurationPacketHandler<CustomPacketPayload> handler = RECEIVERS.get(channelId.toString());
        if (handler == null) {
            return;
        }
        PayloadTypeRegistry.Registration registration = PayloadTypeRegistry.findConfigurationC2S(channelId);
        if (registration == null) {
            return;
        }
        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.wrappedBuffer(data));
        CustomPacketPayload payload =
            ((StreamCodec<? super FriendlyByteBuf, CustomPacketPayload>) registration.codec()).decode(buf);
        MinecraftServer server = listener != null ? listener.server : null;
        handler.receive(payload, new Context() {
            @Override
            public MinecraftServer server() {
                return server;
            }

            @Override
            public ServerConfigurationPacketListenerImpl networkHandler() {
                return listener;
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
