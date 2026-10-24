package net.fabricmc.fabric.api.event.player;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;

/**
 * Trinity shim of Fabric API's {@code PlayerBlockBreakEvents} (Mojang mappings).
 * {@code BEFORE} listeners returning {@code false} cancel the break;
 * {@code blockEntity} may be {@code null}.
 */
public final class PlayerBlockBreakEvents {
    private PlayerBlockBreakEvents() {}

    public interface Before {
        boolean beforeBlockBreak(Level level, Player player, BlockPos pos,
            BlockState state, BlockEntity blockEntity);
    }

    public interface After {
        void afterBlockBreak(Level level, Player player, BlockPos pos,
            BlockState state, BlockEntity blockEntity);
    }

    public interface Canceled {
        void onBlockBreakCanceled(Level level, Player player, BlockPos pos,
            BlockState state, BlockEntity blockEntity);
    }

    public static final Event<Before> BEFORE = EventFactory.createArrayBacked(Before.class,
        listeners -> (level, player, pos, state, blockEntity) -> {
            for (Before listener : listeners) {
                if (!listener.beforeBlockBreak(level, player, pos, state, blockEntity)) {
                    return false;
                }
            }
            return true;
        });

    public static final Event<After> AFTER = EventFactory.createArrayBacked(After.class,
        listeners -> (level, player, pos, state, blockEntity) -> {
            for (After listener : listeners) {
                listener.afterBlockBreak(level, player, pos, state, blockEntity);
            }
        });

    public static final Event<Canceled> CANCELED = EventFactory.createArrayBacked(Canceled.class,
        listeners -> (level, player, pos, state, blockEntity) -> {
            for (Canceled listener : listeners) {
                listener.onBlockBreakCanceled(level, player, pos, state, blockEntity);
            }
        });
}
