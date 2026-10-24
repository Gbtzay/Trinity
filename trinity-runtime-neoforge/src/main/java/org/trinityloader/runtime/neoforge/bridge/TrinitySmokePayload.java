package org.trinityloader.runtime.neoforge.bridge;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Client-to-server smoke payload used by the automated client run to prove
 * the {@code trinity:bridge} round trip end to end: the client sends it
 * through the Fabric shim path, NeoForge carries it over the real wire
 * (in-memory loopback in singleplayer), and the integrated server's bridge
 * handler dispatches it back into the Fabric receiver shims.
 */
public record TrinitySmokePayload(int magic) implements CustomPacketPayload {
    public static final ResourceLocation CHANNEL =
        ResourceLocation.fromNamespaceAndPath("trinity", "smoke");
    public static final CustomPacketPayload.Type<TrinitySmokePayload> TYPE =
        new CustomPacketPayload.Type<>(CHANNEL);

    public static final StreamCodec<FriendlyByteBuf, TrinitySmokePayload> CODEC = StreamCodec.of(
        (buf, payload) -> buf.writeVarInt(payload.magic()),
        buf -> new TrinitySmokePayload(buf.readVarInt()));

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
