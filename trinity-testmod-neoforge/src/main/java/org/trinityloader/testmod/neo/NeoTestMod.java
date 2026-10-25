package org.trinityloader.testmod.neo;

import io.netty.buffer.Unpooled;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.fabricmc.fabric.api.item.v1.FabricItemSettings;
import net.fabricmc.fabric.api.object.builder.v1.block.FabricBlockSettings;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.registries.RegisterEvent;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Minimal NeoForge test mod: logs lifecycle markers, exercises Trinity's Fabric
 * event shims (tick + server lifecycle callbacks), and halts the dedicated
 * server so the smoke test can assert a clean shutdown.
 */
@Mod(NeoTestMod.MOD_ID)
public final class NeoTestMod {
    public static final String MOD_ID = "trinity_test_neo";
    private static final Logger LOGGER = LoggerFactory.getLogger("NeoTestMod");

    private int ticks;

    /** Fabric-style payload fixture registered exactly like a real mod would. */
    public record PingPayload(int magic) implements CustomPacketPayload {
        public static final CustomPacketPayload.Type<PingPayload> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "ping"));
        public static final StreamCodec<FriendlyByteBuf, PingPayload> CODEC = StreamCodec.ofMember(
            (payload, buf) -> buf.writeInt(payload.magic()),
            buf -> new PingPayload(buf.readInt()));
        @Override
        public Type<? extends CustomPacketPayload> type() {
            return TYPE;
        }
    }

    // Registry-timing spike (conclusion): NeoForge 21.1 freezes all registries
    // BEFORE mod construction, so direct Registry.register from Fabric mods
    // fails at BOTH P1 (mod construction) and P2 (common setup) with
    // "Registry is already frozen". Content bridging therefore requires
    // Trinity to participate in the registration phase itself (early-loading
    // entry, e.g. ITransformationService) plus remap-stage bytecode
    // interception of Registry.register calls into a deferred collector.
    // Kept here as a live regression probe for that future work.
    private static final ResourceLocation SPIKE_ITEM_ID =
        ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "spike_item");
    private static final String SPIKE_OUTCOME_P1;

    static {
        String outcome;
        try {
            Item spikeItem = new Item(new Item.Properties());
            Registry.register(BuiltInRegistries.ITEM, SPIKE_ITEM_ID, spikeItem);
            outcome = "SUCCESS";
        } catch (Throwable t) {
            outcome = "FAILED: " + t;
        }
        SPIKE_OUTCOME_P1 = outcome;
        LOGGER.info("[RegistrySpike] P1 (mod construction) direct Registry.register -> {}", outcome);
    }

    public NeoTestMod(IEventBus modEventBus) {
        // Register through the Fabric API shims (C2S + a receiver), exactly as
        // a real Fabric mod would during static init / entrypoints.
        PayloadTypeRegistry.playC2S().register(PingPayload.TYPE, PingPayload.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(PingPayload.TYPE,
            (payload, context) -> LOGGER.info("[NeoTestMod] Fabric payload received on {}: magic={}",
                PingPayload.TYPE.id(), payload.magic()));
        LOGGER.info("[NeoTestMod] Fabric payload registered: {} (C2S)", PingPayload.TYPE.id());
        // Fabric-style content registration happens in the constructor era for
        // NeoForge-side mods is FROZEN - it must run inside the RegisterEvent
        // window. Done in onRegisterEvent below.
        ItemGroupEvents.modifyEntriesEvent(CreativeModeTabs.INGREDIENTS)
            .register(entries -> {
                if (SHIM_ITEM != null) {
                    entries.accept(SHIM_ITEM.getDefaultInstance());
                }
            });
        LOGGER.info("[NeoTestMod] Content-API shims used: creative tab listener wired");

        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(this::onRegisterEvent);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        modEventBus.addListener(this::onCommonSetup);
        modEventBus.addListener(this::onRegisterEvent);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);

        // Exercise Trinity's Fabric API shims exactly like a Fabric mod would.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ticks == 60) {
                LOGGER.info("[NeoTestMod] Fabric ServerTickEvents.END_SERVER_TICK callback reached (event bridge OK)");
                verifyMixinFixture();
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            LOGGER.info("[NeoTestMod] Fabric ServerLifecycleEvents.SERVER_STARTED callback reached");
            Item spikePresent = BuiltInRegistries.ITEM.get(SPIKE_ITEM_ID);
            LOGGER.info("[RegistrySpike] P1 item lookup at SERVER_STARTED -> {}",
                spikePresent == net.minecraft.world.item.Items.AIR ? "ABSENT (air)" : "PRESENT");
            // Content-bridge acceptance: the Fabric mod registered its item
            // through Trinity during the RegisterEvent window.
            Item fabricItem = BuiltInRegistries.ITEM.get(
                ResourceLocation.fromNamespaceAndPath("trinity_test_fabric", "content_item"));
            LOGGER.info("[NeoTestMod] Fabric content lookup -> {}",
                fabricItem == net.minecraft.world.item.Items.AIR ? "ABSENT" : "PRESENT (" + fabricItem + ")");
            // Outbound proof: encode a Fabric payload through its Fabric codec
            // and send via the bridge channel (no players on an idle server,
            // but the encode/send path runs end to end).
            FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
            PingPayload.CODEC.encode(buf, new PingPayload(0xC0FFEE));
            net.neoforged.neoforge.network.PacketDistributor.sendToAllPlayers(
                org.trinityloader.runtime.neoforge.bridge.TrinityNetworkingRuntime.bridgePayload(
                    PingPayload.TYPE.id(), buf));
            LOGGER.info("[NeoTestMod] Bridge payload sent to all players (outbound path OK)");
        });
    }

    /**
     * P2 probe: the intermediary mixin fixture injects into {@code ItemStack#getCount}.
     * Acceptance uses Mixin's own registry: if the remapped artifact was applied,
     * {@code Mixins.getMixinsForClass} reports an active mixin for the target.
     */
    private void verifyMixinFixture() {
        // An idle server may never call getCount; force one invocation so the
        // injected HEAD callback fires.
        new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE).getCount();
        try {
            Class<?> mixins = Class.forName("org.spongepowered.asm.mixin.Mixins");
            java.lang.reflect.Method getMixinsForClass = mixins.getMethod("getMixinsForClass", String.class);

            Object configs = mixins.getMethod("getConfigs").invoke(null);
            LOGGER.info("[NeoTestMod] Mixin configs processed by engine: {}", configs);

            for (String name : new String[] {
                "net/minecraft/world/item/ItemStack", "net.minecraft.world.item.ItemStack"}) {
                java.util.Set<?> active = (java.util.Set<?>) getMixinsForClass.invoke(null, name);
                if (!active.isEmpty()) {
                    LOGGER.info("[NeoTestMod] Mixin fixture VERIFIED: {} mixin(s) active on ItemStack ({})",
                        active.size(), name);
                    return;
                }
            }
            LOGGER.warn("[NeoTestMod] Mixin fixture NOT applied: no mixins registered for ItemStack");
        } catch (ReflectiveOperationException e) {
            LOGGER.warn("[NeoTestMod] Mixin fixture check failed: {}", e.toString());
        }
    }

    /**
     * Registry-timing spike v2: the RegisterEvent dispatch window (after mod
     * construction, before common setup) is the one phase NeoForge's own mods
     * write registries in. Probes whether direct Registry.register works there,
     * both into the dispatching registry (ITEM) and across registries (BLOCK,
     * SOUND_EVENT). If all succeed, Trinity can simply move Fabric common init
     * into this window instead of an early-loading service.
     */
    private boolean registerSpikeDone = false;

    private static Item SHIM_ITEM;
    private static Block SHIM_BLOCK;

    private boolean shimRegistered = false;

    private void onRegisterEvent(RegisterEvent event) {
        if (!shimRegistered && event.getRegistryKey() == net.minecraft.core.registries.Registries.ITEM) {
            shimRegistered = true;
            // Fabric-style content registration inside the open registry window.
            try {
                SHIM_ITEM = new Item(new FabricItemSettings());
                Registry.register(BuiltInRegistries.ITEM,
                    ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "shim_item"), SHIM_ITEM);
                SHIM_BLOCK = new Block(FabricBlockSettings.create().strength(1.5f).requiresTool());
                Registry.register(BuiltInRegistries.BLOCK,
                    ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "shim_block"), SHIM_BLOCK);
                LOGGER.info("[NeoTestMod] Content-API shims used: shim_item/shim_block registered in window");
            } catch (Throwable t) {
                LOGGER.error("[NeoTestMod] Content-API shim registration failed: {}", t.toString());
            }
        }
        if (registerSpikeDone || event.getRegistryKey() != net.minecraft.core.registries.Registries.ITEM) {
            return;
        }
        registerSpikeDone = true;
        String item, block, sound;
        try {
            Registry.register(BuiltInRegistries.ITEM, SPIKE_ITEM_ID, new Item(new Item.Properties()));
            item = "SUCCESS";
        } catch (Throwable t) {
            item = "FAILED: " + t;
        }
        try {
            Registry.register(BuiltInRegistries.BLOCK,
                ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "spike_block"),
                new Block(BlockBehaviour.Properties.of()));
            block = "SUCCESS";
        } catch (Throwable t) {
            block = "FAILED: " + t;
        }
        try {
            Registry.register(BuiltInRegistries.SOUND_EVENT,
                ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "spike_sound"),
                SoundEvent.createVariableRangeEvent(
                    ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "spike_sound")));
            sound = "SUCCESS";
        } catch (Throwable t) {
            sound = "FAILED: " + t;
        }
        LOGGER.info("[RegistrySpike] RegisterEvent(ITEM): item={}, block={}, sound={}", item, block, sound);
    }

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() -> {
            LOGGER.info("[NeoTestMod] FMLCommonSetupEvent reached (NeoForge mod bus P2)");
            // Registry-timing spike (P2): the exact timing Fabric onInitialize
            // gets through Trinity today.
            try {
                Item duplicate = new Item(new Item.Properties());
                Registry.register(BuiltInRegistries.ITEM,
                    ResourceLocation.fromNamespaceAndPath("trinity_test_neo", "spike_item_p2"), duplicate);
                LOGGER.info("[RegistrySpike] P2 (common setup) direct Registry.register -> SUCCESS");
            } catch (Throwable t) {
                LOGGER.info("[RegistrySpike] P2 (common setup) direct Registry.register -> FAILED: {}", t.toString());
            }
        });
    }

    private void onServerTick(ServerTickEvent.Post event) {
        // Never halt a GameTestServer: the functional acceptance tests own
        // that server's lifecycle and stop it themselves.
        if (Boolean.getBoolean("neoforge.gameTestServer")) {
            return;
        }
        ticks++;
        if (ticks == 120) {
            LOGGER.info("[NeoTestMod] 120 ticks reached, halting dedicated server");
            event.getServer().halt(false);
        }
    }
}
