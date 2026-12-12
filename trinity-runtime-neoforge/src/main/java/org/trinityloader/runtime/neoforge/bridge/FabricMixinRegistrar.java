package org.trinityloader.runtime.neoforge.bridge;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.BootstrapResult;

import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * Registers remapped Fabric mixin configurations with the active Mixin engine.
 *
 * <p>Two registration paths, tried in order:</p>
 * <ol>
 *   <li><b>Deferred</b> (preferred): NeoForge 21.1 FML's
 *       {@code DeferredMixinConfigRegistration.addMixinConfig} queues configs
 *       for registration by {@code FMLMixinPlatformAgent.prepare()}, which
 *       runs while the mixin platform initializes - before game classes load.
 *       This is the timing that makes mixins into early-loaded targets
 *       (TagKey, attachment internals, ...) actually apply.</li>
 *   <li><b>Direct</b> (fallback): the previous
 *       {@code Mixins.addConfiguration} path with the game classloader as
 *       thread-context classloader. Works whenever this registrar runs late
 *       but applies only to not-yet-loaded target classes.</li>
 * </ol>
 */
public final class FabricMixinRegistrar {

    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityMixin");
    private static final String EARLY_QUEUED_CONFIGS_PROPERTY =
        "trinity.earlyMixin.queuedConfigs";

    private FabricMixinRegistrar() {}

    public static int register(BootstrapResult result) {
        int requested = 0;
        int accepted = 0;
        Set<String> configs = new LinkedHashSet<>();
        Map<String, String> configOwner = new java.util.LinkedHashMap<>();
        for (ModMetadata mod : result.mods()) {
            if (mod.type() != ModType.FABRIC) {
                continue;
            }
            for (String config : mod.mixinConfigs()) {
                if (configs.add(config)) {
                    configOwner.put(config, mod.id());
                }
            }
        }
        requested = configs.size();
        Set<String> earlyQueued = EarlyMixinConfigState.parse(
            System.getProperty(EARLY_QUEUED_CONFIGS_PROPERTY));

        // ModLauncher's mixin class provider resolves MIXIN CLASSES (and their
        // referenced helper types) through the THREAD CONTEXT CLASSLOADER at
        // apply time. Fabric mods' classes live in Trinity's game classloader,
        // so the TCCL of every thread that transforms game classes must be able
        // to see them. The game classloader's parent is the transformer layer,
        // so promoting it to TCCL keeps FML classes visible while adding ours.
        ClassLoader gameLoader = result.classLoader();
        int promoted = 0;
        // InnocuousThread (and any security-restricted thread) rejects
        // setContextClassLoader with SecurityException - skip those.
        for (Thread thread : Thread.getAllStackTraces().keySet()) {
            if (thread.getContextClassLoader() == gameLoader) {
                continue;
            }
            try {
                thread.setContextClassLoader(gameLoader);
                promoted++;
            } catch (SecurityException ignored) {
                // Restricted thread; mixin resolution there falls back to its
                // existing TCCL.
            }
        }
        try {
            if (Thread.currentThread().getContextClassLoader() != gameLoader) {
                Thread.currentThread().setContextClassLoader(gameLoader);
                promoted++;
            }
        } catch (SecurityException ignored) {
            // see above
        }
        // New threads inherit the creator's TCCL; the common pools are the main
        // risk (created before us). ForkJoin common pool cannot be reset, but
        // transformations there route back through ModLauncher which uses the
        // TRANSFORMER layer directly - only MIXIN CLASS resolution needs TCCL,
        // and that happens on the transforming thread.
        LOGGER.info("[TrinityMixin] Game classloader promoted to TCCL on {} thread(s)", promoted);

        // The deferred queue (DeferredMixinConfigRegistration) closes when
        // FMLMixinPlatformAgent.prepare() runs - during mixin platform init,
        // BEFORE any mod constructs. From mod-construction time the queue is
        // always closed ("Too late to add mixin configs!"), so the only
        // workable in-mod path is direct registration; early registration
        // requires a pre-mod entrypoint (roadmap: ITransformationService).
        boolean deferred = false;
        if (deferred) {
            // Deferred registration happens on FML's mixin platform agent
            // prepare(), before game classes load; no TCCL juggling needed
            // beyond what the agent does itself, but the resource lookup
            // still flows through the mixin service's TCCL, so set ours.
            ClassLoader gameClassLoader = result.classLoader();
            ClassLoader previousTccl = Thread.currentThread().getContextClassLoader();
            Thread.currentThread().setContextClassLoader(gameClassLoader);
            try {
                for (String config : configs) {
                    try {
                        net.neoforged.fml.loading.mixin.DeferredMixinConfigRegistration
                            .addMixinConfig(config);
                        accepted++;
                        LOGGER.info("[TrinityMixin] Deferred mixin config '{}' queued",
                            config);
                    } catch (Throwable t) {
                        Throwable cause = t.getCause() != null ? t.getCause() : t;
                        LOGGER.warn("[TrinityMixin] Failed to queue mixin config '{}': {}",
                            config, cause.toString(), cause);
                    }
                }
            } finally {
                Thread.currentThread().setContextClassLoader(previousTccl);
            }
            LOGGER.info("[TrinityMixin] Mixin registration (deferred): {} configuration(s) queued",
                accepted);
            return accepted;
        }

        // Direct fallback path.
        ClassLoader gameClassLoader = result.classLoader();
        ClassLoader previousTccl = Thread.currentThread().getContextClassLoader();
        Thread.currentThread().setContextClassLoader(gameClassLoader);
        int skippedEarly = 0;
        try {
            for (String config : configs) {
                if (earlyQueued.contains(config)) {
                    skippedEarly++;
                    LOGGER.info("[TrinityMixin] Skipped early-queued '{}' from mod {}", config, configOwner.get(config));
                    continue;
                }
                try {
                    org.spongepowered.asm.mixin.Mixins.addConfiguration(config);
                    accepted++;
                    LOGGER.info("[TrinityMixin] Registered mixin config '{}' from mod {}",
                        config, configOwner.get(config));
                } catch (Throwable t) {
                    Throwable cause = t.getCause() != null ? t.getCause() : t;
                    LOGGER.warn("[TrinityMixin] Failed to register mixin config '{}': {}",
                        config, cause.toString(), cause);
                }
            }
        } finally {
            Thread.currentThread().setContextClassLoader(previousTccl);
        }
        LOGGER.info("[TrinityMixin] early-queued configuration(s) skipped: {}", skippedEarly);
        LOGGER.info("[TrinityMixin] Mixin registration (direct): {} configuration(s) requested, {} accepted",
            requested, accepted);
        return accepted;
    }
}
