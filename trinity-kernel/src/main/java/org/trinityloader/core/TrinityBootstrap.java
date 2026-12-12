package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.spi.RuntimeAdapter;
import org.trinityloader.discovery.nested.NestedJarExtractor;
import org.trinityloader.discovery.resolver.DependencyResolver;
import org.trinityloader.discovery.scanner.FabricMetadataScanner;
import org.trinityloader.discovery.scanner.TomlMetadataScanner;
import org.trinityloader.remapper.accesswidener.AccessWidenerProcessor;
import org.trinityloader.remapper.cache.RemapCacheManager;
import org.trinityloader.remapper.engine.TrinityRemapEngine;
import org.trinityloader.remapper.mixin.MixinRemapProcessor;
import org.trinityloader.remapper.mixin.TinyMappingIndex;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.Optional;
import java.util.ServiceLoader;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * End-to-end bootstrap pipeline: discovery (including nested jars) -> dependency
 * resolution -> access widening -> remapping -> unified class loader -> Fabric
 * lifecycle dispatch.
 */
public final class TrinityBootstrap {
    public static final String DEFAULT_TRINITY_VERSION = "1.0.0";
    public static final String DEFAULT_MINECRAFT_VERSION = "1.21.1";

    /**
     * Revision of the remap pipeline's output-producing behavior (mapping
     * application, META-INF handling). Bump when engine behavior changes so
     * cached remapped jars are regenerated.
     */
    public static final int REMAP_ENGINE_REVISION = 6;

    private final Path gameDir;
    private final EnvType envType;
    private final String trinityVersion;
    private final String minecraftVersion;
    private final LifecycleDispatcher lifecycle;

    private final FabricMetadataScanner fabricScanner = new FabricMetadataScanner();
    private final TomlMetadataScanner tomlScanner = new TomlMetadataScanner();
    private final NestedJarExtractor nestedJarExtractor = new NestedJarExtractor();
    private final AccessWidenerProcessor accessWidenerProcessor = new AccessWidenerProcessor();
    private final List<RuntimeAdapter> runtimeAdapters = new ArrayList<>();
    private Predicate<ModMetadata> classpathFilter = mod -> true;
    private List<Path> remapClasspathJars = List.of();
    /** Runtime game jars in the game's own namespace, for mixin pre-flight audits. */
    private List<Path> runtimeGameJars = List.of();
    private ClassLoader parentClassLoader = TrinityBootstrap.class.getClassLoader();

    /**
     * Parent for Trinity's game class loader. When Trinity runs as a mod, this
     * must be the host runtime's game classloader (e.g. FML's TRANSFORMER
     * layer) so mod classes can reference Minecraft classes; the default (the
     * bootstrap layer hosting the Trinity libraries) cannot see them.
     */
    public void setParentClassLoader(ClassLoader parentClassLoader) {
        this.parentClassLoader = Objects.requireNonNull(parentClassLoader,
            "parentClassLoader must not be null");
    }

    /**
     * Game jars for the remapper's classpath (member mappings only apply to
     * classes TinyRemapper can resolve; see TrinityRemapEngine.withClasspathJars).
     */
    public void setRemapClasspathJars(List<Path> jars) {
        this.remapClasspathJars = jars == null ? List.of() : List.copyOf(jars);
    }

    /** Runtime game jars for mixin pre-flight audits (game's own namespace). */
    public void setRuntimeGameJars(List<Path> jars) {
        this.runtimeGameJars = jars == null ? List.of() : List.copyOf(jars);
    }

    /**
     * Identity of the remap classpath: name, size and mtime of each jar. A
     * changed, regenerated, or empty classpath must invalidate cached remapped
     * jars because member mappings resolve against these classes.
     */
    public static String remapClasspathFingerprint(List<Path> remapClasspathJars) {
        if (remapClasspathJars.isEmpty()) {
            return "noclasspath";
        }
        StringBuilder fingerprint = new StringBuilder();
        for (Path jar : remapClasspathJars) {
            try {
                fingerprint.append(jar.getFileName()).append(':')
                    .append(Files.size(jar)).append(':')
                    .append(Files.getLastModifiedTime(jar).toMillis()).append(';');
            } catch (IOException e) {
                fingerprint.append(jar.getFileName()).append(":unreadable;");
            }
        }
        return Integer.toHexString(fingerprint.toString().hashCode());
    }

