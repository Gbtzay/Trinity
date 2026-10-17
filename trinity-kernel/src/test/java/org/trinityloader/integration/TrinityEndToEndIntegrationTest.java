package org.trinityloader.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.core.TrinityClassLoader;
import org.trinityloader.discovery.resolver.DependencyResolver;
import org.trinityloader.remapper.cache.RemapCacheManager;

import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class TrinityEndToEndIntegrationTest {
    @Test
    void testEndToEndLoadingPipeline(@TempDir Path tempDir) throws Exception {
        // 1. 模拟放置一个 Fabric 模组与一个 NeoForge 模组
        Path modsDir = tempDir.resolve("mods");
        Files.createDirectories(modsDir);

        Path fabricJar = modsDir.resolve("fabric-item-mod.jar");
        Files.writeString(fabricJar, "fake-fabric-binary");

        Path neoJar = modsDir.resolve("neo-tech-mod.jar");
        Files.writeString(neoJar, "fake-neoforge-binary");

        ModMetadata fabricMod = new ModMetadata("fabric_mod", "Fabric Mod", "1.0.0", ModType.FABRIC, fabricJar, List.of(), List.of(), Map.of("fabricloader", ">=0.16.0"));
        ModMetadata neoMod = new ModMetadata("neo_mod", "Neo Mod", "1.0.0", ModType.NEOFORGE, neoJar, List.of(), List.of(), Map.of());

        // 2. 依赖求解
        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(fabricMod, neoMod));
        assertThat(resolved).hasSize(2);

        // 3. 重映射缓存处理
        RemapCacheManager cacheManager = new RemapCacheManager(tempDir.resolve("cache"), "1.0.0");
        Path remappedFabric = cacheManager.getOrCreateRemappedJar(fabricJar, fabricMod, (in, out) -> Files.copy(in, out));

        assertThat(Files.exists(remappedFabric)).isTrue();
        assertThat(remappedFabric.getFileName().toString()).contains("fabric_mod-1.0.0");

        // 4. ClassLoader 注册装载
        try (TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader())) {
            classLoader.addJarUrl(remappedFabric.toUri().toURL());
            classLoader.addJarUrl(neoJar.toUri().toURL());
            assertThat(classLoader.getURLs()).contains(remappedFabric.toUri().toURL(), neoJar.toUri().toURL());
        }
    }
}
