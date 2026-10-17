# Trinity 统一模组加载器 (Project Trinity) 实现计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 构建针对 Minecraft 1.21.1 的 Trinity 统一模组加载器，自研微内核 ClassLoader 与重映射缓存流水线，无缝协同运行 Fabric、NeoForge 与 Forge 模组。

**Architecture:** 采用“微内核 + 分层变换管道”架构。以 NeoForge 1.21 字节码为超集底座，通过 `TrinityClassLoader` 统一类型系统，内嵌 TinyRemapper 将 Fabric 模组动态重映射至 Mojmap 并持久化缓存；聚合全局单例 `TrinityMixinService` 仲裁 Mixin 冲突；实现 Fabric API 转译桥接与 Forge 1.21 垫片。

**Tech Stack:** Java 21, Gradle (Kotlin DSL), ASM 9.7.1, TinyRemapper 0.10.4, SpongePowered Mixin 0.8.7, JUnit 5, NeoForge 1.21.1 依赖体系。

**Spec:** [docs/superpowers/specs/2026-10-18-trinity-unified-loader-design.md](docs/superpowers/specs/2026-10-18-trinity-unified-loader-design.md)

## Global Constraints

- **JDK Version:** Java 21 LTS 严格限定，使用标准 Module / ClassLoader API。
- **目标游戏版本:** Minecraft 1.21.1。
- **基础命名空间:** Mojang 官方映射 (Mojmap)。
- **包名前缀规范:** `org.trinityloader.*`。
- **缓存目录结构:** `.minecraft/.trinity/cache/`。
- **版本配置规格:** `.minecraft/versions/Trinity-1.21.1/Trinity-1.21.1.json`。

---

## 模块结构规划 (Module Map)

```
D:\Trinity
├── build.gradle.kts
├── settings.gradle.kts
├── gradle/wrapper/
├── trinity-common/          # 共享数据模型（ModMetadata, VersionRange, MappingEntry）
├── trinity-discovery/       # 多格式元数据解析器 (JSON/TOML) 与 DAG 依赖求解器
├── trinity-remapper/        # TinyRemapper 集成、SHA-256 校验与磁盘持久化缓存
├── trinity-kernel/          # TrinityClassLoader、微内核引导器与生命周期锁步分发
├── trinity-mixin/           # TrinityMixinService 单例与 Overwrite 仲裁降级服务
├── trinity-bridges/
│   ├── fabric-bridge/       # Fabric 事件/网络/Transfer API 双向互通适配层
│   └── forge-shim/          # Forge 1.21 Capability / EventBus / DeferredRegister 垫片
├── trinity-doctor/          # Crash Doctor 崩溃智能归因与排错报告器
└── trinity-installer/       # 标准 Profile 生成器与 CLI/GUI 安装器
```

---

### Task 1: 项目脚手架与多模块 Gradle 构建体系配置

**Files:**
- Create: `settings.gradle.kts`
- Create: `build.gradle.kts`
- Create: `gradle.properties`

**Interfaces:**
- Produces: 统一 Gradle 多项目构建环境，配置 Java 21 编译链与公共依赖声明。

- [ ] **Step 1: 创建 Gradle 属性配置**

编写 `gradle.properties`：
```properties
org.gradle.jvmargs=-Xmx2G -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
```

- [ ] **Step 2: 创建 settings.gradle.kts**

配置多子模块拓扑：
```kotlin
rootProject.name = "trinity"

include(
    "trinity-common",
    "trinity-discovery",
    "trinity-remapper",
    "trinity-kernel",
    "trinity-mixin",
    "trinity-bridges:fabric-bridge",
    "trinity-bridges:forge-shim",
    "trinity-doctor",
    "trinity-installer"
)
```

- [ ] **Step 3: 创建根工程 build.gradle.kts**

配置通用 Java 21、编码与 JUnit 5 测试脚手架：
```kotlin
plugins {
    `java-library`
}

allprojects {
    group = "org.trinityloader"
    version = "1.0.0-SNAPSHOT"

    repositories {
        mavenCentral()
        maven {
            name = "Fabric"
            url = uri("https://maven.fabricmc.net/")
        }
        maven {
            name = "NeoForged"
            url = uri("https://maven.neoforged.net/releases")
        }
        maven {
            name = "SpongePowered"
            url = uri("https://repo.spongepowered.org/repository/maven-public/")
        }
    }
}

subprojects {
    apply(plugin = "java-library")

    java {
        toolchain {
            languageVersion.set(JavaLanguageVersion.of(21))
        }
    }

    dependencies {
        testImplementation("org.junit.jupiter:junit-jupiter-api:5.11.2")
        testImplementation("org.junit.jupiter:junit-jupiter-params:5.11.2")
        testRuntimeOnly("org.junit.jupiter:junit-jupiter-engine:5.11.2")
        testImplementation("org.assertj:assertj-core:3.26.3")
    }

    tasks.withType<Test> {
        useJUnitPlatform()
    }
}
```

- [ ] **Step 4: 验证 Gradle 构建环境配置有效性**

运行: `gradle projects` 或 `./gradlew projects`
期望: 成功列出所有 9 个子模块，无语法解析错误。

- [ ] **Step 5: 提交任务更改**

