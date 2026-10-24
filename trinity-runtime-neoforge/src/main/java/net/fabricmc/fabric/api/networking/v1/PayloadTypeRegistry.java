package net.fabricmc.fabric.api.networking.v1;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * Trinity shim of Fabric API's {@code PayloadTypeRegistry} (Mojang mappings).
 * Shape matches the real interface: {@code PayloadTypeRegistry<B extends FriendlyByteBuf>}
 * whose {@code register} returns {@link CustomPacketPayload.TypeAndCodec}.
 *
 * <p>Registrations are captured here (Fabric mods register after NeoForge's
 * window closes); the runtime bridge routes payload bytes per channel id.</p>
 */
public interface PayloadTypeRegistry<B extends FriendlyByteBuf> {
    <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> register(
        CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec);

    static PayloadTypeRegistry<FriendlyByteBuf> configurationC2S() {
        return ConfigurationC2SHolder.INSTANCE;
    }

    static PayloadTypeRegistry<FriendlyByteBuf> configurationS2C() {
        return ConfigurationS2CHolder.INSTANCE;
    }

    static PayloadTypeRegistry<RegistryFriendlyByteBuf> playC2S() {
        return PlayC2SHolder.INSTANCE;
    }

    static PayloadTypeRegistry<RegistryFriendlyByteBuf> playS2C() {
        return PlayS2CHolder.INSTANCE;
    }

    /** @return captured C2S registrations (snapshot). */
    static List<Registration> c2sRegistrations() {
        return PlayC2SHolder.INSTANCE.snapshot();
    }

    /** @return captured S2C registrations (snapshot). */
    static List<Registration> s2cRegistrations() {
        return PlayS2CHolder.INSTANCE.snapshot();
    }

    /** @return captured configuration-phase C2S registrations (snapshot). */
    static List<Registration> configurationC2SRegistrations() {
        return ConfigurationC2SHolder.INSTANCE.snapshot();
    }

    /** @return captured configuration-phase S2C registrations (snapshot). */
    static List<Registration> configurationS2CRegistrations() {
        return ConfigurationS2CHolder.INSTANCE.snapshot();
    }

    /** Registration captured by the shim. */
    record Registration(String channelId, StreamCodec<?, ? extends CustomPacketPayload> codec) {}

    /** @return the C2S registration for a channel, or {@code null}. */
    static Registration findC2S(ResourceLocation channelId) {
        return PlayC2SHolder.INSTANCE.find(channelId);
    }

    /** @return the S2C registration for a channel, or {@code null}. */
    static Registration findS2C(ResourceLocation channelId) {
        return PlayS2CHolder.INSTANCE.find(channelId);
    }

    /** @return the configuration-phase C2S registration for a channel, or {@code null}. */
    static Registration findConfigurationC2S(ResourceLocation channelId) {
        return ConfigurationC2SHolder.INSTANCE.find(channelId);
    }

    /** @return the configuration-phase S2C registration for a channel, or {@code null}. */
    static Registration findConfigurationS2C(ResourceLocation channelId) {
        return ConfigurationS2CHolder.INSTANCE.find(channelId);
    }

    /** Concrete capturing implementation, generic in the buffer type. */
    final class Capturing<B extends FriendlyByteBuf> implements PayloadTypeRegistry<B> {
        private final Map<String, Registration> registrations = new ConcurrentHashMap<>();

        @Override
        @SuppressWarnings("unchecked")
        public <T extends CustomPacketPayload> CustomPacketPayload.TypeAndCodec<? super B, T> register(
            CustomPacketPayload.Type<T> type, StreamCodec<? super B, T> codec) {
            registrations.put(type.id().toString(), new Registration(type.id().toString(), codec));
            return (CustomPacketPayload.TypeAndCodec<? super B, T>)
                new CustomPacketPayload.TypeAndCodec<>(type, (StreamCodec<B, T>) codec);
        }

        Registration find(ResourceLocation channelId) {
            return registrations.get(channelId.toString());
        }

        List<Registration> snapshot() {
            return List.copyOf(registrations.values());
        }
    }

    final class ConfigurationC2SHolder {
        static final Capturing<FriendlyByteBuf> INSTANCE = new Capturing<>();
    }

    final class ConfigurationS2CHolder {
        static final Capturing<FriendlyByteBuf> INSTANCE = new Capturing<>();
    }

    final class PlayC2SHolder {
        static final Capturing<RegistryFriendlyByteBuf> INSTANCE = new Capturing<>();
    }

    final class PlayS2CHolder {
        static final Capturing<RegistryFriendlyByteBuf> INSTANCE = new Capturing<>();
    }
}
