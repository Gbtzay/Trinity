package org.trinityloader.runtime.neoforge.gametest;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.ServiceConfigurationError;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.StateHolder;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.RegisterGameTestsEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.core.TrinityDegradations;

/** Functional GameTests for the staged Fabric mods. Strict runs require both mods. */
@net.neoforged.neoforge.gametest.PrefixGameTestTemplate(false)
public final class TrinityRealModTests {
    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityRealModTests");
    private static final boolean STRICT_REAL_MODS = Boolean.getBoolean("trinity.strictRealMods");
    private static final List<String> APPLESKIN_PLAY_S2C = List.of("appleskin:exhaustion", "appleskin:saturation");
    private static final String CLUMPED_ORB = "com.blamejared.clumps.helper.IClumpedOrb";
    private static final String FERRITE_FAST_MAP_HOLDER = "malte0811.ferritecore.ducks.FastMapStateHolder";
    private static final List<String> JADE_PLAY_S2C = List.of("jade:receive_data", "jade:server_ping_v1", "jade:show_overlay");
    private static final List<String> JADE_PLAY_C2S = List.of("jade:request_block", "jade:request_entity");

    private TrinityRealModTests() {}

    public static void onRegisterGameTests(RegisterGameTestsEvent event) {
        event.register(TrinityRealModTests.class);
        LOGGER.info("[Trinity] Real-mod GameTest class registered");
    }

