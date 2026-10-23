package org.trinityloader.runtime.neoforge.bridge;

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
 * Opens NeoForge play channels for every channel registered on Trinity's
 * {@link FabricNetworkingBridge}. Incoming payloads are handed back to the
 * bridge, which decodes and dispatches to the Fabric-side handler.
 */
public final class TrinityNetworkingRuntime {

    private static final Logger LOGGER = LoggerFactory.getLogger("Trinity");

    private TrinityNetworkingRuntime() {}

    public static void registerPayloadHandlers(RegisterPayloadHandlersEvent event, FabricNetworkingBridge bridge) {
        PayloadRegistrar registrar = event.registrar("trinity");
        int registered = 0;
        for (NeoForgePayloadRegistration registration : new NeoForgePayloadAdapter(bridge).adapt()) {
            ResourceLocation channelId = ResourceLocation.parse(registration.channelId());
            CustomPacketPayload.Type<TrinityPayload> type = new CustomPacketPayload.Type<>(channelId);
            StreamCodec<FriendlyByteBuf, TrinityPayload> codec = TrinityPayload.codecOf(type);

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
            registered++;
        }
        LOGGER.info("[Trinity] Registered {} Fabric payload channel(s) with NeoForge", registered);
    }

    /**
     * Generic byte-array payload bound to one channel. The wire format is
     * opaque bytes; the Fabric-side {@code PayloadCodec} re-decodes them.
     */
    public record TrinityPayload(ResourceLocation channelId, byte[] data)
        implements CustomPacketPayload {

        public static StreamCodec<FriendlyByteBuf, TrinityPayload> codecOf(
            CustomPacketPayload.Type<TrinityPayload> type) {
            return StreamCodec.ofMember(
                (payload, buf) -> buf.writeByteArray(payload.data()),
                buf -> new TrinityPayload(type.id(), buf.readByteArray()));
        }

        @Override
        public Type<? extends CustomPacketPayload> type() {
            return new Type<>(channelId);
        }
    }
}
