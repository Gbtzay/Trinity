package net.fabricmc.fabric.api.entity.event.v1;

import net.fabricmc.fabric.api.event.Event;
import net.fabricmc.fabric.api.event.EventFactory;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;

/**
 * Fabric API {@code ServerLivingEntityEvents} shim.
 */
public final class ServerLivingEntityEvents {

    public static final Event<AllowDamage> ALLOW_DAMAGE = EventFactory.createArrayBacked(
        AllowDamage.class,
        callbacks -> (entity, source, amount) -> {
            for (AllowDamage callback : callbacks) {
                if (!callback.allowDamage(entity, source, amount)) {
                    return false;
                }
            }
            return true;
        }
    );

    public static final Event<AfterDamage> AFTER_DAMAGE = EventFactory.createArrayBacked(
        AfterDamage.class,
        callbacks -> (entity, source, baseDamageTaken, damageTaken, blocked) -> {
            for (AfterDamage callback : callbacks) {
                callback.afterDamage(entity, source, baseDamageTaken, damageTaken, blocked);
            }
        }
    );

    public static final Event<AllowDeath> ALLOW_DEATH = EventFactory.createArrayBacked(
        AllowDeath.class,
        callbacks -> (entity, damageSource, damageAmount) -> {
            for (AllowDeath callback : callbacks) {
                if (!callback.allowDeath(entity, damageSource, damageAmount)) {
                    return false;
                }
            }
            return true;
        }
    );

    public static final Event<AfterDeath> AFTER_DEATH = EventFactory.createArrayBacked(
        AfterDeath.class,
        callbacks -> (entity, damageSource) -> {
            for (AfterDeath callback : callbacks) {
                callback.afterDeath(entity, damageSource);
            }
        }
    );

    public static final Event<MobConversion> MOB_CONVERSION = EventFactory.createArrayBacked(
        MobConversion.class,
        callbacks -> (previous, converted, keepEquipment) -> {
            for (MobConversion callback : callbacks) {
                callback.onConversion(previous, converted, keepEquipment);
            }
        }
    );

    private ServerLivingEntityEvents() {}

    @FunctionalInterface
    public interface AllowDamage {
        boolean allowDamage(LivingEntity entity, DamageSource source, float amount);
    }

    @FunctionalInterface
    public interface AfterDamage {
        void afterDamage(LivingEntity entity, DamageSource source, float baseDamageTaken, float damageTaken, boolean blocked);
    }

    @FunctionalInterface
    public interface AllowDeath {
        boolean allowDeath(LivingEntity entity, DamageSource damageSource, float damageAmount);
    }

    @FunctionalInterface
    public interface AfterDeath {
        void afterDeath(LivingEntity entity, DamageSource damageSource);
    }

    @FunctionalInterface
    public interface MobConversion {
        void onConversion(Mob previous, Mob converted, boolean keepEquipment);
    }
}
