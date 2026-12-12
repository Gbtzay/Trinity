package net.fabricmc.fabric.api.entity.event.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;

/**
 * Fabric API {@code ServerPlayerEvents} shim.
 */
public final class ServerPlayerEvents {

    public static final Event<CopyFrom> COPY_FROM = EventFactory.createArrayBacked(
        CopyFrom.class,
        callbacks -> (oldPlayer, newPlayer, alive) -> {
            for (CopyFrom callback : callbacks) {
                callback.copyFromPlayer(oldPlayer, newPlayer, alive);
            }
        }
    );

    public static final Event<AfterRespawn> AFTER_RESPAWN = EventFactory.createArrayBacked(
        AfterRespawn.class,
        callbacks -> (oldPlayer, newPlayer, alive) -> {
            for (AfterRespawn callback : callbacks) {
                callback.afterRespawn(oldPlayer, newPlayer, alive);
            }
        }
    );

    public static final Event<Join> JOIN = EventFactory.createArrayBacked(
        Join.class,
        callbacks -> player -> {
            for (Join callback : callbacks) {
                callback.onJoin(player);
            }
        }
    );

    public static final Event<Leave> LEAVE = EventFactory.createArrayBacked(
        Leave.class,
        callbacks -> player -> {
            for (Leave callback : callbacks) {
                callback.onLeave(player);
            }
        }
    );

    public static final Event<AllowDeath> ALLOW_DEATH = EventFactory.createArrayBacked(
        AllowDeath.class,
        callbacks -> (player, damageSource, damageAmount) -> {
            for (AllowDeath callback : callbacks) {
                if (!callback.allowDeath(player, damageSource, damageAmount)) {
                    return false;
                }
            }
            return true;
        }
    );

    private ServerPlayerEvents() {}

    @FunctionalInterface
    public interface CopyFrom {
        void copyFromPlayer(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean alive);
    }

    @FunctionalInterface
    public interface AfterRespawn {
        void afterRespawn(ServerPlayer oldPlayer, ServerPlayer newPlayer, boolean alive);
    }

    @FunctionalInterface
    public interface Join {
        void onJoin(ServerPlayer player);
    }

    @FunctionalInterface
    public interface Leave {
        void onLeave(ServerPlayer player);
    }

    @FunctionalInterface
    public interface AllowDeath {
        boolean allowDeath(ServerPlayer player, DamageSource damageSource, float damageAmount);
    }
}
