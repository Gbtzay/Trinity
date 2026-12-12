package org.trinityloader.runtime.neoforge.bridge;

import java.net.InetSocketAddress;
import java.net.SocketAddress;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** The dedicated server changes FoodData. AppleSkin's own player tick mixin sends the update. */
public final class MultiplayerSmokeProbe {
    public static final String ENABLE_PROPERTY = "trinity.clientSmokeMultiplayer";
    static final String APPLESKIN_VERSION = "3.0.6+mc1.21";
    static final ResourceLocation EXHAUSTION = ResourceLocation.fromNamespaceAndPath("appleskin", "exhaustion");
    private static final Logger LOGGER = LoggerFactory.getLogger("Trinity");

    enum Step {
        PRIME(0x72554D, 1.375F),
        VERIFY(0x72554E, 2.625F); // Existing trinity:smoke magic.

        final int magic;
        final float exhaustion;

        Step(int magic, float exhaustion) {
            this.magic = magic;
            this.exhaustion = exhaustion;
        }

        boolean observed(float value) {
            // AppleSkin suppresses changes below 0.01. An already-primed player
            // can therefore be just off PRIME. VERIFY always requires the exact float.
            return this == PRIME ? Math.abs(value - exhaustion) < 0.01F : value == exhaustion;
        }
    }

    static boolean isLoopback(SocketAddress address) {
        return address instanceof InetSocketAddress peer && !peer.isUnresolved()
            && peer.getAddress().isLoopbackAddress();
    }

    static String appleSkinVersion() {
        var loader = FabricLoader.getInstance();
        return loader == null ? "missing" : loader.getModContainer("appleskin")
            .map(mod -> mod.getMetadata().getVersion().getFriendlyString()).orElse("missing");
    }

    private final Map<UUID, Float> originalExhaustion = new HashMap<>();

    public MultiplayerSmokeProbe() {
        // PlayerList fires logout before saving the player's data, including on disconnect.
        NeoForge.EVENT_BUS.addListener(PlayerEvent.PlayerLoggedOutEvent.class, event -> {
            var player = event.getEntity();
            Float original = originalExhaustion.remove(player.getUUID());
            if (original != null) {
                player.getFoodData().setExhaustion(original);
            }
        });
    }

    public void onServerPayload(TrinitySmokePayload payload, ServerPlayNetworking.Context context) {
        var player = context.player();
        if (player == null || !context.server().isDedicatedServer()
                || !isLoopback(player.connection.getRemoteAddress())) {
            return;
        }
        var food = player.getFoodData();
        Step step;
        if (payload.magic() == Step.PRIME.magic) {
            String version = appleSkinVersion();
            if (!APPLESKIN_VERSION.equals(version) || PayloadTypeRegistry.findS2C(EXHAUSTION) == null) {
                LOGGER.error("[Trinity] Multiplayer smoke FAILED: server needs AppleSkin {} with {} registered (loaded={})",
                    APPLESKIN_VERSION, EXHAUSTION, version);
                return;
            }
            originalExhaustion.putIfAbsent(player.getUUID(), food.getExhaustionLevel());
            step = Step.PRIME;
        } else if (payload.magic() == Step.VERIFY.magic && originalExhaustion.containsKey(player.getUUID())) {
            step = Step.VERIFY;
        } else {
            return;
        }
        food.setExhaustion(step.exhaustion);
        LOGGER.info("[Trinity] Multiplayer smoke: received trinity:smoke (magic=0x{}), set server exhaustion={}",
            Integer.toHexString(payload.magic()), food.getExhaustionLevel());
    }
}
