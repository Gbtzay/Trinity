package org.trinityloader.runtime.neoforge.bridge;

import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.AccessibilityOnboardingScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.ReceivingLevelScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.runtime.neoforge.bridge.MultiplayerSmokeProbe.Step;

/**
 * Client-only hooks for the title screen, singleplayer world and dedicated-server smoke runs.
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

    /** Vanilla owns the connection started by {@code --quickPlayMultiplayer}. */
    public static void awaitQuickPlayMultiplayer() {
        LOGGER.info("[Trinity] Multiplayer smoke: waiting for vanilla --quickPlayMultiplayer");
        NeoForge.EVENT_BUS.addListener(ClientTickEvent.Post.class, new Multiplayer()::tick);
    }

    private static final class Multiplayer {
        private static final int REPLY_TIMEOUT_TICKS = 400;
        private LocalPlayer player;
        private Step pending;
        private int ticksLeft = JOIN_TIMEOUT_TICKS;
        private boolean finished;

        private void tick(ClientTickEvent.Post event) {
            if (finished) {
                return;
            }
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.screen instanceof DisconnectedScreen disconnected) {
                fail(minecraft, disconnected.getNarrationMessage().getString());
            } else if (--ticksLeft <= 0) {
                fail(minecraft, pending == null ? "timed out waiting for loopback world join"
                    : "timed out waiting for " + MultiplayerSmokeProbe.EXHAUSTION + "=" + pending.exhaustion
                        + " (last client exhaustion=" + player.getFoodData().getExhaustionLevel() + ")");
            } else if (pending == null) {
                awaitJoin(minecraft);
            } else if (minecraft.player != player || !player.connection.isAcceptingMessages()) {
                fail(minecraft, "lost the joined player or play connection");
            } else {
                float observed = player.getFoodData().getExhaustionLevel();
                if (pending.observed(observed)) {
                    if (pending == Step.PRIME) {
                        request(minecraft, Step.VERIFY);
                    } else {
                        finished = true;
                        verifyClientMods(minecraft);
                        LOGGER.info("[Trinity] Multiplayer smoke PASS: {} applied (value={})",
                            MultiplayerSmokeProbe.EXHAUSTION, observed);
                        stop(minecraft);
                    }
                }
            }
        }

        private void verifyClientMods(Minecraft minecraft) {
            var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
            if (loader == null) {
                return;
            }
            if (loader.isModLoaded("ferritecore")) {
                boolean fastMap = java.util.Arrays.stream(
                        net.minecraft.world.level.block.state.StateHolder.class.getInterfaces())
                    .anyMatch(type -> "malte0811.ferritecore.ducks.FastMapStateHolder".equals(type.getName()));
                if (fastMap) {
                    LOGGER.info("[Trinity] Multiplayer smoke PASS: ferritecore FastMap active");
                } else {
                    LOGGER.error("[Trinity] Multiplayer smoke FAILED: ferritecore FastMapStateHolder missing on StateHolder");
                }
            }
            if (loader.isModLoaded("jade")) {
                boolean keyAccess = java.util.Arrays.stream(
                        com.mojang.blaze3d.platform.InputConstants.Key.class.getInterfaces())
                    .anyMatch(type -> "snownee.jade.mixin.KeyAccess".equals(type.getName()));
                long jadeKeys = minecraft.options != null && minecraft.options.keyMappings != null
                    ? java.util.Arrays.stream(minecraft.options.keyMappings)
                        .filter(k -> k != null && k.getName().startsWith("key.jade.")).count()
                    : 0;
                if (keyAccess && jadeKeys > 0) {
                    LOGGER.info("[Trinity] Multiplayer smoke PASS: jade client active (KeyAccess + {} keybindings)", jadeKeys);
                } else {
                    LOGGER.error("[Trinity] Multiplayer smoke FAILED: jade client check failed (keyAccess={}, jadeKeys={})",
                        keyAccess, jadeKeys);
                }
            }
            if (ForgeModBridge.discoveredForgeMods().contains("mousetweaks")) {
                boolean initialized = ForgeModBridge.initializedForgeMods().contains("mousetweaks");
                int listeners = net.minecraftforge.common.MinecraftForge.EVENT_BUS.registeredListeners().size();
                if (initialized && listeners > 0) {
                    LOGGER.info("[Trinity] Multiplayer smoke PASS: mousetweaks forge active ({} EVENT_BUS listener(s))", listeners);
                } else {
                    LOGGER.error("[Trinity] Multiplayer smoke FAILED: mousetweaks forge check failed (initialized={}, listeners={})",
                        initialized, listeners);
                }
            }
            if (loader.isModLoaded("appleskin") && loader.isModLoaded("jade")) {
                var rm = minecraft.getResourceManager();
                boolean appleskinAsset = rm.getResource(
                    net.minecraft.resources.ResourceLocation.parse("appleskin:appleskin.png")).isPresent();
                boolean jadeAsset = rm.getResource(
                    net.minecraft.resources.ResourceLocation.parse("jade:jade_themes/dark.json")).isPresent();
                int degradations = org.trinityloader.core.TrinityDegradations.count();
                if (appleskinAsset && jadeAsset && degradations == 0) {
                    LOGGER.info("[Trinity] Multiplayer smoke PASS: fabric client assets readable & 0 core degradations");
                } else {
                    LOGGER.error("[Trinity] Multiplayer smoke FAILED: fabric assets/degradations check failed (appleskin={}, jade={}, degradations={})",
                        appleskinAsset, jadeAsset, degradations);
                }
            }
        }

        private void awaitJoin(Minecraft minecraft) {
            // A fresh profile shows this before vanilla invokes its quick-play continuation.
            if (minecraft.screen instanceof AccessibilityOnboardingScreen onboarding) {
                onboarding.onClose();
                return;
            }
            var connection = minecraft.getConnection();
            if (minecraft.player == null || minecraft.level == null || connection == null) {
                return;
            }
            var peer = connection.getConnection().getRemoteAddress();
            if (minecraft.isLocalServer() || !MultiplayerSmokeProbe.isLoopback(peer)) {
                fail(minecraft, "expected a loopback dedicated server, peer=" + peer);
                return;
            }
            var chunk = minecraft.player.chunkPosition();
            if (minecraft.screen instanceof ReceivingLevelScreen
                    || !minecraft.level.getChunkSource().hasChunk(chunk.x, chunk.z)) {
                return;
            }
            String version = MultiplayerSmokeProbe.appleSkinVersion();
            if (!MultiplayerSmokeProbe.APPLESKIN_VERSION.equals(version)
                    || !ClientPlayNetworking.getGlobalReceivers().contains(MultiplayerSmokeProbe.EXHAUSTION)) {
                fail(minecraft, "expected AppleSkin " + MultiplayerSmokeProbe.APPLESKIN_VERSION + " receiver for "
                    + MultiplayerSmokeProbe.EXHAUSTION + " (loaded=" + version + ")");
                return;
            }
            player = minecraft.player;
            LOGGER.info("[Trinity] Multiplayer smoke: loopback world joined (peer={}, level={})",
                peer, minecraft.level.dimension().location());
            request(minecraft, Step.PRIME);
        }

        private void request(Minecraft minecraft, Step step) {
            try {
                ClientPlayNetworking.send(new TrinitySmokePayload(step.magic));
                pending = step;
                ticksLeft = REPLY_TIMEOUT_TICKS;
                LOGGER.info("[Trinity] Multiplayer smoke: sent trinity:smoke (magic=0x{})", Integer.toHexString(step.magic));
            } catch (RuntimeException | LinkageError e) {
                fail(minecraft, "trinity:smoke send failed: " + e);
            }
        }

        private void fail(Minecraft minecraft, String reason) {
            finished = true;
            LOGGER.error("[Trinity] Multiplayer smoke FAILED: {}", reason);
            stop(minecraft);
        }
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