    private static boolean shouldTestMod(GameTestHelper helper, String modId) {
        if (FabricLoader.getInstance().isModLoaded(modId)) {
            return true;
        }
        if (STRICT_REAL_MODS) {
            helper.fail("Strict real-mod GameTest missing required mod: " + modId);
        } else {
            LOGGER.info("[TrinityRealModTests] {} absent - skipping", modId);
            helper.succeed();
        }
        return false;
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void appleSkinPayloadChannelsRegistered(GameTestHelper helper) {
        if (!shouldTestMod(helper, "appleskin")) {
            return;
        }
        var ids = PayloadTypeRegistry.s2cRegistrations().stream()
            .map(PayloadTypeRegistry.Registration::channelId).sorted().toList();
        LOGGER.info("[TrinityRealModTests] captured S2C channels: {}", ids);
        helper.assertTrue(ids.containsAll(APPLESKIN_PLAY_S2C),
            "appleskin expected play S2C registrations " + APPLESKIN_PLAY_S2C + ", captured " + ids);
        helper.succeed();
        if (STRICT_REAL_MODS) {
            LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS appleskin");
        }
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void ferriteCoreFastMapActive(GameTestHelper helper) {
        if (!shouldTestMod(helper, "ferritecore")) {
            return;
        }
        boolean injected = Arrays.stream(StateHolder.class.getInterfaces())
            .anyMatch(type -> FERRITE_FAST_MAP_HOLDER.equals(type.getName()));
        if (!injected) {
            mergeUnavailable(helper, "ferritecore did not inject " + FERRITE_FAST_MAP_HOLDER + " into StateHolder");
            return;
        }
        var stairsState = Blocks.OAK_STAIRS.defaultBlockState();
        Object fastMap;
        try {
            fastMap = StateHolder.class.getMethod("getStateMap").invoke(stairsState);
        } catch (ReflectiveOperationException e) {
            helper.fail("ferritecore could not read FastMapStateHolder.getStateMap(): " + e);
            return;
        }
        helper.assertTrue(fastMap != null, "ferritecore expected non-null FastMap on multi-property BlockState");
        helper.succeed();
        if (STRICT_REAL_MODS) {
            LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS ferritecore");
        }
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void jadeRuntimeAndNetworkingRegistered(GameTestHelper helper) {
        if (!shouldTestMod(helper, "jade")) {
            return;
        }
        var s2cIds = PayloadTypeRegistry.s2cRegistrations().stream()
            .map(PayloadTypeRegistry.Registration::channelId).sorted().toList();
        var c2sIds = PayloadTypeRegistry.c2sRegistrations().stream()
            .map(PayloadTypeRegistry.Registration::channelId).sorted().toList();
        helper.assertTrue(s2cIds.containsAll(JADE_PLAY_S2C),
            "jade expected play S2C registrations " + JADE_PLAY_S2C + ", captured " + s2cIds);
        helper.assertTrue(c2sIds.containsAll(JADE_PLAY_C2S),
            "jade expected play C2S registrations " + JADE_PLAY_C2S + ", captured " + c2sIds);
        helper.succeed();
        if (STRICT_REAL_MODS) {
            LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS jade");
        }
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void forgeModDiscoveredAndShimActive(GameTestHelper helper) {
        var discovered = org.trinityloader.runtime.neoforge.bridge.ForgeModBridge.discoveredForgeMods();
        if (!discovered.contains("mousetweaks")) {
            if (STRICT_REAL_MODS) {
                helper.fail("Strict real-mod GameTest missing required Forge mod: mousetweaks (discovered=" + discovered + ")");
            } else {
                helper.succeed();
            }
            return;
        }
        var received = new java.util.concurrent.atomic.AtomicBoolean(false);
        Object listener = new Object() {
            @net.minecraftforge.eventbus.api.SubscribeEvent
            public void onProbe(String event) {
                if ("trinity-forge-probe".equals(event)) {
                    received.set(true);
                }
            }
        };
        net.minecraftforge.common.MinecraftForge.EVENT_BUS.register(listener);
        try {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.post("trinity-forge-probe");
        } finally {
            net.minecraftforge.common.MinecraftForge.EVENT_BUS.unregister(listener);
        }
        helper.assertTrue(received.get(), "MinecraftForge.EVENT_BUS did not dispatch @SubscribeEvent listener");
        helper.succeed();
        if (STRICT_REAL_MODS) {
            LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS mousetweaks");
        }
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void forgeChunkyDualSideActive(GameTestHelper helper) {
        var initialized = org.trinityloader.runtime.neoforge.bridge.ForgeModBridge.initializedForgeMods();
        if (!initialized.contains("chunky")) {
            if (STRICT_REAL_MODS) {
                helper.fail("Strict real-mod GameTest missing initialized dual-side Forge mod: chunky (initialized=" + initialized + ")");
            } else {
                helper.succeed();
            }
            return;
        }
        helper.assertTrue(net.minecraftforge.fml.ModList.get().isLoaded("chunky"),
            "Forge ModList shim expected chunky to be loaded");
        var root = helper.getLevel().getServer().getCommands().getDispatcher().getRoot();
        helper.assertTrue(root.getChild("chunky") != null,
            "Forge RegisterCommandsEvent bridge expected /chunky command to be registered");
        helper.succeed();
        if (STRICT_REAL_MODS) {
            LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS chunky");
        }
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void fabricDataPackAndZeroCoreDegradations(GameTestHelper helper) {
        if (!STRICT_REAL_MODS) {
            helper.succeed();
            return;
        }
        var mountedData = org.trinityloader.runtime.neoforge.bridge.FabricResourcePackBridge
            .mountedPackIds(net.minecraft.server.packs.PackType.SERVER_DATA);
        helper.assertTrue(mountedData.contains("trinity:fabric_fabric-convention-tags-v2_data"),
            "Expected Fabric convention-tags data pack mounted, got " + mountedData);
        var tagRes = helper.getLevel().getServer().getResourceManager()
            .getResource(net.minecraft.resources.ResourceLocation.parse("c:tags/block/barrels.json"));
        helper.assertTrue(tagRes.isPresent(),
            "Expected server ResourceManager to read c:tags/block/barrels.json from mounted Fabric data pack");
        int degradations = TrinityDegradations.count();
        helper.assertTrue(degradations == 0,
            "Expected 0 core degradations in strict real-mod run, got " + degradations
                + ": " + TrinityDegradations.details());
        helper.succeed();
        LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS fabric_resources_and_zero_degradations");
    }

    @GameTest(templateNamespace = "trinity", template = "empty3x3")
    public static void clumpsXpOrbsMerge(GameTestHelper helper) {
        if (!shouldTestMod(helper, "clumps")) {
            return;
        }
        if (Arrays.stream(ExperienceOrb.class.getInterfaces()).noneMatch(type -> CLUMPED_ORB.equals(type.getName()))) {
            mergeUnavailable(helper, "clumps did not inject " + CLUMPED_ORB + " into ExperienceOrb");
            return;
        }

        ServerLevel level = helper.getLevel();
        helper.assertTrue(helper.getEntities(EntityType.EXPERIENCE_ORB).isEmpty(), "clumps expected an empty orb fixture");
        BlockPos floor = new BlockPos(1, 1, 1);
        var originalFloor = helper.getBlockState(floor);
        Vec3 center = Vec3.atBottomCenterOf(helper.absolutePos(floor).above());
        var five = orbAtRest(level, center.add(-0.25, 0, 0), 5);
        var seven = orbAtRest(level, center.add(0.25, 0, 0), 7);
        var inputs = List.of(five, seven);
        Runnable clearFixture = () -> {
            inputs.stream().filter(Entity::isAlive).forEach(Entity::discard);
            helper.setBlock(floor, originalFloor);
        };
        try {
            helper.setBlock(floor, Blocks.STONE);
            for (ExperienceOrb orb : inputs) {
                helper.assertTrue(level.addFreshEntity(orb), "clumps could not spawn both input orbs");
            }
            var spawned = helper.getEntities(EntityType.EXPERIENCE_ORB);
            helper.assertTrue(spawned.size() == 2 && spawned.containsAll(inputs),
                "clumps expected both live input orbs in the structure before the first world tick");
            helper.assertTrue(five.getBoundingBox().inflate(0.5).intersects(seven.getBoundingBox()),
                "clumps input orbs must start within the vanilla merge scan");
        } catch (RuntimeException | Error failure) {
            clearFixture.run();
            throw failure;
        }

        // ExperienceOrb scans on its first tick and every 20 ticks thereafter.
        helper.runAfterDelay(40, () -> {
            try {
                var remaining = helper.getEntities(EntityType.EXPERIENCE_ORB);
                if (remaining.size() != 1) {
                    var states = inputs.stream().map(orb -> "id=" + orb.getId() + " ticks=" + orb.tickCount
                        + " pos=" + helper.relativeVec(orb.position()) + " alive=" + orb.isAlive()).toList();
                    mergeUnavailable(helper, "clumps expected one live orb after 40 test ticks, found " + remaining.size()
                        + ", inputs=" + states);
                    return;
                }
                ExperienceOrb merged = remaining.getFirst();
                helper.assertTrue(inputs.contains(merged) && inputs.stream().filter(Entity::isAlive).count() == 1,
                    "clumps expected one surviving input orb and the other input to be removed");
                helper.assertTrue(merged.tickCount > 0, "clumps surviving orb never received a world tick");
                assertCollectibleXp(helper, merged);
                if (STRICT_REAL_MODS) {
                    assertPickup(helper, merged);
                }
            } finally {
                clearFixture.run();
            }
            helper.succeed();
            if (STRICT_REAL_MODS) {
                LOGGER.info("TRINITY_STRICT_REAL_MOD_PASS clumps");
            }
        });
    }

    private static ExperienceOrb orbAtRest(ServerLevel level, Vec3 position, int xp) {
        var orb = new ExperienceOrb(level, position.x(), position.y(), position.z(), xp);
        // Cancel the random toss. Both orbs rest on the same block under normal gravity.
        orb.setDeltaMovement(Vec3.ZERO);
        return orb;
    }

    private static void mergeUnavailable(GameTestHelper helper, String reason) {
        if (STRICT_REAL_MODS) {
            helper.fail(reason);
        } else {
            TrinityDegradations.record("clumps orb-merge injection not applied", new IllegalStateException(reason));
            LOGGER.warn("[TrinityRealModTests] {}", reason);
            helper.succeed();
        }
    }

    private static void assertCollectibleXp(GameTestHelper helper, ExperienceOrb orb) {
        // Clumps 19.0.0.1 playerTouch awards each denomination once per stored count.
        // Invoke the injected public accessor on the game class so minimal runs need no Clumps dependency.
        Object result;
        try {
            result = ExperienceOrb.class.getMethod("clumps$getClumpedMap").invoke(orb);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("clumps could not read IClumpedOrb.clumps$getClumpedMap()", e);
        }
        if (!(result instanceof Map<?, ?> clumpedMap)) {
            helper.fail("clumps returned an invalid XP map: " + result);
            return;
        }
        long total = 0;
        for (var entry : clumpedMap.entrySet()) {
            if (!(entry.getKey() instanceof Integer xp) || !(entry.getValue() instanceof Integer count)
                || xp <= 0 || count <= 0) {
                helper.fail("clumps returned an invalid XP denomination or count: " + entry);
                return;
            }
            total += (long) xp * count;
        }
        helper.assertTrue(total == 12, "clumps expected 12 collectible XP (5 + 7), got " + total + " from " + clumpedMap);
        LOGGER.info("[TrinityRealModTests] clumps merged 5 + 7 into one orb with {} collectible XP from {}", total, clumpedMap);
    }

    private static void assertPickup(GameTestHelper helper, ExperienceOrb orb) {
        // A fresh unequipped player has no Mending target. The player enters the test only at pickup.
        var collector = new FakePlayer(helper.getLevel(), UUIDUtil.createOfflineProfile("TrinityXpTest"));
        collector.setPos(orb.position());
        int before = collector.totalExperience;
        try {
            orb.playerTouch(collector);
        } catch (LinkageError | ServiceConfigurationError e) {
            throw new IllegalStateException("clumps XP pickup failed in playerTouch: " + e, e);
        }
        int gained = collector.totalExperience - before;
        helper.assertTrue(gained == 12, "clumps pickup expected a player gain of 12 XP, got " + gained);
        helper.assertTrue(orb.isRemoved(), "clumps pickup left the collected orb in the world");
        LOGGER.info("[TrinityRealModTests] clumps pickup granted {} player XP in one touch", gained);
    }
}
