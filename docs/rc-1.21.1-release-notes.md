# Trinity 1.21.1 RC 发布说明与兼容矩阵

## 运行环境与发布产物

本版本面向 Minecraft 1.21.1 与 NeoForge 21.1.264，要求 Java 21 及以上运行环境。生产部署依赖三个独立构建产物，均由 Gradle 构建输出。

- `trinity-runtime-1.0.0-rc.1-all.jar`（运行时主模组，位于 `trinity-runtime-neoforge/build/libs/`）
- `trinity-early-locator-1.0.0-rc.1-all.jar`（服务层早期定位器与 `IDependencyLocator` SPI 提供者，位于 `trinity-runtime-neoforge/build/libs/`）
- `trinity-installer-1.0.0-rc.1-all.jar`（独立安装器 CLI/GUI，位于 `trinity-installer/build/libs/`）

Fabric API 兼容策略默认采用自托管垫片加官方 `fabric-api.jar` 路线（Option A）。Forgified Fabric API 路线（Option B）的实测评估与构建任务 `trinityFatRuntimeModFfapi` 归档于 [2026-12-12-fabric-api-strategy-option-b-evaluation.md](adr/2026-12-12-fabric-api-strategy-option-b-evaluation.md)。

## 真实模组兼容矩阵

固定验证模组清单位于 [real-mods.json](../trinity-runtime-neoforge/gradle/real-mods.json)，所有条目均绑定 Modrinth 下载地址与 SHA-512 校验值。

| 模组 | 生态 | 固定版本 | 服务端 GameTest | 离线打包双端 | 验证内容 |
| --- | --- | --- | --- | --- | --- |
| Fabric API | Fabric | `0.116.17+1.21.1` | 通过 | 通过 | 嵌套 JiJ 合并、`fabric-data-attachment-api-v1` 与 `fabric-convention-tags-v2` 早期 Mixin、服务端数据包挂载 |
| AppleSkin | Fabric | `3.0.6+mc1.21` | 通过 | 通过 | S2C 通道注册、双端 `appleskin:exhaustion` 同步应用、`assets/appleskin/appleskin.png` 客户端资源读取 |
| Clumps | Fabric | `19.0.0.1` | 通过 | 通过 | `IClumpedOrb` 早期 Mixin 注入、经验球合并（5 + 7 = 12）与单次拾取 |
| FerriteCore | Fabric | `7.0.3` | 通过 | 通过 | `FastMapStateHolder` 早期 Mixin 与 Access Widener 转 Access Transformer |
| Jade | Fabric | `15.10.6+fabric` | 通过 | 通过 | `KeyAccess` 注入、客户端按键绑定、`jade` 网络通道与 `assets/jade/jade_themes/dark.json` 读取 |
| Mouse Tweaks | Forge | `1.21-2.26-forge` | 通过（服务端自动跳过） | 通过 | `@Mod` 发现、`MouseTweaksForge` 实例化与 `MinecraftForge.EVENT_BUS` 的 4 类 `ScreenEvent` 桥接 |
| Chunky | Forge | `1.4.23` | 通过 | 服务端已验证 | 双端 `@Mod` 实例化、`ModList`/`FMLPaths` 垫片、`ServerStartingEvent`/`RegisterCommandsEvent` 桥接与 `/chunky` 命令注册 |

## RC 核心能力摘要

- 服务层早期定位器与运行时主模组严格隔离，并经 `trinityVerifyRuntimeArtifactSplit` 自动化校验。
- 支持 Fabric Access Widener 自动转换为 NeoForge Access Transformer，并合并嵌套 JiJ 库至单一缓存 `GAMELIBRARY` JAR。
- 客户端与服务端均通过 NeoForge `AddPackFindersEvent` 自动挂载 Trinity 发现的 Fabric 模组 `assets/` 与 `data/` 资源包。
- `TomlMetadataScanner` 支持完整 Maven 区间规范化（含 `[1.21,1.22)` 等有界区间），并在打包独立服务端缺少 `org.tomlj` 时自动回退至零依赖 TOML 解析器。
- `MixinAudit` 自动校验模组自身 JAR、游戏 JAR 与运行时类加载器，并在独立服务端跳过客户端专用目标类，使 6 模组离线打包双端与 7 模组严格 GameTest 的核心降级数量均为 0。
- 嵌套库合并按文件名排序后再计算哈希，客户端与服务端热启动实现 100% 字节级缓存复用。

