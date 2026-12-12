package org.trinityloader.runtime.neoforge.locator;

import net.neoforged.neoforgespi.locating.IDependencyLocator;
import net.neoforged.neoforgespi.locating.IDiscoveryPipeline;
import net.neoforged.neoforgespi.locating.IModFile;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.InvocationTargetException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Pre-mod discovery hook for early registration of Fabric mixin configurations.
 * The provider is kept in a standalone service-layer artifact; the remap helper
 * is loaded from Trinity's runtime mod so the service artifact stays small.
 */
public final class TrinityEarlyLocator implements IDependencyLocator {
    private static final Logger LOGGER = LoggerFactory.getLogger("TrinityEarly");
    private static final String RUNTIME_MOD_ID = "trinity";
    private static final String EARLY_SUPPORT_CLASS =
        "org.trinityloader.runtime.neoforge.bridge.EarlyRemapSupport";
    private static final String QUEUED_CONFIGS_PROPERTY = "trinity.earlyMixin.queuedConfigs";

    /** Called once per launch; guards the singleton scan. */
    private static boolean ran;
    private static URLClassLoader runtimeSupportLoader;

    public TrinityEarlyLocator() {
    }

    @Override
    public int getPriority() {
        return LOWEST_SYSTEM_PRIORITY;
    }

    @Override
    public void scanMods(List<IModFile> loadedMods, IDiscoveryPipeline pipeline) {
        if (!Boolean.getBoolean("trinity.earlyMixin")) {
            return;
        }
        if (ran) {
            return;
        }
        ran = true;

        Set<String> fmlModIds = new HashSet<>();
        IModFile runtimeModFile = null;
        Path minecraftJar = null;
        for (IModFile file : loadedMods) {
            if (file.getModFileInfo() == null || file.getModFileInfo().getMods() == null) {
                continue;
            }
            for (var mod : file.getModFileInfo().getMods()) {
                String modId = mod.getModId();
                fmlModIds.add(modId);
                if (RUNTIME_MOD_ID.equals(modId)) {
                    runtimeModFile = file;
                } else if ("minecraft".equals(modId)) {
                    minecraftJar = file.getFilePath();
                }
            }
        }
        if (runtimeModFile == null) {
            LOGGER.warn("[TrinityEarly] runtime mod file was not present during discovery");
            return;
        }

        try {
            earlyRegister(pipeline, runtimeModFile.getFilePath(), fmlModIds, minecraftJar);
        } catch (Throwable t) {
            // Early hook must never break discovery; mod-construction-time
            // registration remains as the fallback path.
            LOGGER.warn("[TrinityEarly] early mixin registration failed, falling back to mod-time: {}",
                t.toString(), t);
        }
    }

    private void earlyRegister(IDiscoveryPipeline pipeline, Path runtimeModPath,
                               Set<String> fmlModIds, Path minecraftJar) throws Exception {
        Path gameDir = net.neoforged.fml.loading.FMLPaths.GAMEDIR.get();
        Path modsDir = gameDir.resolve("mods");
        if (!Files.isDirectory(modsDir)) {
            LOGGER.info("[TrinityEarly] no mods directory at scan time: {}", modsDir);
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
            LOGGER.info("[TrinityEarly] no Fabric mod jars found at scan time");
            return;
        }

        ClassLoader contextLoader = Thread.currentThread().getContextClassLoader();
        if (contextLoader == null) {
            contextLoader = TrinityEarlyLocator.class.getClassLoader();
        }
        URL runtimeUrl = runtimeModPath.toUri().toURL();
        runtimeSupportLoader = new URLClassLoader(
            "TrinityEarlyRuntime", new URL[] {runtimeUrl}, contextLoader);
        Class<?> support = Class.forName(EARLY_SUPPORT_CLASS, true, runtimeSupportLoader);
        LOGGER.info("[TrinityEarly] locator enabled; runtime artifact '{}' with Minecraft {}",
            runtimeModPath.getFileName(), minecraftJar);

        invoke(support, "excludeModIds", new Class<?>[] {Set.class}, fmlModIds);
        invoke(support, "remapAndCollectMixinConfigs", new Class<?>[] {List.class, Path.class, Path.class},
            fabricJars, gameDir, minecraftJar);
        @SuppressWarnings("unchecked")
        List<Path> stagedJars = (List<Path>) invoke(support, "stagedJars", new Class<?>[0]);

        int added = 0;
        for (Path staged : stagedJars) {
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

        @SuppressWarnings("unchecked")
        Map<String, String> configsByOwner = (Map<String, String>) invoke(
            support, "configsByOwner", new Class<?>[0]);
        int queued = 0;
        List<String> queuedConfigs = new ArrayList<>();
        for (Map.Entry<String, String> entry : configsByOwner.entrySet()) {
            try {
                net.neoforged.fml.loading.mixin.DeferredMixinConfigRegistration
                    .addMixinConfig(entry.getKey(), entry.getValue());
                queued++;
                queuedConfigs.add(entry.getKey());
                LOGGER.info("[TrinityEarly] Queued '{}' from mod {}", entry.getKey(), entry.getValue());
            } catch (Throwable t) {
                LOGGER.warn("[TrinityEarly] failed to queue '{}': {}",
                    entry.getKey(), t.toString());
            }
        }
        if (!queuedConfigs.isEmpty()) {
            System.setProperty(QUEUED_CONFIGS_PROPERTY, String.join(";", queuedConfigs));
        }
        LOGGER.info("[TrinityEarly] queued {} mixin configuration(s) into FML's deferred registration (pre-classload)",
            queued);
    }

    private static Object invoke(Class<?> support, String methodName,
                                 Class<?>[] parameterTypes, Object... arguments) throws Exception {
        try {
            return support.getMethod(methodName, parameterTypes).invoke(null, arguments);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof Exception exception) {
                throw exception;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new RuntimeException(cause);
        }
    }

    private static boolean hasFabricManifest(Path jar) {
        try (java.util.zip.ZipFile zip = new java.util.zip.ZipFile(jar.toFile())) {
            return zip.getEntry("fabric.mod.json") != null;
        } catch (Exception e) {
            return false;
        }
    }
}
