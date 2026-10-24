package net.fabricmc.fabric.api.event.player;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResultHolder;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import org.trinityloader.core.TrinityDegradations;

/**
 * Trinity shim of Fabric API's {@code UseItemCallback} (Mojang mappings).
 * Listener dispatch is fault-isolated on {@link LinkageError}.
 */
public interface UseItemCallback {
    Event<UseItemCallback> EVENT = EventFactory.createArrayBacked(UseItemCallback.class,
        listeners -> (player, level, hand) -> {
            for (UseItemCallback listener : listeners) {
                try {
                    InteractionResultHolder<ItemStack> result = listener.interact(player, level, hand);
                    if (result.getResult() != net.minecraft.world.InteractionResult.PASS) {
                        return result;
                    }
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName()
                        + " on UseItemCallback.EVENT", e);
                }
            }
            return InteractionResultHolder.pass(ItemStack.EMPTY);
        });

    InteractionResultHolder<ItemStack> interact(Player player, Level level, InteractionHand hand);
}
