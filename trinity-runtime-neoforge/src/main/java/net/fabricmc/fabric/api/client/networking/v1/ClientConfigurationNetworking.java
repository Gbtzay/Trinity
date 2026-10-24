package net.fabricmc.fabric.api.client.networking.v1;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.networking.v1.PacketSender;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Trinity shim of Fabric API's client-side configuration networking (Mojang
 * mappings). Shape matches the real 1.21.1 API in this exact package.
 *
 * <p>Client-only: never loaded on a dedicated server.</p>
 */
public final class ClientConfigurationNetworking {
    private ClientConfigurationNetworking() {}

    /** Receive context mirroring the real Fabric API context. */
    public interface Context {
        Minecraft client();

        ClientConfigurationPacketListenerImpl networkHandler();

        PacketSender responseSender();
    }

    /** Handler mirroring Fabric API's {@code ConfigurationPayloadHandler}. */
    public interface ConfigurationPayloadHandler<T> {
        void receive(T payload, Context context);
    }

    private static final Map<String, ConfigurationPayloadHandler<CustomPacketPayload>> RECEIVERS =
        new ConcurrentHashMap<>();

    public static <T extends CustomPacketPayload> boolean registerGlobalReceiver(
        CustomPacketPayload.Type<T> type, ConfigurationPayloadHandler<T> handler) {
        return RECEIVERS.put(type.id().toString(),
            (payload, context) -> handler.receive(castPayload(payload), context)) == null;
    }

    public static ConfigurationPayloadHandler<?> unregisterGlobalReceiver(ResourceLocation channelId) {
        return RECEIVERS.remove(channelId.toString());
    }

    public static Set<ResourceLocation> getGlobalReceivers() {
        Set<ResourceLocation> out = new java.util.HashSet<>();
        for (String id : RECEIVERS.keySet()) {
            out.add(ResourceLocation.parse(id));
        }
        return out;
    }

    public static void send(CustomPacketPayload payload) {
        throw new UnsupportedOperationException(
            "Trinity shim: configuration-phase send is not yet bridged");
    }

    /** Invoked by the configuration bridge for a clientbound payload. */
    @SuppressWarnings("unchecked")
    public static void handleInbound(
        ResourceLocation channelId, byte[] data, ClientConfigurationPacketListenerImpl listener) {
        ConfigurationPayloadHandler<CustomPacketPayload> handler = RECEIVERS.get(channelId.toString());
        if (handler == null) {
            return;
        }
        PayloadTypeRegistry.Registration registration = PayloadTypeRegistry.findConfigurationS2C(channelId);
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
            public ClientConfigurationPacketListenerImpl networkHandler() {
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
