package net.fabricmc.fabric.api.event.player;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.EntityHitResult;

/**
 * Trinity shim of Fabric API's {@code AttackEntityCallback} (Mojang mappings).
 * {@code hitResult} may be {@code null}.
 */
public interface AttackEntityCallback {
    Event<AttackEntityCallback> EVENT = EventFactory.createArrayBacked(AttackEntityCallback.class,
        listeners -> (player, level, hand, entity, hitResult) -> {
            for (AttackEntityCallback listener : listeners) {
                InteractionResult result = listener.interact(player, level, hand, entity, hitResult);
                if (result != InteractionResult.PASS) {
                    return result;
                }
            }
            return InteractionResult.PASS;
        });

    InteractionResult interact(Player player, Level level, InteractionHand hand,
        Entity entity, EntityHitResult hitResult);
}