## 安装器升级、校验与回滚

在已安装 NeoForge 21.1.264 基础配置的 `.minecraft` 目录中运行安装器，可传入可选的 SHA-256 参数进行安装前完整性校验。

```powershell
java -jar trinity-installer/build/libs/trinity-installer-1.0.0-rc.1-all.jar `
  --cli `
  <minecraftDir> 1.0.0-rc.1 1.21.1 `
  --production 1.21.1-neoforge-21.1.264 `
  --runtime-mod trinity-runtime-neoforge/build/libs/trinity-runtime-1.0.0-rc.1-all.jar `
  --early-locator trinity-runtime-neoforge/build/libs/trinity-early-locator-1.0.0-rc.1-all.jar `
  --runtime-sha256 <runtimeSha256> `
  --early-locator-sha256 <locatorSha256>
```

若目标目录已存在旧版 `trinity-runtime-*.jar`、`trinity-early-locator-*.jar` 或 `Trinity-1.21.1.json`，安装器会在覆盖前将其备份至 `<minecraftDir>/.trinity/backups/upgrade-<timestamp>/`，自动清理旧版本残留 JAR，并在控制台输出对应的回滚恢复路径。

## 诊断日志汇总工具

使用 `trinity-doctor` 的 `DoctorMain` 可解析任意一次运行的 `latest.log` 或控制台日志，输出 NeoForge / Fabric / Forge 模组分类清单、核心降级诊断与可选集成跳过统计。

```powershell
.\gradlew.bat --offline :trinity-doctor:jar
java -cp trinity-doctor/build/libs/trinity-doctor-1.0.0-rc.1.jar `
  org.trinityloader.doctor.DoctorMain <path-to-latest.log>
```

## 全量回归验收命令

在仓库根目录使用 PowerShell 执行完整构建、单元测试、产物隔离校验与 7 模组严格 GameTest（9 项验收断言）。

```powershell
.\gradlew.bat --offline --console=plain test `
  :trinity-runtime-neoforge:trinityFatRuntimeMod `
  :trinity-runtime-neoforge:trinityEarlyLocatorJar `
  :trinity-runtime-neoforge:trinityVerifyRuntimeArtifactSplit `
  :trinity-installer:fatJar

.\gradlew.bat --offline --console=plain `
  -PtrinityEarlyMixin -PtrinityGametest -PtrinityStrictRealMods `
  -PtrinityServerRunDir=build/beta-p4-gametest-server `
  :trinity-runtime-neoforge:runServer
```

离线打包双端（6 模组冷启动与热启动缓存复用验收）可执行以下脚本序列。

```powershell
python build/alpha-production/prepare.py rc-final --port 25576
python build/alpha-production/launch.py rc-final cold pair
python build/alpha-production/launch.py rc-final warm pair
```

## 已知边界

- 可选联动目标（如未安装 JEI 时 AppleSkin 的 `JEIRenderHelperMixin`）归类为 `optional-skipped`，不计入核心降级。
- Forge 生态当前覆盖 `@Mod` 构造、`MinecraftForge.EVENT_BUS`、`ModList`、`ModLoadingContext`、`FMLJavaModLoadingContext`、`FMLPaths`、`ScreenEvent` 与服务端生命周期/命令事件。更深层的 Forge 能力系统（Capability、自定义网络信道等）留待后续版本按需扩展。
