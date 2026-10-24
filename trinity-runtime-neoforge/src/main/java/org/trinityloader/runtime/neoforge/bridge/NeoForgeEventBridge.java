package org.trinityloader.runtime.neoforge.bridge;

import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.event.player.AttackEntityCallback;
import net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents;
import net.fabricmc.fabric.api.event.player.UseBlockCallback;
import net.fabricmc.fabric.api.event.player.UseItemCallback;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Forwards NeoForge game-bus events into the Fabric API callback shims.
 * A non-{@code PASS} result from a Fabric listener cancels the underlying
 * NeoForge event with that result.
 */
public final class NeoForgeEventBridge {

    private static final org.slf4j.Logger LOGGER =
        org.slf4j.LoggerFactory.getLogger("Trinity");

    /** Degradations already printed by an earlier summary (P4). */
    private static volatile int degradationsPrinted;

    /** Marks everything recorded so far as printed (called by the P4 summary). */
    public static void syncDegradationCursor() {
        degradationsPrinted = org.trinityloader.core.TrinityDegradations.count();
    }

    private NeoForgeEventBridge() {}

    public static void registerAll() {
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onRightClickBlock);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onRightClickItem);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onAttackEntity);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onBlockBreak);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onServerTickPre);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onServerTickPost);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onServerStarting);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onServerStarted);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onServerStopping);
        NeoForge.EVENT_BUS.addListener(NeoForgeEventBridge::onServerStopped);
    }

    private static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        InteractionResult result = UseBlockCallback.EVENT.invoker().interact(
            event.getEntity(), event.getLevel(), event.getHand(), event.getHitVec());
        if (result != InteractionResult.PASS) {
            event.setCancellationResult(result);
            event.setCanceled(true);
        }
    }

    private static void onRightClickItem(PlayerInteractEvent.RightClickItem event) {
        InteractionResultHolder<ItemStack> result = UseItemCallback.EVENT.invoker().interact(
            event.getEntity(), event.getLevel(), event.getHand());
        if (result.getResult() != InteractionResult.PASS) {
            event.setCancellationResult(result.getResult());
            event.setCanceled(true);
        }
    }

    private static void onAttackEntity(AttackEntityEvent event) {
        Level level = event.getEntity().level();
        InteractionHand hand = event.getEntity().getUsedItemHand();
        InteractionResult result = AttackEntityCallback.EVENT.invoker().interact(
            event.getEntity(), level, hand, event.getTarget(), null);
        if (result != InteractionResult.PASS) {
            event.setCanceled(true);
        }
    }

    private static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof Level level)) {
            return;
        }
        // Fabric's AFTER event has no precise NeoForge counterpart; only BEFORE is bridged.
        boolean proceed = PlayerBlockBreakEvents.BEFORE.invoker().beforeBlockBreak(
            level, event.getPlayer(), event.getPos(), event.getState(), null);
        if (!proceed) {
            event.setCanceled(true);
        }
    }

    private static void onServerTickPre(ServerTickEvent.Pre event) {
        ServerTickEvents.START_SERVER_TICK.invoker().onStartTick(event.getServer());
    }

    private static void onServerTickPost(ServerTickEvent.Post event) {
        ServerTickEvents.END_SERVER_TICK.invoker().onEndTick(event.getServer());
    }

    private static void onServerStarting(ServerStartingEvent event) {
        ServerLifecycleEvents.SERVER_STARTING.invoker().onServerStarting(event.getServer());
    }

    private static void onServerStarted(ServerStartedEvent event) {
        ServerLifecycleEvents.SERVER_STARTED.invoker().onServerStarted(event.getServer());
        // After the last fabric listener dispatch of the launch: surface
        // degradations that surfaced later than the P4 summary.
        var details = org.trinityloader.core.TrinityDegradations.details();
        for (int i = degradationsPrinted; i < details.size(); i++) {
            LOGGER.warn("[Trinity] degraded: {}", details.get(i));
        }
        int total = org.trinityloader.core.TrinityDegradations.count();
        if (total > degradationsPrinted) {
            LOGGER.warn("[Trinity] Fabric shim degradations total: {} (isolated; launch continued)", total);
        }
        degradationsPrinted = total;
    }

    private static void onServerStopping(ServerStoppingEvent event) {
        ServerLifecycleEvents.SERVER_STOPPING.invoker().onServerStopping(event.getServer());
    }

    private static void onServerStopped(ServerStoppedEvent event) {
        ServerLifecycleEvents.SERVER_STOPPED.invoker().onServerStopped(event.getServer());
    }
}
