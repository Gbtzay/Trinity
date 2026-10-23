package net.fabricmc.fabric.api.networking.v1;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Trinity shim of Fabric API's {@code PayloadTypeRegistry} (Mojang mappings).
 *
 * <p>Registrations are collected here instead of being forwarded one by one to
 * NeoForge: Fabric mods may register payloads at class-init or entrypoint time,
 * which happens after NeoForge's {@code RegisterPayloadHandlersEvent}. Trinity
 * instead opens a single universal bridge channel and routes payload bytes per
 * channel id, so no Fabric registration can ever miss the NeoForge window.</p>
 */
public final class PayloadTypeRegistry {
    private PayloadTypeRegistry() {}

    /** Registration captured by the shim (channel id + its Fabric codec). */
    public record Registration(
        String channelId,
        net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.FriendlyByteBuf, ? extends CustomPacketPayload> codec
    ) {}

    private static final Map<String, Registration> C2S = new ConcurrentHashMap<>();
    private static final Map<String, Registration> S2C = new ConcurrentHashMap<>();

    /** Payloads the client can send to the server. */
    public static Registry playC2S() {
        return new RegistryImpl(C2S);
    }

    /** Payloads the server can send to clients. */
    public static Registry playS2C() {
        return new RegistryImpl(S2C);
    }

    public interface Registry {
        <T extends CustomPacketPayload> void register(
            CustomPacketPayload.Type<T> type,
            net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.FriendlyByteBuf, T> codec);
    }

    private record RegistryImpl(Map<String, Registration> sink) implements Registry {
        @Override
        public <T extends CustomPacketPayload> void register(
            CustomPacketPayload.Type<T> type,
            net.minecraft.network.codec.StreamCodec<? super net.minecraft.network.FriendlyByteBuf, T> codec
        ) {
            sink.put(type.id().toString(), new Registration(type.id().toString(), codec));
        }
    }

    /** @return the C2S registration for a channel, or {@code null}. */
    static Registration findC2S(ResourceLocation channelId) {
        return C2S.get(channelId.toString());
    }

    /** @return the S2C registration for a channel, or {@code null}. */
    static Registration findS2C(ResourceLocation channelId) {
        return S2C.get(channelId.toString());
    }

    /** Snapshot of C2S registrations. */
    public static List<Registration> c2sRegistrations() {
        return List.copyOf(C2S.values());
    }

    /** Snapshot of S2C registrations. */
    public static List<Registration> s2cRegistrations() {
        return List.copyOf(S2C.values());
    }
}
