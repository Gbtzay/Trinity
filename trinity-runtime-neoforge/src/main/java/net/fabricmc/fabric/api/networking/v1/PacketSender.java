package net.fabricmc.fabric.api.networking.v1;

import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.ClientCommonPacketListener;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;

/**
 * Trinity shim of Fabric API's {@code PacketSender} (Mojang mappings).
 */
public interface PacketSender {
    Packet<?> createPacket(CustomPacketPayload payload);

    default void sendPacket(Packet<?> packet) {
        throw new UnsupportedOperationException("Trinity shim: direct packet send unsupported here");
    }

    default void sendPacket(CustomPacketPayload payload) {
        sendPacket(createPacket(payload));
    }

    void sendPacket(Packet<?> packet, net.minecraft.network.PacketSendListener listener);

    default void sendPacket(CustomPacketPayload payload, net.minecraft.network.PacketSendListener listener) {
        sendPacket(createPacket(payload), listener);
    }

    void disconnect(Component reason);
}
