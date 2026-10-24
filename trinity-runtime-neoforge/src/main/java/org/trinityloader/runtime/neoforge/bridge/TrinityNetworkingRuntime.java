package org.trinityloader.runtime.neoforge.bridge;

import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.bridge.fabric.networking.FabricNetworkingBridge;
import org.trinityloader.bridge.fabric.networking.NeoForgePayloadAdapter;
import org.trinityloader.bridge.fabric.networking.NeoForgePayloadRegistration;

/**
 * Bridges Fabric networking onto NeoForge:
 *
 * <ul>
 *   <li>explicit bytes-level registrations from {@link FabricNetworkingBridge}
 *       are forwarded to NeoForge's payload registrar as-is;</li>
 *   <li>strong-typed Fabric registrations captured by the
 *       {@code PayloadTypeRegistry} shim are routed through one universal
 *       bridge channel ({@code trinity:bridge}) because Fabric mods register
 *       payloads after NeoForge's registration window closes.</li>
 * </ul>
 */
public final class TrinityNetworkingRuntime {
    /** Universal channel carrying every Fabric-API shim payload. */
    public static final ResourceLocation BRIDGE_CHANNEL =
        ResourceLocation.fromNamespaceAndPath("trinity", "bridge");
    public static final CustomPacketPayload.Type<BridgePayload> BRIDGE_TYPE =
        new CustomPacketPayload.Type<>(BRIDGE_CHANNEL);

    /** Same bridge shape, registered for the configuration phase. */
    public static final ResourceLocation BRIDGE_CONFIG_CHANNEL =
        ResourceLocation.fromNamespaceAndPath("trinity", "bridge_config");
    public static final CustomPacketPayload.Type<BridgePayload> BRIDGE_CONFIG_TYPE =
        new CustomPacketPayload.Type<>(BRIDGE_CONFIG_CHANNEL);

    private static final Logger LOGGER = LoggerFactory.getLogger("Trinity");

    private TrinityNetworkingRuntime() {}

    /** Universal byte payload carrying the originating Fabric channel id. */
    public record BridgePayload(ResourceLocation channelId, byte[] data)
        implements CustomPacketPayload {

        public static final StreamCodec<FriendlyByteBuf, BridgePayload> CODEC = StreamCodec.ofMember(
            (payload, buf) -> {
                buf.writeResourceLocation(payload.channelId());
                buf.writeByteArray(payload.data());
            },
            buf -> new BridgePayload(buf.readResourceLocation(), buf.readByteArray()));

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return BRIDGE_TYPE;
        }
    }

    /** Wraps an encoded Fabric payload into a bridge payload for the wire. */
    public static BridgePayload bridgePayload(ResourceLocation channelId, FriendlyByteBuf encoded) {
        byte[] bytes = new byte[encoded.readableBytes()];
        encoded.getBytes(encoded.readerIndex(), bytes);
        return new BridgePayload(channelId, bytes);
    }

    public static void registerPayloadHandlers(RegisterPayloadHandlersEvent event, FabricNetworkingBridge bridge) {
        PayloadRegistrar registrar = event.registrar("trinity");
        int forwarded = 0;

        for (NeoForgePayloadRegistration registration : new NeoForgePayloadAdapter(bridge).adapt()) {
            ResourceLocation channelId = ResourceLocation.parse(registration.channelId());
            CustomPacketPayload.Type<BridgePayload> type = new CustomPacketPayload.Type<>(channelId);
            StreamCodec<FriendlyByteBuf, BridgePayload> codec = StreamCodec.ofMember(
                (payload, buf) -> buf.writeByteArray(payload.data()),
                buf -> new BridgePayload(channelId, buf.readByteArray()));

            switch (registration.direction()) {
                case C2S -> registrar.playToServer(type, codec,
                    (payload, context) -> bridge.receiveFromClient(registration.channelId(), payload.data()));
                case S2C -> registrar.playToClient(type, codec,
                    (payload, context) -> bridge.receiveFromServer(registration.channelId(), payload.data()));
                case BIDIRECTIONAL -> registrar.playBidirectional(type, codec,
                    (payload, context) -> {
                        if (context.flow().isServerbound()) {
                            bridge.receiveFromClient(registration.channelId(), payload.data());
                        } else {
                            bridge.receiveFromServer(registration.channelId(), payload.data());
                        }
                    });
            }
            forwarded++;
        }

        // Universal bridge channel for Fabric-API shim traffic.
        registrar.playBidirectional(BRIDGE_TYPE, BridgePayload.CODEC, (payload, context) -> {
            byte[] data = payload.data();
            if (context.flow().isServerbound()) {
                net.minecraft.server.level.ServerPlayer player =
                    context.player() instanceof net.minecraft.server.level.ServerPlayer sp ? sp : null;
                net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.handleInbound(
                    payload.channelId(), data, player);
            } else {
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.handleInbound(
                    payload.channelId(), data);
            }
        });

        // Configuration-phase bridge: fabric-api's own impls (registry sync,
        // attachment sync, common packets) register configuration payloads
        // after NeoForge's window, so they route through this channel too.
        registrar.configurationBidirectional(BRIDGE_CONFIG_TYPE, BridgePayload.CODEC, (payload, context) -> {
            byte[] data = payload.data();
            if (context.flow().isServerbound()) {
                var listener = context.listener()
                    instanceof net.minecraft.server.network.ServerConfigurationPacketListenerImpl scl
                    ? scl : null;
                net.fabricmc.fabric.api.networking.v1.ServerConfigurationNetworking.handleInbound(
                    payload.channelId(), data, listener);
            } else {
                var listener = context.listener()
                    instanceof net.minecraft.client.multiplayer.ClientConfigurationPacketListenerImpl ccl
                    ? ccl : null;
                net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking.handleInbound(
                    payload.channelId(), data, listener);
            }
        });

        int shimmed = net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.c2sRegistrations().size()
            + net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.s2cRegistrations().size()
            + net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.configurationC2SRegistrations().size()
            + net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry.configurationS2CRegistrations().size();
        LOGGER.info("[Trinity] Networking bridge registered: {} bytes-level registration(s) forwarded, "
            + "play bridge '{}' and configuration bridge '{}' open ({} Fabric payload registration(s) routed through them)",
            forwarded, BRIDGE_CHANNEL, BRIDGE_CONFIG_CHANNEL, shimmed);
    }
}
