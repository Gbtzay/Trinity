package org.trinityloader.testmod.neo;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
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

    public NeoTestMod(IEventBus modEventBus) {
        modEventBus.addListener(this::onCommonSetup);
        NeoForge.EVENT_BUS.addListener(this::onServerTick);

        // Exercise Trinity's Fabric API shims exactly like a Fabric mod would.
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (ticks == 60) {
                LOGGER.info("[NeoTestMod] Fabric ServerTickEvents.END_SERVER_TICK callback reached (event bridge OK)");
                verifyMixinFixture();
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(server ->
            LOGGER.info("[NeoTestMod] Fabric ServerLifecycleEvents.SERVER_STARTED callback reached"));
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

    private void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(() ->
            LOGGER.info("[NeoTestMod] FMLCommonSetupEvent reached (NeoForge mod bus P2)"));
    }

    private void onServerTick(ServerTickEvent.Post event) {
        ticks++;
        if (ticks == 120) {
            LOGGER.info("[NeoTestMod] 120 ticks reached, halting dedicated server");
            event.getServer().halt(false);
        }
    }
}
