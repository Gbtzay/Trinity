package org.trinityloader.runtime.neoforge.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.discovery.resolver.DependencyResolver;
import org.trinityloader.discovery.scanner.FabricMetadataScanner;
import org.trinityloader.remapper.cache.RemapCacheManager;
import org.trinityloader.remapper.engine.TrinityRemapEngine;
import org.trinityloader.remapper.mixin.MixinRemapProcessor;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

/**
 * Scan-time remap support for {@link org.trinityloader.runtime.neoforge.locator.TrinityEarlyLocator}:
 * runs the cached remap pipeline over the Fabric mod jars so the mixin configs
 * (and the remapped mixin classes behind them) exist before any game class
 * loads, then exposes per-owner mixin config names for deferred registration.
 *
 * <p>Shares the on-disk cache with the mod-construction bootstrap
 * (RemapCacheManager keyed identically), so the later pass reuses these jars
 * instead of remapping again.</p>
 */
public final class EarlyRemapSupport {
    private static final Map<String, String> CONFIGS_BY_OWNER = new LinkedHashMap<>();

    private EarlyRemapSupport() {}

    /** @return mixin configs of all remapped Fabric mods (config -> owning modid) */
    public static Map<String, String> configsByOwner() {
        return CONFIGS_BY_OWNER;
    }

    /** Remapped mixin-stage jars of the last {@link #remapAndCollectMixinConfigs} run. */
    private static final List<Path> MIXIN_JARS = new ArrayList<>();

    /** Staged (refmap-stripped, GAMELIBRARY-manifested) copies for the game layer. */
    private static final List<Path> STAGED_JARS = new ArrayList<>();

    public static List<Path> mixinJars() {
        return MIXIN_JARS;
    }

    public static List<Path> stagedJars() {
        return STAGED_JARS;
    }

    /**
     * Removes the {@code refmap} key from a mixin config: our remap pipeline has
     * already fully remapped mixin classes to runtime names, and the engine's
     * refmap lookups (yarn keys) would otherwise miss and abort @Shadow
     * resolution during APPLY.
     */
    private static byte[] stripRefmap(byte[] configJson) {
        try {
            var obj = com.google.gson.JsonParser
                .parseString(new String(configJson, java.nio.charset.StandardCharsets.UTF_8))
                .getAsJsonObject();
            obj.remove("refmap");
            return obj.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            return configJson;
        }
    }

    /** Mod ids that must not be staged (already owned by FML-side files). */
    private static final java.util.Set<String> EXCLUDED = new java.util.HashSet<>();

    public static void excludeModIds(java.util.Set<String> modIds) {
        EXCLUDED.clear();
        EXCLUDED.addAll(modIds);
    }