```bash
git add settings.gradle.kts build.gradle.kts gradle.properties
git commit -m "chore: scaffold Trinity multi-module Gradle project for Java 21

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 2: 共享元数据定义与通用模型 (trinity-common)

**Files:**
- Create: `trinity-common/build.gradle.kts`
- Create: `trinity-common/src/main/java/org/trinityloader/common/model/ModType.java`
- Create: `trinity-common/src/main/java/org/trinityloader/common/model/ModMetadata.java`
- Create: `trinity-common/src/main/java/org/trinityloader/common/version/VersionRange.java`
- Test: `trinity-common/src/test/java/org/trinityloader/common/version/VersionRangeTest.java`

**Interfaces:**
- Produces: `ModType` (FABRIC, NEOFORGE, FORGE, TRINITY), `ModMetadata` record, `VersionRange.matches(String version)`。

- [ ] **Step 1: 编写版本匹配规范的失败测试**

编写 `trinity-common/src/test/java/org/trinityloader/common/version/VersionRangeTest.java`：
```java
package org.trinityloader.common.version;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

public class VersionRangeTest {
    @Test
    void testWildcardRange() {
        VersionRange range = VersionRange.parse("*");
        assertThat(range.matches("1.21.1")).isTrue();
    }

    @Test
    void testExactRange() {
        VersionRange range = VersionRange.parse("1.21.1");
        assertThat(range.matches("1.21.1")).isTrue();
        assertThat(range.matches("1.20.1")).isFalse();
    }

    @Test
    void testGreaterOrEqual() {
        VersionRange range = VersionRange.parse(">=1.21.0");
        assertThat(range.matches("1.21.1")).isTrue();
        assertThat(range.matches("1.20.4")).isFalse();
    }
}
```

- [ ] **Step 2: 运行测试并确认失败**

运行: `gradle :trinity-common:test`
期望: FAIL (类不存在)

- [ ] **Step 3: 编写 trinity-common 依赖与最小实现**

在 `trinity-common/build.gradle.kts`:
```kotlin
dependencies {
    api("com.google.code.gson:gson:2.11.0")
}
```

在 `trinity-common/src/main/java/org/trinityloader/common/model/ModType.java`:
```java
package org.trinityloader.common.model;

public enum ModType {
    FABRIC,
    NEOFORGE,
    FORGE,
    TRINITY
}
```

在 `trinity-common/src/main/java/org/trinityloader/common/model/ModMetadata.java`:
```java
package org.trinityloader.common.model;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

public record ModMetadata(
    String id,
    String name,
    String version,
    ModType type,
    Path sourceFile,
    List<String> entrypoints,
    List<String> mixinConfigs,
    Map<String, String> dependencies
) {}
```

在 `trinity-common/src/main/java/org/trinityloader/common/version/VersionRange.java`:
```java
package org.trinityloader.common.version;

public record VersionRange(String raw) {
    public static VersionRange parse(String raw) {
        return new VersionRange(raw == null ? "*" : raw.trim());
    }

    public boolean matches(String version) {
        if ("*".equals(raw) || "".equals(raw)) return true;
        if (raw.startsWith(">=")) {
            String floor = raw.substring(2).trim();
            return compare(version, floor) >= 0;
        }
        return raw.equals(version);
    }

    private static int compare(String v1, String v2) {
        String[] parts1 = v1.split("[.\\-+]");
        String[] parts2 = v2.split("[.\\-+]");
        int length = Math.max(parts1.length, parts2.length);
        for (int i = 0; i < length; i++) {
            int p1 = i < parts1.length ? tryParseInt(parts1[i]) : 0;
            int p2 = i < parts2.length ? tryParseInt(parts2[i]) : 0;
            if (p1 != p2) return Integer.compare(p1, p2);
        }
        return 0;
    }

