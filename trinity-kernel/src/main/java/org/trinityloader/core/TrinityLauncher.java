package org.trinityloader.core;

import net.fabricmc.api.EnvType;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.discovery.resolver.DependencyResolver;
import org.trinityloader.discovery.scanner.FabricMetadataScanner;
import org.trinityloader.discovery.scanner.TomlMetadataScanner;
import org.trinityloader.remapper.cache.RemapCacheManager;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

import java.io.IOException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

public class TrinityLauncher {
    public static void main(String[] args) {
        System.out.println("==================================================");
        System.out.println("  Trinity Unified Mod Loader 1.0.0 (MC 1.21.1)    ");
        System.out.println("  Integrating Fabric, NeoForge and Forge into One ");
        System.out.println("==================================================");

        Path gameDir = Path.of(".");
        EnvType envType = EnvType.CLIENT;

        for (int i = 0; i < args.length; i++) {
            if ("--trinity.gameDir".equals(args[i]) && i + 1 < args.length) {
                gameDir = Path.of(args[++i]);
            } else if ("--server".equalsIgnoreCase(args[i])) {
                envType = EnvType.SERVER;
            }
        }

        launch(gameDir, envType);
    }

    public static void launch(Path gameDir, EnvType envType) {
        Path modsDir = gameDir.resolve("mods");
        Path cacheDir = gameDir.resolve(".trinity").resolve("cache");

        List<ModMetadata> rawMods = new ArrayList<>();
        FabricMetadataScanner fabricScanner = new FabricMetadataScanner();
        TomlMetadataScanner tomlScanner = new TomlMetadataScanner();

        if (Files.exists(modsDir)) {
            try (var stream = Files.list(modsDir)) {
                stream.filter(p -> p.toString().endsWith(".jar")).forEach(jar -> {
                    try {
                        fabricScanner.scan(jar).ifPresentOrElse(
                            rawMods::add,
                            () -> rawMods.addAll(tomlScanner.scan(jar))
                        );
                    } catch (Exception e) {
                        System.err.println("[Trinity] Failed to scan mod: " + jar + " - " + e.getMessage());
                    }
                });
            } catch (IOException e) {
                System.err.println("[Trinity] Error reading mods directory: " + e.getMessage());
            }
        }

        // 1. Solve dependencies
        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolvedMods = resolver.resolve(rawMods);
        System.out.println("[Trinity] Discovered " + resolvedMods.size() + " active mods.");

        // 2. Setup ClassLoader & Remapper
        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], TrinityLauncher.class.getClassLoader());
        RemapCacheManager cacheManager = new RemapCacheManager(cacheDir, "1.0.0");
        TrinityRemapEngine remapEngine = new TrinityRemapEngine();

        for (ModMetadata mod : resolvedMods) {
            try {
                Path jarToLoad = mod.sourceFile();
                if (mod.type() == ModType.FABRIC) {
                    jarToLoad = cacheManager.getOrCreateRemappedJar(mod.sourceFile(), mod, remapEngine);
                }
                if (jarToLoad != null && Files.exists(jarToLoad)) {
                    classLoader.addJarUrl(jarToLoad.toUri().toURL());
                }
            } catch (Exception e) {
                System.err.println("[Trinity] Error processing mod " + mod.id() + ": " + e.getMessage());
            }
        }

        // 3. Initialize Fabric Entrypoints
        FabricLifecycleManager lifecycleManager = new FabricLifecycleManager(classLoader);
        lifecycleManager.initializeMods(resolvedMods, envType);
        System.out.println("[Trinity] Fabric initialization complete.");
    }
}