    /** Exact id, or an FML-side remapped twin (id + suffix) owns the packages. */
    private static boolean isExcluded(String modId) {
        for (String fmlId : EXCLUDED) {
            if (fmlId.equals(modId) || fmlId.startsWith(modId + "_")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Copies each remapped mixin jar to a staging name with an
     * {@code FMLModType=GAMELIBRARY} manifest so FML accepts it onto the game
     * layer (plain jars without a mod manifest are dropped by the pipeline).
     */
    public static List<Path> stageAsGameLibraries(Path workDir) throws Exception {
        List<Path> staged = new ArrayList<>();
        for (Path jar : MIXIN_JARS) {
            Path stagedJar = workDir.resolve("early-" + jar.getFileName().toString());
            if (!Files.exists(stagedJar)) {
                java.util.zip.ZipFile src = new java.util.zip.ZipFile(jar.toFile());
                var manifest = new java.util.jar.Manifest();
                try (var is = src.getInputStream(
                        new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"))) {
                    if (is != null) {
                        manifest.read(is);
                    }
                } catch (Exception ignored) {
                    // no manifest - start fresh
                }
                manifest.getMainAttributes().putValue("FMLModType", "GAMELIBRARY");
                try (var out = new java.util.zip.ZipOutputStream(Files.newOutputStream(stagedJar))) {
                    out.putNextEntry(new java.util.zip.ZipEntry("META-INF/MANIFEST.MF"));
                    manifest.write(out);
                    out.closeEntry();
                    var entries = src.entries();
                    while (entries.hasMoreElements()) {
                        var e = entries.nextElement();
                        if (e.isDirectory() || "META-INF/MANIFEST.MF".equals(e.getName())) {
                            continue;
                        }
                        byte[] data;
                        try (var in = src.getInputStream(e)) {
                            data = in.readAllBytes();
                        }
                        // Both plural (X.mixins.json) and singular
                        // (X.mixin.json, e.g. ferritecore) config names exist.
                        if (e.getName().endsWith(".mixins.json")
                                || e.getName().endsWith(".mixin.json")) {
                            data = stripRefmap(data);
                        }
                        out.putNextEntry(e);
                        out.write(data);
                        out.closeEntry();
                    }
                } finally {
                    src.close();
                }
            }
            staged.add(stagedJar);
        }
        return staged;
    }

    /**
     * Remaps the given Fabric mod jars through the cached pipeline and collects
     * their mixin configs. Idempotent per launch.
     */
    public static List<String> remapAndCollectMixinConfigs(List<Path> fabricJars, Path gameDir) throws Exception {
        // Mixin plugins and config classes static-initialize during EARLY mixin
        // application and commonly call FabricLoader.getInstance() (ferritecore
        // reads its config dir). Install a scan-time instance before any mixin
        // work; the full shim (with resolved metadata) replaces it at mod
        // construction without disturbing already-captured state.
        try {
            if (net.fabricmc.loader.api.FabricLoader.getInstance() == null) {
                net.fabricmc.loader.api.FabricLoader.setInstance(
                    new org.trinityloader.runtime.neoforge.loader.TrinityLoaderImpl(
                        net.fabricmc.api.EnvType.SERVER, gameDir));
            }
        } catch (Throwable t) {
            System.err.println("[TrinityEarly] scan-time FabricLoader install failed: " + t);
        }
        System.err.println("[TrinityEarly] FabricLoader after install: "
            + net.fabricmc.loader.api.FabricLoader.getInstance()
            + " loaded by " + net.fabricmc.loader.api.FabricLoader.class.getClassLoader());

        Path cacheDir = gameDir.resolve(".trinity").resolve("cache");
        Path workDir = cacheDir.resolve("work");

        String mappingIdentity;
        try {
            org.trinityloader.remapper.engine.BuiltinMappingResolver.getOrExtractMapping("1.21.1");
            mappingIdentity = org.trinityloader.remapper.engine.BuiltinMappingResolver.mappingSignature();
        } catch (Exception e) {
            mappingIdentity = "unresolved";
        }
        // Must match TrinityBootstrap's cache identity so both passes share jars.
        String cacheVersion = org.trinityloader.core.TrinityBootstrap.DEFAULT_TRINITY_VERSION
            + "+r" + org.trinityloader.core.TrinityBootstrap.REMAP_ENGINE_REVISION
            + "+" + mappingIdentity
            + "+" + classpathFingerprint(gameDir);
        RemapCacheManager remapCache = new RemapCacheManager(cacheDir, cacheVersion);

        List<Path> intermediaryJars = IntermediaryClasspathProvider.provide(cacheDir);
        TrinityRemapEngine remapEngine = new TrinityRemapEngine().withClasspathJars(intermediaryJars);
        TinyMappingIndex index = TinyMappingIndex.load(
            org.trinityloader.remapper.engine.BuiltinMappingResolver.getOrExtractMapping("1.21.1"));

        FabricMetadataScanner scanner = new FabricMetadataScanner();
        List<ModMetadata> resolved = new DependencyResolver(
            org.trinityloader.core.TrinityBootstrap.DEFAULT_TRINITY_VERSION,
            org.trinityloader.core.TrinityBootstrap.DEFAULT_MINECRAFT_VERSION)
            .resolve(fabricJars.stream().map(scanner::scan).flatMap(java.util.Optional::stream).toList());

        List<String> configs = new ArrayList<>();
        for (ModMetadata mod : resolved) {
            if (mod.type() != ModType.FABRIC || mod.mixinConfigs().isEmpty()) {
                continue;
            }
            if (isExcluded(mod.id())) {
                continue;
            }
            Path remapped = remapCache.getOrCreateRemappedJar(mod.sourceFile(), mod, remapEngine);
            Path mixinJar = applyMixinRemap(mod, remapped, workDir, index);
            if (mixinJar != null) {
                MIXIN_JARS.add(mixinJar);
            }
            for (String config : mod.mixinConfigs()) {
                CONFIGS_BY_OWNER.put(config, mod.id());
                configs.add(config);
            }
        }
        // The FML mixin service resolves config RESOURCES via the TCCL. Point
        // it at the STAGED copies (refmap-stripped) - the work jars still carry
        // refmaps whose yarn keys would abort @Shadow resolution at APPLY.
        List<Path> stagedJars = stageAsGameLibraries(cacheDir.resolve("gamelib"));
        STAGED_JARS.clear();
        STAGED_JARS.addAll(stagedJars);
        List<java.net.URL> stagedUrls = new ArrayList<>();
        for (Path staged : stagedJars) {
            stagedUrls.add(staged.toUri().toURL());
        }
        if (!stagedUrls.isEmpty()) {
            ClassLoader mixinLoader = new java.net.URLClassLoader(
                "TrinityEarlyMixins",
                stagedUrls.toArray(java.net.URL[]::new),
                EarlyRemapSupport.class.getClassLoader());
            for (Thread thread : Thread.getAllStackTraces().keySet()) {
                try {
                    thread.setContextClassLoader(mixinLoader);
                } catch (SecurityException ignored) {
                    // InnocuousThread et al.
                }
            }
            Thread.currentThread().setContextClassLoader(mixinLoader);
            org.slf4j.LoggerFactory.getLogger("TrinityEarly").info(
                "[TrinityEarly] TCCL now {} ({} staged jar(s) visible)",
                Thread.currentThread().getContextClassLoader().getName(), stagedUrls.size());
            try (var probe = Thread.currentThread().getContextClassLoader()
                    .getResourceAsStream("appleskin.mixins.json")) {
                org.slf4j.LoggerFactory.getLogger("TrinityEarly").info(
                    "[TrinityEarly] config resource probe: {}", probe != null ? "READABLE" : "null");
            }
        }
        return configs;
    }

    private static Path applyMixinRemap(ModMetadata mod, Path remappedJar, Path workDir,
                                        TinyMappingIndex index) {
        try {
            if (mod.mixinConfigs().isEmpty()) {
                return remappedJar;
            }
            Files.createDirectories(workDir);
            String sha = RemapCacheManager.computeSha256(remappedJar);
            Path output = workDir.resolve(
                sanitize(mod.id()) + "-" + sanitize(mod.version()) + "-"
                    + sha.substring(0, 16) + "-mixin.jar");
            if (!Files.exists(output)) {
                new MixinRemapProcessor().apply(remappedJar, output, index);
            }
            return output;
        } catch (Exception e) {
            System.err.println("[TrinityEarly] Mixin remap failed for " + mod.id() + ": " + e);
            return remappedJar;
        }
    }

    /** The game classloader once the runtime constructed it; null before that. */
    private static org.trinityloader.core.TrinityClassLoader gameClassLoader() {
        var loader = net.fabricmc.loader.api.FabricLoader.getInstance();
        // FabricLoader shim instance exists only after bootstrap; at scan time
        // there is no game classloader yet. Mixin classes live in jars we can
        // still hand to the engine through the TCCL the registrar promotes
        // later; the deferred configs only need NAMES at this point.
        return null;
    }

    /** Mirrors TrinityBootstrap.remapClasspathFingerprint (private there). */
    private static String classpathFingerprint(Path gameDir) {
        List<Path> jars = IntermediaryClasspathProvider.provide(
            gameDir.resolve(".trinity").resolve("cache"));
        if (jars.isEmpty()) {
            return "noclasspath";
        }
        StringBuilder fingerprint = new StringBuilder();
        for (Path jar : jars) {
            try {
                fingerprint.append(jar.getFileName()).append(':')
                    .append(Files.size(jar)).append(':')
                    .append(Files.getLastModifiedTime(jar).toMillis()).append(';');
            } catch (Exception e) {
                fingerprint.append(jar.getFileName()).append(":unreadable;");
            }
        }
        return Integer.toHexString(fingerprint.toString().hashCode());
    }

    private static String sanitize(String value) {
        return value == null || value.isBlank() ? "unknown" : value.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
