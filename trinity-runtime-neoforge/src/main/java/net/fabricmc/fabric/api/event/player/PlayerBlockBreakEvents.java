package net.fabricmc.fabric.api.event.player;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import org.trinityloader.core.TrinityDegradations;

/**
 * Trinity shim of Fabric API's {@code PlayerBlockBreakEvents} (Mojang mappings).
 * {@code BEFORE} listeners returning {@code false} cancel the break;
 * {@code blockEntity} may be {@code null}. Listener dispatch is fault-isolated
 * on {@link LinkageError}.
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
                try {
                    if (!listener.beforeBlockBreak(level, player, pos, state, blockEntity)) {
                        return false;
                    }
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName()
                        + " on PlayerBlockBreakEvents.BEFORE", e);
                }
            }
            return true;
        });

    public static final Event<After> AFTER = EventFactory.createArrayBacked(After.class,
        listeners -> (level, player, pos, state, blockEntity) -> {
            for (After listener : listeners) {
                try {
                    listener.afterBlockBreak(level, player, pos, state, blockEntity);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName()
                        + " on PlayerBlockBreakEvents.AFTER", e);
                }
            }
        });

    public static final Event<Canceled> CANCELED = EventFactory.createArrayBacked(Canceled.class,
        listeners -> (level, player, pos, state, blockEntity) -> {
            for (Canceled listener : listeners) {
                try {
                    listener.onBlockBreakCanceled(level, player, pos, state, blockEntity);
                } catch (LinkageError e) {
                    TrinityDegradations.record("listener " + listener.getClass().getName()
                        + " on PlayerBlockBreakEvents.CANCELED", e);
                }
            }
        });
}
