package org.trinityloader.runtime.neoforge.bridge;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.discovery.nested.NestedJarExtractor;
import org.trinityloader.discovery.resolver.DependencyResolver;
import org.trinityloader.discovery.scanner.FabricMetadataScanner;
import org.trinityloader.remapper.accesswidener.AccessWidener;
import org.trinityloader.remapper.accesswidener.AccessWidenerProcessor;
import org.trinityloader.remapper.accesswidener.AccessWidenerToAccessTransformer;
import org.trinityloader.remapper.cache.RemapCacheManager;
import org.trinityloader.remapper.engine.TrinityRemapEngine;
import org.trinityloader.core.TrinityBootstrap;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

/**
 * Scan-time remap support for the locator in FML's service layer:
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

    /** Copies with FML library manifests for the game layer. */
    private static final List<Path> STAGED_JARS = new ArrayList<>();

    public static List<Path> mixinJars() {
        return MIXIN_JARS;
    }

    public static List<Path> stagedJars() {
        return STAGED_JARS;
    }

    /** Mod ids that must not be staged (already owned by FML-side files). */
    private static final java.util.Set<String> EXCLUDED = new java.util.HashSet<>();

    /**
     * Nested Fabric API sub-modules that have zero package overlap with Trinity
     * shims and require early mixin registration before Minecraft classes load.
     */
    private static final Set<String> EARLY_NESTED_MIXIN_MODS = Set.of(
        "fabric-data-attachment-api-v1",
        "fabric-convention-tags-v2"
    );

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
        return stageAsGameLibraries(MIXIN_JARS, workDir);
    }

    static List<Path> stageAsGameLibraries(List<Path> mixinJars, Path workDir) throws Exception {
        Files.createDirectories(workDir);
        List<Path> staged = new ArrayList<>();
        for (Path jar : mixinJars) {
            Path stagedJar = workDir.resolve("early-" + jar.getFileName().toString());
            if (!Files.isRegularFile(stagedJar)) {
                Path temp = Files.createTempFile(workDir, ".gamelib-", ".jar");
                try {
                    writeGameLibrary(jar, temp);
                    try {
                        Files.move(temp, stagedJar, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                            java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                        Files.move(temp, stagedJar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                } finally {
                    Files.deleteIfExists(temp);
                }
            }
            staged.add(stagedJar);
        }
        return staged;
    }

    /**
     * Writes a cached synthetic {@code lowcodefml} mod jar carrying the merged
     * {@code META-INF/accesstransformer.cfg} generated from Fabric access wideners.
     */
    static Path stageAccessTransformerMod(List<String> atLines, Path workDir) throws Exception {
        if (atLines == null || atLines.isEmpty()) {
            return null;
        }
        Files.createDirectories(workDir);
        String content = String.join("\n", atLines) + "\n";
        String hash = HexFormat.of().formatHex(
            MessageDigest.getInstance("SHA-256").digest(content.getBytes(StandardCharsets.UTF_8))
        ).substring(0, 16);
        Path atJar = workDir.resolve("trinity-early-at-" + hash + ".jar");
        if (!Files.isRegularFile(atJar)) {
            Path temp = Files.createTempFile(workDir, ".early-at-", ".jar");
            try {
                writeAccessTransformerModJar(content, temp);
                try {
                    Files.move(temp, atJar, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                    Files.move(temp, atJar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        return atJar;
    }

    private static void writeAccessTransformerModJar(String atContent, Path target) throws java.io.IOException {
        var manifest = new java.util.jar.Manifest();
        manifest.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("Automatic-Module-Name", "trinity.early.at");
        String modsToml = """
            modLoader="lowcodefml"
            loaderVersion="[1,)"
            license="All Rights Reserved"

            [[mods]]
            modId="trinity_early_at"
            version="1.0.0"
            displayName="Trinity Early Access Transformers"

            [[accessTransformers]]
            file="META-INF/accesstransformer.cfg"
            """;
        try (var out = new java.util.jar.JarOutputStream(Files.newOutputStream(target), manifest)) {
            out.putNextEntry(new java.util.zip.ZipEntry("META-INF/neoforge.mods.toml"));
            out.write(modsToml.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
            out.putNextEntry(new java.util.zip.ZipEntry("META-INF/accesstransformer.cfg"));
            out.write(atContent.getBytes(StandardCharsets.UTF_8));
            out.closeEntry();
        }
    }

    /**
     * Merges non-overlapping packages from nested Fabric API library jars into a
     * single cached {@code FMLModType=GAMELIBRARY} jar so early-staged mods on FML's
     * module layer can resolve Fabric API types without JPMS split-package conflicts.
     */
    static Path stageMergedNestedLibraries(List<Path> libraryJars, Set<String> reservedPackages,
                                           Path workDir) throws Exception {
        if (libraryJars == null || libraryJars.isEmpty()) {
            return null;
        }
        Files.createDirectories(workDir);
        List<Path> sortedJars = libraryJars.stream()
            .sorted(java.util.Comparator.comparing(p -> p.getFileName().toString()))
            .toList();
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        for (Path jar : sortedJars) {
            digest.update(jar.getFileName().toString().getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
        }
        for (String pkg : reservedPackages.stream().sorted().toList()) {
            digest.update(pkg.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) '\n');
        }
        String hash = HexFormat.of().formatHex(digest.digest()).substring(0, 16);
        Path mergedJar = workDir.resolve("trinity-early-jij-libs-" + hash + ".jar");
        if (!Files.isRegularFile(mergedJar)) {
            Path temp = Files.createTempFile(workDir, ".early-jij-", ".jar");
            try {
                int writtenClasses = writeMergedLibraryJar(sortedJars, reservedPackages, temp);
                if (writtenClasses == 0) {
                    return null;
                }
                try {
                    Files.move(temp, mergedJar, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                    Files.move(temp, mergedJar, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        return mergedJar;
    }

    private static int writeMergedLibraryJar(List<Path> libraryJars, Set<String> reservedPackages,
                                             Path target) throws java.io.IOException {
        var manifest = new java.util.jar.Manifest();
        manifest.getMainAttributes().put(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
        manifest.getMainAttributes().putValue("FMLModType", "GAMELIBRARY");
        manifest.getMainAttributes().putValue("Automatic-Module-Name", "trinity.early.jij.libs");
        Set<String> writtenEntries = new LinkedHashSet<>();
        int classCount = 0;
        try (var out = new java.util.jar.JarOutputStream(Files.newOutputStream(target), manifest)) {
            for (Path jar : libraryJars) {
                try (var source = new java.util.jar.JarFile(jar.toFile(), false)) {
                    var entries = source.entries();
                    while (entries.hasMoreElements()) {
                        var entry = entries.nextElement();
                        if (entry.isDirectory()) {
                            continue;
                        }
                        String name = entry.getName();
                        if (shouldSkipNestedLibraryEntry(name, reservedPackages)) {
                            continue;
                        }
                        if (!writtenEntries.add(name)) {
                            continue;
                        }
                        out.putNextEntry(new java.util.zip.ZipEntry(name));
                        try (var data = source.getInputStream(entry)) {
                            data.transferTo(out);
                        }
                        out.closeEntry();
                        if (name.endsWith(".class")) {
                            classCount++;
                        }
                    }
                }
            }
        }
        return classCount;
    }

    private static boolean shouldSkipNestedLibraryEntry(String name, Set<String> reservedPackages) {
        if (name.startsWith("META-INF/")
            || "fabric.mod.json".equals(name)
            || name.endsWith(".mixins.json")
            || name.endsWith(".mixin.json")
            || name.endsWith("-refmap.json")
            || name.endsWith(".accesswidener")) {
            return true;
        }
        if (!name.endsWith(".class")) {
            return true;
        }
        int slash = name.lastIndexOf('/');
        if (slash <= 0) {
            return true;
        }
        String pkg = name.substring(0, slash).replace('/', '.');
        if (pkg.startsWith("net.minecraft.") || pkg.startsWith("com.mojang.")
            || pkg.startsWith("net.neoforged.") || pkg.startsWith("org.trinityloader.")
            || pkg.startsWith("net.fabricmc.loader.")
            || pkg.equals("net.fabricmc.fabric.impl.event.lifecycle")
            || pkg.startsWith("net.fabricmc.fabric.impl.event.lifecycle.")
            || pkg.equals("net.fabricmc.fabric.impl.event.interaction")
            || pkg.startsWith("net.fabricmc.fabric.impl.event.interaction.")
            || pkg.equals("net.fabricmc.fabric.impl.registry.sync")
            || pkg.startsWith("net.fabricmc.fabric.impl.registry.sync.")
            || pkg.equals("net.fabricmc.fabric.impl.client.registry.sync")
            || pkg.startsWith("net.fabricmc.fabric.impl.client.registry.sync.")
            || pkg.equals("net.fabricmc.fabric.impl.networking")
            || pkg.startsWith("net.fabricmc.fabric.impl.networking.")) {
            return true;
        }
        return reservedPackages.contains(pkg);
    }

    private static Set<String> collectPackagesFromCodeSource(Path path) {
        Set<String> pkgs = new LinkedHashSet<>();
        if (path == null || !Files.exists(path)) {
            return pkgs;
        }
        try {
            if (Files.isDirectory(path)) {
                try (var stream = Files.walk(path)) {
                    stream.filter(p -> p.toString().endsWith(".class")).forEach(p -> {
                        String rel = path.relativize(p).toString().replace('\\', '/');
                        int slash = rel.lastIndexOf('/');
                        if (slash > 0 && !rel.startsWith("META-INF/")) {
                            pkgs.add(rel.substring(0, slash).replace('/', '.'));
                        }
                    });
                }
            } else {
                try (var jar = new java.util.jar.JarFile(path.toFile(), false)) {
                    var entries = jar.entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement().getName();
                        if (name.endsWith(".class") && !name.startsWith("META-INF/")) {
                            int slash = name.lastIndexOf('/');
                            if (slash > 0) {
                                pkgs.add(name.substring(0, slash).replace('/', '.'));
                            }
                        }
                    }
                }
            }
        } catch (Exception ignored) {
            // Best-effort package scan
        }
        return pkgs;
    }

    private static void writeGameLibrary(Path input, Path target) throws java.io.IOException {
        try (var source = new java.util.jar.JarFile(input.toFile(), false)) {
            var manifest = source.getManifest();
            if (manifest == null) manifest = new java.util.jar.Manifest();
            manifest.getMainAttributes().putIfAbsent(java.util.jar.Attributes.Name.MANIFEST_VERSION, "1.0");
            manifest.getMainAttributes().putValue("FMLModType", "GAMELIBRARY");
            try (var out = new java.util.jar.JarOutputStream(Files.newOutputStream(target), manifest)) {
                var entries = source.entries();
                while (entries.hasMoreElements()) {
                    var entry = entries.nextElement();
                    if (entry.isDirectory() || java.util.jar.JarFile.MANIFEST_NAME.equalsIgnoreCase(entry.getName())) continue;
                    out.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));
                    try (var data = source.getInputStream(entry)) {
                        data.transferTo(out);
                    }
                    out.closeEntry();
                }
            }
        }
    }

    /**
     * Remaps the given Fabric mod jars through the cached pipeline and collects
     * their mixin configs. Idempotent per launch.
     */
    public static List<String> remapAndCollectMixinConfigs(List<Path> fabricJars, Path gameDir, Path minecraftJar) throws Exception {
        MIXIN_JARS.clear();
        CONFIGS_BY_OWNER.clear();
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
        List<Path> intermediaryJars = IntermediaryClasspathProvider.provide(cacheDir, minecraftJar);
        String cacheVersion = org.trinityloader.core.TrinityBootstrap.DEFAULT_TRINITY_VERSION
            + "+r" + org.trinityloader.core.TrinityBootstrap.REMAP_ENGINE_REVISION
            + "+" + mappingIdentity
            + "+" + TrinityBootstrap.remapClasspathFingerprint(intermediaryJars);
        RemapCacheManager remapCache = new RemapCacheManager(cacheDir, cacheVersion);

        TrinityRemapEngine remapEngine = new TrinityRemapEngine().withClasspathJars(intermediaryJars);
        TinyMappingIndex index = TinyMappingIndex.load(
            org.trinityloader.remapper.engine.BuiltinMappingResolver.getOrExtractMapping("1.21.1"));

        FabricMetadataScanner scanner = new FabricMetadataScanner();
        NestedJarExtractor nestedExtractor = new NestedJarExtractor();
        Path nestedDir = cacheDir.resolve("nested");
        List<ModMetadata> topLevelMods = new ArrayList<>();
        List<ModMetadata> allMods = new ArrayList<>();
        Set<String> topLevelIds = new LinkedHashSet<>();
        for (Path jar : fabricJars) {
            scanner.scan(jar).ifPresent(mod -> {
                topLevelMods.add(mod);
                allMods.add(mod);
                topLevelIds.add(mod.id());
            });
            try {
                for (NestedJarExtractor.NestedJar nested : nestedExtractor.extract(jar, nestedDir)) {
                    scanner.scan(nested.extractedFile()).ifPresent(allMods::add);
                }
            } catch (Exception e) {
                org.slf4j.LoggerFactory.getLogger("TrinityEarly").warn(
                    "[TrinityEarly] failed to inspect nested jars in {}: {}", jar.getFileName(), e.toString());
            }
        }

        List<ModMetadata> resolved = new DependencyResolver(
            org.trinityloader.core.TrinityBootstrap.DEFAULT_TRINITY_VERSION,
            org.trinityloader.core.TrinityBootstrap.DEFAULT_MINECRAFT_VERSION)
            .resolve(allMods);

        AccessWidenerProcessor awProcessor = new AccessWidenerProcessor();
        List<AccessWidener> wideners = new ArrayList<>();
        List<String> configs = new ArrayList<>();
        List<Path> nestedLibraryJars = new ArrayList<>();
        for (ModMetadata mod : resolved) {
            if (mod.type() != ModType.FABRIC) {
                continue;
            }
            if (mod.accessWidener() != null && !mod.accessWidener().isBlank()) {
                try {
                    byte[] awBytes = awProcessor.readAccessWidener(mod.sourceFile(), mod.accessWidener());
                    if (awBytes != null) {
                        wideners.add(AccessWidener.parse(new String(awBytes, StandardCharsets.UTF_8)));
                    }
                } catch (Exception e) {
                    org.slf4j.LoggerFactory.getLogger("TrinityEarly").warn(
                        "[TrinityEarly] failed to parse access widener '{}' of {}: {}",
                        mod.accessWidener(), mod.id(), e.toString());
                }
            }
            if (isExcluded(mod.id())) {
                continue;
            }
            boolean isTopLevel = topLevelIds.contains(mod.id());
            boolean eligibleForEarlyMixin = isTopLevel || EARLY_NESTED_MIXIN_MODS.contains(mod.id());
            if (mod.mixinConfigs().isEmpty()) {
                if (!isTopLevel) {
                    nestedLibraryJars.add(remapCache.getOrCreateRemappedJar(mod.sourceFile(), mod, remapEngine));
                }
                continue;
            }
            Path remapped = remapCache.getOrCreateRemappedJar(mod.sourceFile(), mod, remapEngine);
            if (eligibleForEarlyMixin) {
                Path mixinJar = TrinityBootstrap.cacheRemappedMixins(mod, remapped, workDir, index);
                MIXIN_JARS.add(mixinJar);
                for (String config : mod.mixinConfigs()) {
                    CONFIGS_BY_OWNER.put(config, mod.id());
                    configs.add(config);
                }
            } else {
                nestedLibraryJars.add(remapped);
            }
        }
        // FML resolves the config and its remapped reference map through the context loader.
        Path gamelibDir = cacheDir.resolve("gamelib");
        List<Path> stagedJars = new ArrayList<>(stageAsGameLibraries(gamelibDir));
        if (!nestedLibraryJars.isEmpty()) {
            Set<String> reservedPackages = new LinkedHashSet<>();
            try {
                var location = EarlyRemapSupport.class.getProtectionDomain().getCodeSource().getLocation();
                if (location != null) {
                    reservedPackages.addAll(collectPackagesFromCodeSource(Path.of(location.toURI())));
                }
            } catch (Exception ignored) {
                // ignore
            }
            for (Path mixinJar : MIXIN_JARS) {
                reservedPackages.addAll(collectPackagesFromCodeSource(mixinJar));
            }
            Path mergedLibs = stageMergedNestedLibraries(nestedLibraryJars, reservedPackages, gamelibDir);
            if (mergedLibs != null) {
                stagedJars.add(mergedLibs);
                org.slf4j.LoggerFactory.getLogger("TrinityEarly").info(
                    "[TrinityEarly] staged merged nested libraries from {} jar(s) in {}",
                    nestedLibraryJars.size(), mergedLibs.getFileName());
            }
        }
        List<String> atLines = AccessWidenerToAccessTransformer.convertAll(wideners, index);
        if (!atLines.isEmpty()) {
            Path atJar = stageAccessTransformerMod(atLines, gamelibDir);
            if (atJar != null) {
                stagedJars.add(atJar);
                org.slf4j.LoggerFactory.getLogger("TrinityEarly").info(
                    "[TrinityEarly] staged {} access transformer rule(s) from {} widener(s) in {}",
                    atLines.size(), wideners.size(), atJar.getFileName());
            }
        }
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

}