    /** Restricts which resolved mods are added to Trinity's own class loader. */
    public void setClasspathFilter(Predicate<ModMetadata> classpathFilter) {
        this.classpathFilter = Objects.requireNonNull(classpathFilter, "classpathFilter must not be null");
    }

    public void registerRuntimeAdapter(RuntimeAdapter adapter) {
        Objects.requireNonNull(adapter, "adapter must not be null");
        runtimeAdapters.add(adapter);
    }

    public List<RuntimeAdapter> getRuntimeAdapters() {
        return List.copyOf(runtimeAdapters);
    }

    public TrinityBootstrap(Path gameDir, EnvType envType) {
        this(gameDir, envType, DEFAULT_TRINITY_VERSION, DEFAULT_MINECRAFT_VERSION, new LifecycleDispatcher());
    }

    public TrinityBootstrap(Path gameDir, EnvType envType, LifecycleDispatcher lifecycle) {
        this(gameDir, envType, DEFAULT_TRINITY_VERSION, DEFAULT_MINECRAFT_VERSION, lifecycle);
    }

    public TrinityBootstrap(Path gameDir, EnvType envType, String trinityVersion, String minecraftVersion) {
        this(gameDir, envType, trinityVersion, minecraftVersion, new LifecycleDispatcher());
    }

    public TrinityBootstrap(
        Path gameDir,
        EnvType envType,
        String trinityVersion,
        String minecraftVersion,
        LifecycleDispatcher lifecycle
    ) {
        this.gameDir = Objects.requireNonNull(gameDir, "gameDir must not be null").toAbsolutePath().normalize();
        this.envType = Objects.requireNonNull(envType, "envType must not be null");
        this.trinityVersion = Objects.requireNonNull(trinityVersion, "trinityVersion must not be null");
        this.minecraftVersion = Objects.requireNonNull(minecraftVersion, "minecraftVersion must not be null");
        this.lifecycle = Objects.requireNonNull(lifecycle, "lifecycle must not be null");
    }

    public LifecycleDispatcher getLifecycleDispatcher() {
        return lifecycle;
    }

