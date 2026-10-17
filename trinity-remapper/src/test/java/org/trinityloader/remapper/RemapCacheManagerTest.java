package org.trinityloader.remapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.remapper.cache.CacheIndex;
import org.trinityloader.remapper.cache.RemapCacheManager;
import org.trinityloader.remapper.engine.TrinityRemapEngine;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

public class RemapCacheManagerTest {

    @Test
    void testCacheHitOnIdenticalHash(@TempDir Path tempDir) throws Exception {
        Path cacheDir = tempDir.resolve("cache");
        Path modJar = tempDir.resolve("sample-fabric.jar");
        Files.writeString(modJar, "dummy-fabric-bytecode-content");

        RemapCacheManager manager = new RemapCacheManager(cacheDir, "1.0.0");
        ModMetadata meta = new ModMetadata("sample", "Sample", "1.0", ModType.FABRIC, modJar, List.of(), List.of(), Map.of());

        Path firstPass = manager.getOrCreateRemappedJar(modJar, meta, (in, out) -> Files.copy(in, out));
        Path secondPass = manager.getOrCreateRemappedJar(modJar, meta, (in, out) -> {
            throw new AssertionError("Should not execute remapping on cache hit!");
        });

        assertThat(firstPass).isEqualTo(secondPass);
        assertThat(Files.exists(firstPass)).isTrue();
    }

    @Test
    void testCacheMissOnContentChange(@TempDir Path tempDir) throws Exception {
        Path cacheDir = tempDir.resolve("cache");
        Path modJar = tempDir.resolve("sample-fabric.jar");
        Files.writeString(modJar, "v1-content");

        RemapCacheManager manager = new RemapCacheManager(cacheDir, "1.0.0");
        ModMetadata meta = new ModMetadata("sample", "Sample", "1.0", ModType.FABRIC, modJar, List.of(), List.of(), Map.of());

        Path pass1 = manager.getOrCreateRemappedJar(modJar, meta, (in, out) -> Files.copy(in, out));

        // Change jar content
        Files.writeString(modJar, "v2-content");
        AtomicInteger remapCount = new AtomicInteger(0);
        Path pass2 = manager.getOrCreateRemappedJar(modJar, meta, (in, out) -> {
            remapCount.incrementAndGet();
            Files.copy(in, out);
        });

        assertThat(remapCount.get()).isEqualTo(1);
        assertThat(pass1).isNotEqualTo(pass2);
        assertThat(Files.readString(pass2)).isEqualTo("v2-content");
    }

    @Test
    void testCacheInvalidationOnVersionChange(@TempDir Path tempDir) throws Exception {
        Path cacheDir = tempDir.resolve("cache");
        Path modJar = tempDir.resolve("sample-fabric.jar");
        Files.writeString(modJar, "stable-content");

        ModMetadata meta = new ModMetadata("sample", "Sample", "1.0", ModType.FABRIC, modJar, List.of(), List.of(), Map.of());

        RemapCacheManager managerV1 = new RemapCacheManager(cacheDir, "1.0.0");
        Path pass1 = managerV1.getOrCreateRemappedJar(modJar, meta, (in, out) -> Files.copy(in, out));

        RemapCacheManager managerV2 = new RemapCacheManager(cacheDir, "1.1.0");
        AtomicInteger remapCount = new AtomicInteger(0);
        Path pass2 = managerV2.getOrCreateRemappedJar(modJar, meta, (in, out) -> {
            remapCount.incrementAndGet();
            Files.copy(in, out);
        });

        assertThat(remapCount.get()).isEqualTo(1);
        assertThat(Files.exists(pass2)).isTrue();
    }

    @Test
    void testCleanCache(@TempDir Path tempDir) throws Exception {
        Path cacheDir = tempDir.resolve("cache");
        Path modJar = tempDir.resolve("sample-fabric.jar");
        Files.writeString(modJar, "clean-content");

        RemapCacheManager manager = new RemapCacheManager(cacheDir, "1.0.0");
        ModMetadata meta = new ModMetadata("sample", "Sample", "1.0", ModType.FABRIC, modJar, List.of(), List.of(), Map.of());

        Path remapped = manager.getOrCreateRemappedJar(modJar, meta, (in, out) -> Files.copy(in, out));
        assertThat(Files.exists(remapped)).isTrue();

        manager.cleanCache();
        assertThat(Files.exists(remapped)).isFalse();
    }

    @Test
    void testDefaultRemapEngineDelegation(@TempDir Path tempDir) throws Exception {
        Path cacheDir = tempDir.resolve("cache");
        Path modJar = tempDir.resolve("engine-sample.jar");
        Files.writeString(modJar, "engine-input-data");

        TrinityRemapEngine engine = new TrinityRemapEngine();
        RemapCacheManager manager = new RemapCacheManager(cacheDir, "1.0.0", engine);
        ModMetadata meta = new ModMetadata("engine-sample", "EngineSample", "1.0", ModType.FABRIC, modJar, List.of(), List.of(), Map.of());

        Path remapped = manager.getOrCreateRemappedJar(modJar, meta);
        assertThat(Files.exists(remapped)).isTrue();
    }
}
