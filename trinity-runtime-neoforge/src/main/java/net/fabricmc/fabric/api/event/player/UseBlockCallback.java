package net.fabricmc.fabric.api.event.player;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.BlockHitResult;

/**
 * Trinity shim of Fabric API's {@code UseBlockCallback}, exposed with Mojang
 * mappings so remapped Fabric mods link against it directly.
 */
public interface UseBlockCallback {
    Event<UseBlockCallback> EVENT = EventFactory.createArrayBacked(UseBlockCallback.class,
        listeners -> (player, level, hand, hitResult) -> {
            for (UseBlockCallback listener : listeners) {
                InteractionResult result = listener.interact(player, level, hand, hitResult);
                if (result != InteractionResult.PASS) {
                    return result;
                }
            }
            return InteractionResult.PASS;
        });

    InteractionResult interact(Player player, Level level, InteractionHand hand, BlockHitResult hitResult);
}
