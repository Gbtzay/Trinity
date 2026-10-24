package org.trinityloader.runtime.neoforge.bridge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.spongepowered.asm.mixin.Mixins;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.BootstrapResult;

/**
 * Registers remapped Fabric mixin configurations with the active Mixin engine
 * during mod construction, before Minecraft classes are transformed.
 *
 * <p>Note: this covers Fabric mods mixing into Minecraft/NeoForge classes
 * (loaded through ModLauncher, where the active mixin service applies them).
 * Mixins targeting classes inside the Fabric mods themselves are not yet
 * transformed, because Trinity's game class loader sits outside ModLauncher.</p>
 */
public final class FabricMixinRegistrar {

    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityMixin");

    private FabricMixinRegistrar() {}

    public static int register(BootstrapResult result) {
        int requested = 0;
        int accepted = 0;
        // MixinServiceModLauncher resolves config resources through the thread
        // context classloader; Trinity's remapped mod jars are only visible to
        // Trinity's game class loader, so it must be the TCCL here.
        ClassLoader gameClassLoader = result.classLoader();
        ClassLoader previousTccl = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(gameClassLoader);
        try {
            for (ModMetadata mod : result.mods()) {
                if (mod.type() != ModType.FABRIC) {
                    continue;
                }
                for (String config : mod.mixinConfigs()) {
                    requested++;
                    try {
                        Mixins.addConfiguration(config);
                        accepted++;
                        LOGGER.info("[TrinityMixin] Registered mixin config '{}' from mod {}",
                            config, mod.id());
                    } catch (Throwable t) {
                        Throwable cause = t.getCause() != null ? t.getCause() : t;
                        LOGGER.warn("[TrinityMixin] Failed to register mixin config '{}' for mod {}: {}",
                            config, mod.id(), cause.toString(), cause);
                    }
                }
            }
        } finally {
            Thread.currentThread().setContextClassLoader(previousTccl);
        }
        LOGGER.info("[TrinityMixin] Mixin registration: {} configuration(s) requested, {} accepted",
            requested, accepted);
        return accepted;
    }
}