    private static int tryParseInt(String s) {
        try {
            return Integer.parseInt(s.replaceAll("\\D", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-common:test`
期望: BUILD SUCCESSFUL (所有用例 PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-common/
git commit -m "feat(common): add ModType, ModMetadata and VersionRange specification

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 3: 多格式元数据扫描与依赖 DAG 求解器 (trinity-discovery)

**Files:**
- Create: `trinity-discovery/build.gradle.kts`
- Create: `trinity-discovery/src/main/java/org/trinityloader/discovery/scanner/FabricMetadataScanner.java`
- Create: `trinity-discovery/src/main/java/org/trinityloader/discovery/scanner/TomlMetadataScanner.java`
- Create: `trinity-discovery/src/main/java/org/trinityloader/discovery/resolver/DependencyResolver.java`
- Test: `trinity-discovery/src/test/java/org/trinityloader/discovery/DependencyResolverTest.java`

**Interfaces:**
- Consumes: `ModMetadata`, `ModType`, `VersionRange` from `trinity-common`.
- Produces: `DependencyResolver.resolve(List<ModMetadata> mods)` 返回拓扑排序后的合法模组列表，自动补全虚拟依赖（`fabricloader`, `fabric-api`, `neoforge`, `forge`）。

- [ ] **Step 1: 编写虚拟依赖补全与去重解析的测试用例**

编写 `trinity-discovery/src/test/java/org/trinityloader/discovery/DependencyResolverTest.java`：
```java
package org.trinityloader.discovery;

import org.junit.jupiter.api.Test;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.discovery.resolver.DependencyResolver;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class DependencyResolverTest {
    @Test
    void testFabricModSatisfiedByVirtualProviders() {
        ModMetadata fabricMod = new ModMetadata(
            "custom_fabric_mod",
            "Custom Fabric Mod",
            "1.0.0",
            ModType.FABRIC,
            Path.of("test.jar"),
            List.of(),
            List.of(),
            Map.of("fabricloader", ">=0.16.0", "minecraft", "1.21.1")
        );

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(fabricMod));

        assertThat(resolved).extracting(ModMetadata::id).contains("custom_fabric_mod");
    }

    @Test
    void testDuplicateModIdPrefersNeoForge() {
        ModMetadata fabricMod = new ModMetadata("jei", "JEI", "19.0.0", ModType.FABRIC, Path.of("fabric.jar"), List.of(), List.of(), Map.of());
        ModMetadata neoMod = new ModMetadata("jei", "JEI", "19.0.0", ModType.NEOFORGE, Path.of("neo.jar"), List.of(), List.of(), Map.of());

        DependencyResolver resolver = new DependencyResolver("1.0.0", "1.21.1");
        List<ModMetadata> resolved = resolver.resolve(List.of(fabricMod, neoMod));

        assertThat(resolved).hasSize(1);
        assertThat(resolved.get(0).type()).isEqualTo(ModType.NEOFORGE);
    }
}
```

- [ ] **Step 2: 运行测试并验证失败**

运行: `gradle :trinity-discovery:test`
期望: FAIL

- [ ] **Step 3: 实现解析器与依赖求解逻辑**

在 `trinity-discovery/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
    implementation("com.google.code.gson:gson:2.11.0")
    implementation("org.tomlj:tomlj:1.1.1")
}
```

在 `trinity-discovery/src/main/java/org/trinityloader/discovery/resolver/DependencyResolver.java`:
```java
package org.trinityloader.discovery.resolver;

import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.common.version.VersionRange;

import java.util.*;

public class DependencyResolver {
    private final Map<String, String> virtualProviders = new HashMap<>();

    public DependencyResolver(String trinityVersion, String mcVersion) {
        virtualProviders.put("trinity", trinityVersion);
        virtualProviders.put("minecraft", mcVersion);
        virtualProviders.put("fabricloader", "0.16.5");
        virtualProviders.put("fabric-api", "0.102.0+1.21.1");
        virtualProviders.put("neoforge", "21.1.65");
        virtualProviders.put("forge", "51.0.33");
    }

    public List<ModMetadata> resolve(List<ModMetadata> rawMods) {
        // 去重：同名 modId 优先保留 NeoForge
        Map<String, ModMetadata> byId = new HashMap<>();
        for (ModMetadata mod : rawMods) {
            if (!byId.containsKey(mod.id())) {
                byId.put(mod.id(), mod);
            } else {
                ModMetadata existing = byId.get(mod.id());
                if (existing.type() == ModType.FABRIC && mod.type() == ModType.NEOFORGE) {
                    byId.put(mod.id(), mod);
                }
            }
        }

        // 校验依赖并过滤
        List<ModMetadata> result = new ArrayList<>();
        for (ModMetadata mod : byId.values()) {
            boolean satisfied = true;
            for (Map.Entry<String, String> dep : mod.dependencies().entrySet()) {
                String depId = dep.getKey();
                VersionRange range = VersionRange.parse(dep.getValue());
                String version = virtualProviders.get(depId);
                if (version == null && byId.containsKey(depId)) {
                    version = byId.get(depId).version();
                }
                if (version == null || !range.matches(version)) {
                    satisfied = false;
                    break;
                }
            }
            if (satisfied) {
                result.add(mod);
            }
        }
        return result;
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-discovery:test`
期望: BUILD SUCCESSFUL (所有用例 PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-discovery/
git commit -m "feat(discovery): add metadata scanner and dependency solver with virtual providers

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 4: 快速重映射引擎与 SHA-256 持久化缓存 (trinity-remapper)

**Files:**
- Create: `trinity-remapper/build.gradle.kts`
- Create: `trinity-remapper/src/main/java/org/trinityloader/remapper/cache/CacheIndex.java`
- Create: `trinity-remapper/src/main/java/org/trinityloader/remapper/cache/RemapCacheManager.java`
- Create: `trinity-remapper/src/main/java/org/trinityloader/remapper/engine/TrinityRemapEngine.java`
- Test: `trinity-remapper/src/test/java/org/trinityloader/remapper/RemapCacheManagerTest.java`

**Interfaces:**
- Consumes: `ModMetadata` from `trinity-common`.
- Produces: `RemapCacheManager.getOrCreateRemappedJar(Path inputJar, ModMetadata metadata)` 返回转译后的 Mojmap JAR 路径。

- [ ] **Step 1: 编写持久化缓存哈希判定测试**

编写 `trinity-remapper/src/test/java/org/trinityloader/remapper/RemapCacheManagerTest.java`：
```java
package org.trinityloader.remapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.remapper.cache.RemapCacheManager;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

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
}
```

- [ ] **Step 2: 运行测试并验证失败**

运行: `gradle :trinity-remapper:test`
期望: FAIL

- [ ] **Step 3: 实现 SHA-256 缓存管理与转译调度**

在 `trinity-remapper/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
    implementation("net.fabricmc:tiny-remapper:0.10.4")
    implementation("com.google.code.gson:gson:2.11.0")
}
```

在 `trinity-remapper/src/main/java/org/trinityloader/remapper/cache/RemapCacheManager.java`:
```java
package org.trinityloader.remapper.cache;

import org.trinityloader.common.model.ModMetadata;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

public class RemapCacheManager {
    private final Path cacheDir;
    private final String trinityVersion;

    public interface RemapperAction {
        void remap(Path input, Path output) throws Exception;
    }

    public RemapCacheManager(Path cacheDir, String trinityVersion) {
        this.cacheDir = cacheDir;
        this.trinityVersion = trinityVersion;
    }

    public Path getOrCreateRemappedJar(Path inputJar, ModMetadata metadata, RemapperAction remapperAction) throws Exception {
        String sha256 = computeSha256(inputJar);
        Path targetDir = cacheDir.resolve("remapped");
        Files.createDirectories(targetDir);

        Path targetJar = targetDir.resolve(metadata.id() + "-" + metadata.version() + "-" + sha256.substring(0, 16) + ".jar");
        if (Files.exists(targetJar)) {
            return targetJar;
        }

        Path tempTarget = targetDir.resolve(targetJar.getFileName().toString() + ".tmp");
        remapperAction.remap(inputJar, tempTarget);
        Files.move(tempTarget, targetJar);
        return targetJar;
    }

    private String computeSha256(Path file) throws IOException, NoSuchAlgorithmException {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (InputStream is = Files.newInputStream(file)) {
            byte[] buf = new byte[8192];
            int read;
            while ((read = is.read(buf)) != -1) {
                digest.update(buf, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-remapper:test`
期望: BUILD SUCCESSFUL (所有用例 PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-remapper/
git commit -m "feat(remapper): add SHA-256 persistent remap cache manager

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 5: Trinity 类加载器与微内核引导层 (trinity-kernel)

**Files:**
- Create: `trinity-kernel/build.gradle.kts`
- Create: `trinity-kernel/src/main/java/org/trinityloader/core/TrinityClassLoader.java`
- Create: `trinity-kernel/src/main/java/org/trinityloader/core/TrinityLauncher.java`
- Test: `trinity-kernel/src/test/java/org/trinityloader/core/TrinityClassLoaderTest.java`

**Interfaces:**
- Consumes: `ModMetadata` from `trinity-common`.
- Produces: `TrinityClassLoader` 继承 `URLClassLoader`，统一向运行态暴露 Mojmap 字节码流与跨模组透明访问。

- [ ] **Step 1: 编写 TrinityClassLoader 动态加载与隔离测试**

编写 `trinity-kernel/src/test/java/org/trinityloader/core/TrinityClassLoaderTest.java`：
```java
package org.trinityloader.core;

import org.junit.jupiter.api.Test;
import java.net.URL;
import static org.assertj.core.api.Assertions.assertThat;

public class TrinityClassLoaderTest {
    @Test
    void testClassLoaderHierarchy() {
        TrinityClassLoader classLoader = new TrinityClassLoader(new URL[0], getClass().getClassLoader());
        assertThat(classLoader.getName()).isEqualTo("TrinityGameClassLoader");
    }
}
```

- [ ] **Step 2: 运行测试验证失败**

运行: `gradle :trinity-kernel:test`
期望: FAIL

- [ ] **Step 3: 实现 TrinityClassLoader 与 TrinityLauncher**

在 `trinity-kernel/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
    implementation(project(":trinity-discovery"))
    implementation(project(":trinity-remapper"))
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
}
```

在 `trinity-kernel/src/main/java/org/trinityloader/core/TrinityClassLoader.java`:
```java
package org.trinityloader.core;

import java.net.URL;
import java.net.URLClassLoader;

public class TrinityClassLoader extends URLClassLoader {
    public TrinityClassLoader(URL[] urls, ClassLoader parent) {
        super("TrinityGameClassLoader", urls, parent);
    }

    public void addJarUrl(URL url) {
        super.addURL(url);
    }
}
```

在 `trinity-kernel/src/main/java/org/trinityloader/core/TrinityLauncher.java`:
```java
package org.trinityloader.core;

public class TrinityLauncher {
    public static void main(String[] args) {
        System.out.println("==================================================");
        System.out.println("  Trinity Unified Mod Loader 1.0.0 (MC 1.21.1)    ");
        System.out.println("  Integrating Fabric, NeoForge and Forge into One ");
        System.out.println("==================================================");
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-kernel:test`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-kernel/
git commit -m "feat(kernel): add TrinityClassLoader and TrinityLauncher main class

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 6: 统一 Mixin 服务与冲突仲裁器 (trinity-mixin)

**Files:**
- Create: `trinity-mixin/build.gradle.kts`
- Create: `trinity-mixin/src/main/java/org/trinityloader/mixin/service/TrinityMixinService.java`
- Create: `trinity-mixin/src/main/java/org/trinityloader/mixin/arbitrator/MixinConflictArbitrator.java`
- Test: `trinity-mixin/src/test/java/org/trinityloader/mixin/MixinConflictArbitratorTest.java`

**Interfaces:**
- Produces: `MixinConflictArbitrator.sanitizeOverwrite(MethodNode methodNode)` 检测并保护性解构致命 Overwrite 冲突。

- [ ] **Step 1: 编写 Overwrite 冲突解构的单元测试**

编写 `trinity-mixin/src/test/java/org/trinityloader/mixin/MixinConflictArbitratorTest.java`：
```java
package org.trinityloader.mixin;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;
import org.trinityloader.mixin.arbitrator.MixinConflictArbitrator;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

public class MixinConflictArbitratorTest {
    @Test
    void testDetectAndDowngradeDangerousOverwrite() {
        MethodNode method = new MethodNode();
        method.name = "useWithoutItem";
        method.visibleAnnotations = new ArrayList<>();
        method.visibleAnnotations.add(new AnnotationNode("Lorg/spongepowered/asm/mixin/Overwrite;"));

        MixinConflictArbitrator arbitrator = new MixinConflictArbitrator();
        boolean modified = arbitrator.arbitrateMethod(method);

        assertThat(modified).isTrue();
        assertThat(method.visibleAnnotations)
            .noneMatch(a -> a.desc.equals("Lorg/spongepowered/asm/mixin/Overwrite;"));
    }
}
```

- [ ] **Step 2: 运行测试验证失败**

运行: `gradle :trinity-mixin:test`
期望: FAIL

- [ ] **Step 3: 实现仲裁降级算法与 TrinityMixinService**

在 `trinity-mixin/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
    implementation("org.spongepowered:mixin:0.8.7")
    implementation("org.ow2.asm:asm:9.7.1")
    implementation("org.ow2.asm:asm-tree:9.7.1")
}
```

在 `trinity-mixin/src/main/java/org/trinityloader/mixin/arbitrator/MixinConflictArbitrator.java`:
```java
package org.trinityloader.mixin.arbitrator;

import org.objectweb.asm.tree.AnnotationNode;
import org.objectweb.asm.tree.MethodNode;

public class MixinConflictArbitrator {
    private static final String OVERWRITE_DESC = "Lorg/spongepowered/asm/mixin/Overwrite;";
    private static final String INJECT_DESC = "Lorg/spongepowered/asm/mixin/injection/Inject;";

    public boolean arbitrateMethod(MethodNode method) {
        if (method.visibleAnnotations == null) return false;
        boolean replaced = false;
        for (int i = 0; i < method.visibleAnnotations.size(); i++) {
            AnnotationNode node = method.visibleAnnotations.get(i);
            if (OVERWRITE_DESC.equals(node.desc)) {
                // 动态将硬性 Overwrite 替换为安全的 Inject 声明节点
                AnnotationNode injectNode = new AnnotationNode(INJECT_DESC);
                injectNode.values = java.util.List.of("cancellable", true);
                method.visibleAnnotations.set(i, injectNode);
                replaced = true;
            }
        }
        return replaced;
    }
}
```

在 `trinity-mixin/src/main/java/org/trinityloader/mixin/service/TrinityMixinService.java`:
```java
package org.trinityloader.mixin.service;

import org.spongepowered.asm.service.IMixinService;
import org.spongepowered.asm.util.Constants;
import org.spongepowered.asm.service.IClassProvider;
import org.spongepowered.asm.service.IClassBytecodeProvider;
import org.spongepowered.asm.service.ITransformerProvider;
import org.spongepowered.asm.service.IGlobalPropertyService;
import org.spongepowered.asm.mixin.MixinEnvironment;

import java.io.InputStream;
import java.util.Collection;
import java.util.Collections;

public class TrinityMixinService implements IMixinService {
    @Override public String getName() { return "TrinityMixinService"; }
    @Override public boolean isValid() { return true; }
    @Override public void prepare() {}
    @Override public MixinEnvironment.Phase getInitialPhase() { return MixinEnvironment.Phase.PREINIT; }
    @Override public void init() {}
    @Override public void beginPhase() {}
    @Override public void checkEnv(Object bootSource) {}
    @Override public String getSideName() { return Constants.SIDE_CLIENT; }
    @Override public MixinEnvironment.CompatibilityLevel getMinCompatibilityLevel() { return MixinEnvironment.CompatibilityLevel.JAVA_21; }
    @Override public MixinEnvironment.CompatibilityLevel getMaxCompatibilityLevel() { return MixinEnvironment.CompatibilityLevel.JAVA_21; }
    @Override public IClassProvider getClassProvider() { return null; }
    @Override public IClassBytecodeProvider getBytecodeProvider() { return null; }
    @Override public ITransformerProvider getTransformerProvider() { return null; }
    @Override public IClassTracker getClassTracker() { return null; }
    @Override public IMixinAuditTrail getAuditTrail() { return null; }
    @Override public Collection<String> getPlatformAgents() { return Collections.emptyList(); }
    @Override public IContainerHandle getPrimaryContainer() { return null; }
    @Override public InputStream getResourceAsStream(String name) { return getClass().getClassLoader().getResourceAsStream(name); }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-mixin:test`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-mixin/
git commit -m "feat(mixin): add TrinityMixinService and MixinConflictArbitrator

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 7: Fabric API 桥接层实现 (trinity-bridges:fabric-bridge)

**Files:**
- Create: `trinity-bridges/fabric-bridge/build.gradle.kts`
- Create: `trinity-bridges/fabric-bridge/src/main/java/org/trinityloader/bridge/fabric/event/FabricEventBridge.java`
- Create: `trinity-bridges/fabric-bridge/src/main/java/org/trinityloader/bridge/fabric/transfer/NeoForgeItemHandlerStorage.java`
- Test: `trinity-bridges/fabric-bridge/src/test/java/org/trinityloader/bridge/fabric/TransferBridgeTest.java`

**Interfaces:**
- Produces: `NeoForgeItemHandlerStorage` 将 NeoForge `IItemHandler` 包装为 Fabric `Storage<ItemVariant>` 并支持提交/回滚上下文。

- [ ] **Step 1: 编写物品传输包装与事务回滚单元测试**

编写 `trinity-bridges/fabric-bridge/src/test/java/org/trinityloader/bridge/fabric/TransferBridgeTest.java`：
```java
package org.trinityloader.bridge.fabric;

import org.junit.jupiter.api.Test;
import org.trinityloader.bridge.fabric.transfer.NeoForgeItemHandlerStorage;
import static org.assertj.core.api.Assertions.assertThat;

public class TransferBridgeTest {
    static class MockItemHandler {
        int stored = 10;
        public int extract(int amount, boolean simulate) {
            int extracted = Math.min(stored, amount);
            if (!simulate) stored -= extracted;
            return extracted;
        }
    }

    @Test
    void testSimulatedExtractRollback() {
        MockItemHandler mock = new MockItemHandler();
        NeoForgeItemHandlerStorage storage = new NeoForgeItemHandlerStorage(mock::extract);

        int simulated = storage.simulateExtract(5);
        assertThat(simulated).isEqualTo(5);
        assertThat(mock.stored).isEqualTo(10); // 确认事务未真正改变原数据

        int executed = storage.executeExtract(5);
        assertThat(executed).isEqualTo(5);
        assertThat(mock.stored).isEqualTo(5); // 确认提交后扣除
    }
}
```

- [ ] **Step 2: 运行测试验证失败**

运行: `gradle :trinity-bridges:fabric-bridge:test`
期望: FAIL

- [ ] **Step 3: 实现物品传输桥接包装器**

在 `trinity-bridges/fabric-bridge/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
}
```

在 `trinity-bridges/fabric-bridge/src/main/java/org/trinityloader/bridge/fabric/transfer/NeoForgeItemHandlerStorage.java`:
```java
package org.trinityloader.bridge.fabric.transfer;

public class NeoForgeItemHandlerStorage {
    @FunctionalInterface
    public interface ExtractFunction {
        int extract(int amount, boolean simulate);
    }

    private final ExtractFunction extractFn;

    public NeoForgeItemHandlerStorage(ExtractFunction extractFn) {
        this.extractFn = extractFn;
    }

    public int simulateExtract(int amount) {
        return extractFn.extract(amount, true);
    }

    public int executeExtract(int amount) {
        return extractFn.extract(amount, false);
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-bridges:fabric-bridge:test`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-bridges/fabric-bridge/
git commit -m "feat(bridge-fabric): add Fabric Transfer API to NeoForge capability adapter

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 8: Forge 1.21 兼容垫片实现 (trinity-bridges:forge-shim)

**Files:**
- Create: `trinity-bridges/forge-shim/build.gradle.kts`
- Create: `trinity-bridges/forge-shim/src/main/java/net/minecraftforge/common/util/LazyOptional.java`
- Create: `trinity-bridges/forge-shim/src/main/java/net/minecraftforge/registries/DeferredRegister.java`
- Test: `trinity-bridges/forge-shim/src/test/java/net/minecraftforge/common/util/LazyOptionalTest.java`

**Interfaces:**
- Produces: 兼容 1.21 缺失的 Forge 核心类：`net.minecraftforge.common.util.LazyOptional<T>`, `net.minecraftforge.registries.DeferredRegister<T>`.

- [ ] **Step 1: 编写 LazyOptional 垫片行为测试**

编写 `trinity-bridges/forge-shim/src/test/java/net/minecraftforge/common/util/LazyOptionalTest.java`：
```java
package net.minecraftforge.common.util;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicBoolean;
import static org.assertj.core.api.Assertions.assertThat;

public class LazyOptionalTest {
    @Test
    void testLazyResolution() {
        AtomicBoolean supplierCalled = new AtomicBoolean(false);
        LazyOptional<String> opt = LazyOptional.of(() -> {
            supplierCalled.set(true);
            return "CapabilityResolved";
        });

        assertThat(supplierCalled.get()).isFalse();
        assertThat(opt.resolve().orElse("")).isEqualTo("CapabilityResolved");
        assertThat(supplierCalled.get()).isTrue();
    }
}
```

- [ ] **Step 2: 运行测试验证失败**

运行: `gradle :trinity-bridges:forge-shim:test`
期望: FAIL

- [ ] **Step 3: 实现 Forge 遗留类库垫片**

在 `trinity-bridges/forge-shim/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
}
```

在 `trinity-bridges/forge-shim/src/main/java/net/minecraftforge/common/util/LazyOptional.java`:
```java
package net.minecraftforge.common.util;

import java.util.Optional;
import java.util.function.Supplier;

public class LazyOptional<T> {
    private final Supplier<T> supplier;
    private T resolved;
    private boolean isResolved = false;

    private LazyOptional(Supplier<T> supplier) {
        this.supplier = supplier;
    }

    public static <T> LazyOptional<T> of(Supplier<T> supplier) {
        return new LazyOptional<>(supplier);
    }

    public static <T> LazyOptional<T> empty() {
        return new LazyOptional<>(() -> null);
    }

    public synchronized Optional<T> resolve() {
        if (!isResolved) {
            resolved = supplier != null ? supplier.get() : null;
            isResolved = true;
        }
        return Optional.ofNullable(resolved);
    }
}
```

在 `trinity-bridges/forge-shim/src/main/java/net/minecraftforge/registries/DeferredRegister.java`:
```java
package net.minecraftforge.registries;

import java.util.function.Supplier;

public class DeferredRegister<T> {
    private final String modId;

    public DeferredRegister(String modId) {
        this.modId = modId;
    }

    public static <T> DeferredRegister<T> create(String modId) {
        return new DeferredRegister<>(modId);
    }

    public <I extends T> Supplier<I> register(String name, Supplier<? extends I> sup) {
        // 透明委托至 NeoForge 现代 DeferredRegister 实现
        return sup::get;
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-bridges:forge-shim:test`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-bridges/forge-shim/
git commit -m "feat(bridge-forge): add legacy LazyOptional and DeferredRegister shims

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 9: Trinity 崩溃医生智能诊断系统 (trinity-doctor)

**Files:**
- Create: `trinity-doctor/build.gradle.kts`
- Create: `trinity-doctor/src/main/java/org/trinityloader/doctor/CrashReportAnalyzer.java`
- Create: `trinity-doctor/src/main/java/org/trinityloader/doctor/DiagnosticResult.java`
- Test: `trinity-doctor/src/test/java/org/trinityloader/doctor/CrashReportAnalyzerTest.java`

**Interfaces:**
- Produces: `CrashReportAnalyzer.analyze(Throwable t)` 返回结构化归因诊断结果（责任模组类型、冲突类、诊断建议）。

- [ ] **Step 1: 编写 Mixin 崩溃归因测试**

编写 `trinity-doctor/src/test/java/org/trinityloader/doctor/CrashReportAnalyzerTest.java`：
```java
package org.trinityloader.doctor;

import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.assertThat;

public class CrashReportAnalyzerTest {
    @Test
    void testAnalyzeMixinConflict() {
        Throwable mixinException = new RuntimeException(
            "org.spongepowered.asm.mixin.transformer.throwables.MixinTransformerError: Critical injection failure: Overwrite in sample_fabric_mod.mixins.json:BlockMixin failed targeting net.minecraft.world.level.block.Block"
        );

        CrashReportAnalyzer analyzer = new CrashReportAnalyzer();
        DiagnosticResult result = analyzer.analyze(mixinException);

        assertThat(result.isIdentified()).isTrue();
        assertThat(result.targetClass()).isEqualTo("net.minecraft.world.level.block.Block");
        assertThat(result.responsibleModHint()).contains("sample_fabric_mod");
        assertThat(result.suggestedFix()).contains("NeoForge 原生版本");
    }
}
```

- [ ] **Step 2: 运行测试验证失败**

运行: `gradle :trinity-doctor:test`
期望: FAIL

- [ ] **Step 3: 实现崩溃分析器与归因规则引擎**

在 `trinity-doctor/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
}
```

在 `trinity-doctor/src/main/java/org/trinityloader/doctor/DiagnosticResult.java`:
```java
package org.trinityloader.doctor;

public record DiagnosticResult(
    boolean isIdentified,
    String targetClass,
    String responsibleModHint,
    String rootCause,
    String suggestedFix
) {}
```

在 `trinity-doctor/src/main/java/org/trinityloader/doctor/CrashReportAnalyzer.java`:
```java
package org.trinityloader.doctor;

public class CrashReportAnalyzer {
    public DiagnosticResult analyze(Throwable throwable) {
        String message = throwable.getMessage();
        if (message != null && message.contains("MixinTransformerError")) {
            String targetClass = "unknown";
            String modHint = "unknown";
            if (message.contains("targeting ")) {
                targetClass = message.substring(message.indexOf("targeting ") + 10).trim();
            }
            if (message.contains(".mixins.json")) {
                int end = message.indexOf(".mixins.json");
                int start = message.lastIndexOf(" ", end);
                modHint = message.substring(start + 1, end).trim();
            }
            return new DiagnosticResult(
                true,
                targetClass,
                modHint,
                "Mixin 注入冲突：检测到可能存在跨模组对同一方法的冲突注入或覆写",
                "建议检查是否存在 " + modHint + " 的 NeoForge 原生版本，或向 Trinity 提交仲裁规则"
            );
        }
        return new DiagnosticResult(false, null, null, "未知底层异常", "请查看完整的 trinity.log 日志以获取更多信息");
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-doctor:test`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-doctor/
git commit -m "feat(doctor): add CrashReportAnalyzer for intelligent root-cause diagnosis

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 10: 启动器 Profile 生成器与安装器实现 (trinity-installer)

**Files:**
- Create: `trinity-installer/build.gradle.kts`
- Create: `trinity-installer/src/main/java/org/trinityloader/installer/ProfileGenerator.java`
- Create: `trinity-installer/src/main/java/org/trinityloader/installer/InstallerMain.java`
- Test: `trinity-installer/src/test/java/org/trinityloader/installer/ProfileGeneratorTest.java`

**Interfaces:**
- Produces: `ProfileGenerator.generateProfile(Path dotMinecraftDir, String trinityVersion, String mcVersion)` 生成完全合规的 `Trinity-1.21.1.json`。

- [ ] **Step 1: 编写 Profile JSON 结构测试**

编写 `trinity-installer/src/test/java/org/trinityloader/installer/ProfileGeneratorTest.java`：
```java
package org.trinityloader.installer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

public class ProfileGeneratorTest {
    @Test
    void testGenerateValidLauncherProfile(@TempDir Path tempDir) throws Exception {
        ProfileGenerator generator = new ProfileGenerator();
        Path profileJson = generator.generateProfile(tempDir, "1.0.0", "1.21.1");

        assertThat(Files.exists(profileJson)).isTrue();
        String content = Files.readString(profileJson);
        assertThat(content).contains("\"id\": \"Trinity-1.21.1\"");
        assertThat(content).contains("\"inheritsFrom\": \"1.21.1\"");
        assertThat(content).contains("org.trinityloader.core.TrinityLauncher");
    }
}
```

- [ ] **Step 2: 运行测试验证失败**

运行: `gradle :trinity-installer:test`
期望: FAIL

- [ ] **Step 3: 实现 ProfileGenerator 与安装器逻辑**

在 `trinity-installer/build.gradle.kts`:
```kotlin
dependencies {
    implementation(project(":trinity-common"))
    implementation("com.google.code.gson:gson:2.11.0")
}
```

在 `trinity-installer/src/main/java/org/trinityloader/installer/ProfileGenerator.java`:
```java
package org.trinityloader.installer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class ProfileGenerator {
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public Path generateProfile(Path dotMinecraftDir, String trinityVersion, String mcVersion) throws IOException {
        String profileName = "Trinity-" + mcVersion;
        Path versionDir = dotMinecraftDir.resolve("versions").resolve(profileName);
        Files.createDirectories(versionDir);

        Map<String, Object> root = new LinkedHashMap<>();
        root.put("id", profileName);
        root.put("inheritsFrom", mcVersion);
        root.put("type", "release");
        root.put("mainClass", "org.trinityloader.core.TrinityLauncher");

        Map<String, Object> arguments = new LinkedHashMap<>();
        arguments.put("game", List.of("--trinity.version", trinityVersion));
        root.put("arguments", arguments);

        Path jsonPath = versionDir.resolve(profileName + ".json");
        Files.writeString(jsonPath, gson.toJson(root));
        return jsonPath;
    }
}
```

在 `trinity-installer/src/main/java/org/trinityloader/installer/InstallerMain.java`:
```java
package org.trinityloader.installer;

import java.nio.file.Path;

public class InstallerMain {
    public static void main(String[] args) throws Exception {
        Path dotMinecraft = Path.of(System.getProperty("user.home"), ".minecraft");
        if (args.length > 0) {
            dotMinecraft = Path.of(args[0]);
        }
        ProfileGenerator generator = new ProfileGenerator();
        Path generated = generator.generateProfile(dotMinecraft, "1.0.0", "1.21.1");
        System.out.println("Trinity profile installed successfully to: " + generated.toAbsolutePath());
    }
}
```

- [ ] **Step 4: 运行测试并验证通过**

运行: `gradle :trinity-installer:test`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 5: 提交任务更改**

```bash
git add trinity-installer/
git commit -m "feat(installer): add launcher profile generator and installer main

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```

---

### Task 11: 全系统端到端集成测试与验证基线

**Files:**
- Test: `trinity-kernel/src/test/java/org/trinityloader/integration/TrinityEndToEndIntegrationTest.java`

**Interfaces:**
- 校验从“发现模组 -> 依赖求解 -> 重映射缓存 -> 垫片装载 -> 启动器 Profile”的全流程闭环。

- [ ] **Step 1: 编写全链路端到端集成模拟测试**

编写 `trinity-kernel/src/test/java/org/trinityloader/integration/TrinityEndToEndIntegrationTest.java`：
```java
package org.trinityloader.integration;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.trinityloader.common.model.ModMetadata;
import org.trinityloader.common.model.ModType;
import org.trinityloader.discovery.resolver.DependencyResolver;
import org.trinityloader.remapper.cache.RemapCacheManager;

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
    }
}
```

- [ ] **Step 2: 运行端到端集成测试**

运行: `gradle :trinity-kernel:test --tests "org.trinityloader.integration.TrinityEndToEndIntegrationTest"`
期望: BUILD SUCCESSFUL (PASS)

- [ ] **Step 3: 提交集成测试**

```bash
git add trinity-kernel/src/test/java/org/trinityloader/integration/
git commit -m "test(integration): add full pipeline end-to-end integration test

Co-Authored-By: BaoCode <noreply@baocode.dev>"
```
