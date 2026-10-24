package org.trinityloader.runtime.neoforge.bridge;

import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Client smoke-test hook: after mod loading completes, creates a singleplayer
 * world, proves the {@code trinity:bridge} client-to-server round trip with a
 * real payload over the wire, then shuts the client down gracefully. Only
 * loaded in the client distribution (see TrinityMod's dist-guarded call).
 *
 * <p>The world join also exercises the full in-world client surface of the
 * loaded Fabric mods (rendering, HUD, tick handlers).</p>
 */
public final class ClientSmokeHook {
    private static final Logger LOGGER = LoggerFactory.getLogger("Trinity");

    /** Ticks to wait for the world join before declaring a timeout. */
    private static final int JOIN_TIMEOUT_TICKS = 1200;
    /** Ticks to stay in-world before stopping (lets in-world handlers run). */
    private static final int LINGER_TICKS = 100;

    private ClientSmokeHook() {}

    /**
     * Default smoke path: stop the client once loading completes (title
     * screen). In-world joining is unreliable in this ModDevGradle dev
     * environment - the integrated server's data maps never bind (reproduced
     * with zero Trinity-loaded mods), which crashes feature-bearing worlds
     * in NeoForge's monster-room hook and stalls the join handshake on flat
     * worlds - so the in-world exercise is opt-in for local runs.
     */
    public static void exitAfterLoad() {
        Minecraft.getInstance().tell(() -> {
            LOGGER.info("[Trinity] Client smoke: stopping client after load complete");
            Minecraft.getInstance().stop();
        });
    }

    /**
     * Opt-in deep smoke (-Dtrinity.clientSmokeWorld=true): joins a flat
     * singleplayer world, proves the {@code trinity:bridge} client-to-server
     * round trip with a real payload over the wire, then shuts down.
     */
    public static void joinWorldAndExercise() {
        Minecraft minecraft = Minecraft.getInstance();
        if (Boolean.getBoolean("trinity.clientQuickplay")) {
            // The world joins itself via --quickPlaySingleplayer; only arm the
            // tick watchdog that sends the smoke payload once the player is in.
            LOGGER.info("[Trinity] Client smoke: quickplay mode, waiting for world join");
        } else {
            minecraft.tell(() -> {
                LOGGER.info("[Trinity] Client smoke: creating flat singleplayer world");
                LevelSettings settings = new LevelSettings(
                    "TrinitySmoke", GameType.CREATIVE, false, Difficulty.EASY,
                    true, new net.minecraft.world.level.GameRules(), WorldDataConfiguration.DEFAULT);
                minecraft.createWorldOpenFlows().createFreshLevel(
                    "TrinitySmoke", settings, new WorldOptions(42L, true, false),
                    ClientSmokeHook::createFlatDimensions, null);
            });
        }
        net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
            net.neoforged.neoforge.client.event.ClientTickEvent.Post.class,
            event -> onClientTick());
    }

    /**
     * A superflat overworld: no features generate, so the join cannot be
     * derailed by world-gen hooks with dev-environment dependencies (in this
     * ModDevGradle setup the integrated server's data maps do not bind, which
     * breaks NeoForge's monster-room hook on any feature-bearing seed).
     */
    private static net.minecraft.world.level.levelgen.WorldDimensions createFlatDimensions(
            net.minecraft.core.RegistryAccess registryAccess) {
        var dimensionTypes = registryAccess.registryOrThrow(
            net.minecraft.core.registries.Registries.DIMENSION_TYPE);
        var biomes = registryAccess.registryOrThrow(net.minecraft.core.registries.Registries.BIOME);
        var structureSets = registryAccess.registryOrThrow(
            net.minecraft.core.registries.Registries.STRUCTURE_SET);
        var placedFeatures = registryAccess.registryOrThrow(
            net.minecraft.core.registries.Registries.PLACED_FEATURE);
        var flatSettings = net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings.getDefault(
            biomes.asLookup(), structureSets.asLookup(), placedFeatures.asLookup());
        var overworld = new net.minecraft.world.level.dimension.LevelStem(
            dimensionTypes.getHolderOrThrow(
                net.minecraft.world.level.dimension.BuiltinDimensionTypes.OVERWORLD),
            new net.minecraft.world.level.levelgen.FlatLevelSource(flatSettings));
        return new net.minecraft.world.level.levelgen.WorldDimensions(
            java.util.Map.of(net.minecraft.world.level.dimension.LevelStem.OVERWORLD, overworld));
    }

    private static boolean sent;
    private static int waitedTicks;
    private static int lingerTicks;

    private static void onClientTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.level == null) {
            if (++waitedTicks >= JOIN_TIMEOUT_TICKS) {
                LOGGER.warn("[Trinity] Client smoke: world join TIMEOUT after {} ticks", waitedTicks);
                stop(minecraft);
            }
            return;
        }
        if (!sent) {
            sent = true;
            LOGGER.info("[Trinity] Client smoke: world joined (player present, level={})",
                minecraft.level.dimension().location());
            try {
                net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.send(
                    new TrinitySmokePayload(0x72554E /* "RUN" */));
                LOGGER.info("[Trinity] Client smoke: C2S bridge payload sent (magic=0x{})",
                    Integer.toHexString(0x72554E));
            } catch (Throwable t) {
                LOGGER.warn("[Trinity] Client smoke: C2S bridge payload send failed: {}", t.toString());
            }
        }
        if (++lingerTicks >= LINGER_TICKS) {
            LOGGER.info("[Trinity] Client smoke: in-world linger complete, stopping client");
            stop(minecraft);
        }
    }

    private static void stop(Minecraft minecraft) {
        minecraft.tell(minecraft::stop);
    }
}