    /**
     * Runs discovery (P0) and classpath preparation (P1) without initializing
     * Fabric entrypoints. Runtime adapters are attached afterwards and are
     * expected to drive P2/P3/P4/P5 from the host runtime's events.
     */
    public BootstrapResult prepare() throws Exception {
        Path modsDir = gameDir.resolve("mods");
        Path cacheDir = gameDir.resolve(".trinity").resolve("cache");
        Path nestedDir = cacheDir.resolve("nested");
        Path workDir = cacheDir.resolve("work");

        lifecycle.fire(TrinityPhase.P0_BOOTSTRAP, new LifecycleContext(gameDir, envType));

        List<ModMetadata> rawMods = discoverMods(modsDir, nestedDir);
        List<ModMetadata> resolved =
            new DependencyResolver(trinityVersion, minecraftVersion).resolve(rawMods);

        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], parentClassLoader);
        // Cache identity covers everything the remap depends on: the mapping
        // actually handed out (primed here so mappingSignature() reflects the
        // resolved file instead of the "unresolved" pre-resolve default) and
        // the remap classpath (member mappings depend on it). Stale cache
        // entries from runs with a different mapping or classpath are wiped.
        String mappingIdentity;
        try {
            org.trinityloader.remapper.engine.BuiltinMappingResolver.getOrExtractMapping(minecraftVersion);
            mappingIdentity = org.trinityloader.remapper.engine.BuiltinMappingResolver.mappingSignature();
        } catch (IOException e) {
            // No mapping resource on this classpath: remapping degrades to the
            // copy fallback; keep the identity stable so the cache stays valid.
            mappingIdentity = "unresolved";
        }
        RemapCacheManager remapCache = new RemapCacheManager(cacheDir,
            trinityVersion + "+r" + REMAP_ENGINE_REVISION + "+" + mappingIdentity
                + "+" + remapClasspathFingerprint(remapClasspathJars));
        TrinityRemapEngine remapEngine = new TrinityRemapEngine().withClasspathJars(remapClasspathJars);
        List<Path> classpathJars = new ArrayList<>();

        for (ModMetadata mod : resolved) {
            if (!classpathFilter.test(mod)) {
                continue;
            }
            try {
                Path jar = prepareJar(mod, remapCache, remapEngine, workDir);
                if (jar != null && Files.exists(jar)) {
                    classLoader.addJarUrl(jar.toUri().toURL());
                    classpathJars.add(jar);
                }
            } catch (Exception e) {
                System.err.println("[Trinity] Error processing mod " + mod.id() + ": " + e.getMessage());
            }
        }

        lifecycle.fire(TrinityPhase.P1_CONSTRUCTION,
            new LifecycleContext(gameDir, envType, resolved, Map.of()));

        BootstrapResult result = new BootstrapResult(
            gameDir, envType, resolved, classpathJars, classLoader, remapCache, lifecycle,
            new FabricLifecycleManager(classLoader));
        attachRuntimeAdapters(result);
        return result;
    }

    /**
     * Convenience for standalone launches: {@link #prepare()} followed by
     * immediate P2/P3 lifecycle dispatch.
     */
    public BootstrapResult bootstrap() throws Exception {
        BootstrapResult result = prepare();
        runCommonInit(result);
        runEnvironmentInit(result);
        return result;
    }

    public void runCommonInit(BootstrapResult result) {
        result.fabricLifecycle().initializeCommon(result.mods());
        result.lifecycle().fire(TrinityPhase.P2_COMMON_INIT, result.context());
    }

    public void runEnvironmentInit(BootstrapResult result) {
        result.fabricLifecycle().initializeEnvironment(result.mods(), result.envType());
        result.lifecycle().fire(TrinityPhase.P3_ENVIRONMENT_SETUP, result.context());
    }

    private void attachRuntimeAdapters(BootstrapResult result) {
        if (runtimeAdapters.isEmpty()) {
            ServiceLoader<RuntimeAdapter> discovered =
                ServiceLoader.load(RuntimeAdapter.class, TrinityBootstrap.class.getClassLoader());
            for (RuntimeAdapter adapter : discovered) {
                try {
                    if (adapter.isAvailable()) {
                        adapter.attach(result);
                        runtimeAdapters.add(adapter);
                    }
                } catch (Exception e) {
                    System.err.println("[Trinity] Runtime adapter " + adapter.id() + " failed: " + e.getMessage());
                }
            }
            return;
        }
        for (RuntimeAdapter adapter : runtimeAdapters) {
            adapter.attach(result);
        }
    }

    private Path prepareJar(
        ModMetadata mod,
        RemapCacheManager remapCache,
        TrinityRemapEngine remapEngine,
        Path workDir
    ) throws Exception {
        Path source = mod.sourceFile();
        if (source == null || !Files.exists(source)) {
            System.err.println("[Trinity] Missing source jar for mod " + mod.id() + ": " + source);
            return null;
        }
        if (mod.type() != ModType.FABRIC) {
            return source;
        }

        Path prepared = source;
        if (mod.hasAccessWidener()) {
            Files.createDirectories(workDir);
            Path widened = workDir.resolve(
                sanitize(mod.id()) + "-" + sanitize(mod.version()) + "-aw.jar");
            accessWidenerProcessor.apply(source, mod.accessWidener(), widened);
            prepared = widened;
        }
        Path remapped = remapCache.getOrCreateRemappedJar(prepared, mod, remapEngine);
        return applyMixinRemap(mod, remapped, workDir);
    }

    /**
     * Post-remap stage: rewrites Intermediary identifiers that TinyRemapper
     * cannot see (mixin shadow members, annotation strings, refmaps).
     */
    private Path applyMixinRemap(ModMetadata mod, Path remappedJar, Path workDir) {
        if (mod.mixinConfigs().isEmpty()) {
            return remappedJar;
        }
        try {
            TinyMappingIndex index = TinyMappingIndex.load(
                org.trinityloader.remapper.engine.BuiltinMappingResolver
                    .getOrExtractMapping(minecraftVersion));
            Path output = cacheRemappedMixins(mod, remappedJar, workDir, index);
            auditMixins(mod, output);
            return output;
        } catch (Exception e) {
            System.err.println("[Trinity] Mixin remap failed for " + mod.id()
                + ": " + e.getMessage() + " - proceeding without mixin remap");
            return remappedJar;
        }
    }

    /** Both discovery phases must publish and reuse the same post-processed jar. */
    public static Path cacheRemappedMixins(ModMetadata mod, Path input, Path workDir, TinyMappingIndex index)
            throws Exception {
        Files.createDirectories(workDir);
        String sha = RemapCacheManager.computeSha256(input);
        String mapping = org.trinityloader.remapper.engine.BuiltinMappingResolver.mappingSignature();
        Path output = workDir.resolve(sanitize(mod.id()) + "-" + sanitize(mod.version()) + "-"
            + sha.substring(0, 16) + "-r" + REMAP_ENGINE_REVISION + "-" + mapping + "-mixin.jar");
        if (!Files.isRegularFile(output)) {
            Path temp = Files.createTempFile(workDir, ".mixin-", ".jar");
            try {
                new MixinRemapProcessor().apply(input, temp, index);
                try {
                    Files.move(temp, output, java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                    Files.move(temp, output, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
        }
        return output;
    }


    /**
     * Pre-flight mixin audit on the remapped jar: targets that exist nowhere
     * on the intermediary classpath are recorded as degradations before the
     * runtime ever tries to apply them (mirrors Connector's
     * MixinTransformSafeguard, in degraded-not-fatal form).
     */
    private void auditMixins(ModMetadata mod, Path remappedJar) {
        try {
            List<Path> auditJars = runtimeGameJars;
            if (auditJars.isEmpty()) {
                return;
            }
            boolean dedicatedServer = envType == EnvType.SERVER;
            var findings = new org.trinityloader.remapper.mixin.MixinAudit(
                auditJars, parentClassLoader, dedicatedServer)
                .audit(remappedJar);
            for (var finding : findings) {
                String where = "mixin-target " + finding.mixinClass() + " -> "
                    + finding.targetClass() + " (" + finding.config() + " of " + mod.id() + ")";
                TrinityDegradations.record(where, new NoSuchElementException(
                    "mixin target class not present: " + finding.targetClass()));
            }
            if (!findings.isEmpty()) {
                System.err.println("[Trinity] Mixin audit: " + mod.id() + " has "
                    + findings.size() + " missing target(s) (see degradations)");
            }
        } catch (Exception e) {
            System.err.println("[Trinity] Mixin audit failed for " + mod.id() + ": " + e);
        }
    }

    private List<ModMetadata> discoverMods(Path modsDir, Path nestedDir) {
        List<ModMetadata> mods = new ArrayList<>();
        if (!Files.isDirectory(modsDir)) {
            return mods;
        }

        List<Path> jars;
        try (Stream<Path> stream = Files.list(modsDir)) {
            jars = stream.filter(Files::isRegularFile)
                .filter(path -> path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar"))
                .sorted()
                .toList();
        } catch (IOException e) {
            System.err.println("[Trinity] Error reading mods directory: " + e.getMessage());
            return mods;
        }

        for (Path jar : jars) {
            mods.addAll(scanJar(jar));
            try {
                for (NestedJarExtractor.NestedJar nested : nestedJarExtractor.extract(jar, nestedDir)) {
                    mods.addAll(scanJar(nested.extractedFile()));
                }
            } catch (IOException e) {
                System.err.println("[Trinity] Failed to extract nested jars from " + jar + ": " + e.getMessage());
            }
        }
        return mods;
    }

    private List<ModMetadata> scanJar(Path jar) {
        try {
            Optional<ModMetadata> fabric = fabricScanner.scan(jar);
            if (fabric.isPresent()) {
                return List.of(fabric.get());
            }
            return tomlScanner.scan(jar);
        } catch (Exception | LinkageError e) {
            // LinkageError: a production runtime mod may lack an optional
            // scanner dependency (e.g. tomlj when no NeoForge-side mods exist);
            // the jar simply yields no mod.
            System.err.println("[Trinity] Failed to scan mod: " + jar + " - " + e);
            TrinityDegradations.record("mod-scan " + jar.getFileName(), e);
            return List.of();
        }
    }

    private static String sanitize(String value) {
        if (value == null || value.isBlank()) {
            return "unknown";
        }
        return value.replaceAll("[^A-Za-z0-9._-]", "_");
    }
}
