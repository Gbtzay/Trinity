package org.trinityloader.runtime.neoforge.locator;

import net.neoforged.neoforgespi.locating.IDependencyLocator;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/**
 * Pre-mod discovery hook: registers Fabric mods' mixin configurations with
 * FML's {@code DeferredMixinConfigRegistration} while the mod-file SCAN is
 * still running - before any game class loads.
 *
 * <p>Why a dependency locator: our previous registration point (mod
 * construction, ~19s) ran long after early game classes transformed
 * (ExperienceOrb ~10.6s, measured with -Xlog:class+load). This hook runs
 * during {@code ModDiscoverer.scanMods}, so configs join the deferred queue
 * {@code FMLMixinPlatformAgent.prepare()} drains - the timing Connector
 * achieves with its own locator.</p>
 *
 * <p>What it does NOT do: build classloaders or construct mods. Trinity's
 * bootstrap still owns that at mod construction; this hook only performs the
 * remap (synchronously, cached) and queues mixin configs so the mixin engine
 * can apply them to classes that load later in the same launch.</p>
 *
 * <p>Discovered via {@code META-INF/services} in the Trinity runtime mod jar
 * (same mechanism Connector uses).</p>
 */
public final class TrinityEarlyLocator implements IDependencyLocator {
    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityEarly");

    /** Called once per launch; guards the singleton scan. */
    private static boolean ran;

    public TrinityEarlyLocator() {
    }

    @Override
    public int getPriority() {
        // LOWEST_SYSTEM_PRIORITY mirrors Connector's locator: run after the
        // builtin locators have assembled the candidate list.
        return LOWEST_SYSTEM_PRIORITY;
    }

    @Override
    public void scanMods(List<IModFile> loadedMods, IDiscoveryPipeline pipeline) {
        // WIP guard: the full early-registration chain (staging + deferred queue
        // + scan-time FabricLoader) is under active bring-up. Opt in with
        // -Dtrinity.earlyMixin=true; the default remains the proven
        // mod-construction registration path.
        if (!Boolean.getBoolean("trinity.earlyMixin")) {
            return;
        }
        if (ran) {
            return;
        }
        ran = true;
        // Mod ids already provided by FML-side files (e.g. the remapped fixture
        // shadow) must not be staged again - duplicate packages break module
        // resolution.
        java.util.Set<String> fmlModIds = new java.util.HashSet<>();
        for (IModFile file : loadedMods) {
            if (file.getModFileInfo() != null && file.getModFileInfo().getMods() != null) {
                file.getModFileInfo().getMods().forEach(m -> fmlModIds.add(m.getModId()));
            }
        }
        org.trinityloader.runtime.neoforge.bridge.EarlyRemapSupport.excludeModIds(fmlModIds);
        try {
            earlyRegister(pipeline);
        } catch (Throwable t) {
            // Early hook must never break discovery; mod-construction-time
            // registration remains as the fallback path.
            LOGGER.warn("[TrinityEarly] early mixin registration failed, falling back to mod-time: {}",
                t.toString(), t);
        }
    }

    private void earlyRegister(IDiscoveryPipeline pipeline) throws Exception {
        Path gameDir = locateGameDir();
        Path modsDir = gameDir.resolve("mods");
        if (!Files.isDirectory(modsDir)) {
            return;
        }

        List<Path> fabricJars = new ArrayList<>();
        try (Stream<Path> stream = Files.list(modsDir)) {
            stream.filter(p -> p.getFileName().toString().toLowerCase().endsWith(".jar"))
                .forEach(p -> {
                    if (hasFabricManifest(p)) {
                        fabricJars.add(p);
                    }
                });
        }
        if (fabricJars.isEmpty()) {
            return;
        }

        LOGGER.info("[TrinityEarly] {} Fabric mod jar(s) found at scan time; remapping and queueing mixin configs",
            fabricJars.size());

        // Reuse the runtime's early pipeline pieces. This class is loaded on
        // the FML classpath where the Trinity runtime mod lives, so the
        // bridge classes are reachable directly.
        List<String> configs = org.trinityloader.runtime.neoforge.bridge.EarlyRemapSupport
            .remapAndCollectMixinConfigs(fabricJars, gameDir);

        // Stage the refmap-stripped remapped jars onto the game layer: FML's
        // mixin service loads mixin CLASSES through that layer (TCCL only
        // covers config resources). EarlyRemapSupport exposes the staged paths.
        int added = 0;
        for (Path staged : org.trinityloader.runtime.neoforge.bridge.EarlyRemapSupport.stagedJars()) {
            try {
                pipeline.addPath(staged,
                    net.neoforged.neoforgespi.locating.ModFileDiscoveryAttributes.DEFAULT,
                    net.neoforged.neoforgespi.locating.IncompatibleFileReporting.ERROR);
                added++;
            } catch (Throwable t) {
                LOGGER.warn("[TrinityEarly] could not stage '{}' on the game layer: {}",
                    staged.getFileName(), t.toString());
            }
        }
        LOGGER.info("[TrinityEarly] staged {} remapped jar(s) onto the game layer", added);

        // Queue for FML's DEFERRED registration (drained at mixin platform
        // prepare, after the game layer with our staged jars exists, before
        // game classes transform). Direct registration here would PREPARE the
        // mixin classes eagerly - during scan the game layer is not built yet
        // and game-class references in mixin classes would not resolve.
        int queued = 0;
        for (Map.Entry<String, String> entry : org.trinityloader.runtime.neoforge.bridge.EarlyRemapSupport
                .configsByOwner().entrySet()) {
            try {
                net.neoforged.fml.loading.mixin.DeferredMixinConfigRegistration
                    .addMixinConfig(entry.getKey(), entry.getValue());
                queued++;
            } catch (Throwable t) {
                LOGGER.warn("[TrinityEarly] failed to queue '{}': {}", entry.getKey(), t.toString());
            }
        }
        LOGGER.info("[TrinityEarly] queued {} mixin configuration(s) into FML's deferred registration (pre-classload)",
            queued);
    }

    private static boolean hasFabricManifest(Path jar) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            return zip.getEntry("fabric.mod.json") != null;
        } catch (Exception e) {
            return false;
        }
    }

    private static Path locateGameDir() {
        // Scan time: FMLPaths is initialized before discovery runs.
        return net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
    }
}
