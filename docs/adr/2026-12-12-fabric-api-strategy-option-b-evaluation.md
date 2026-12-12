# ADR: Fabric API 支撑路线评估（自研垫片路线 A vs Forgified Fabric API 方案 B）

- **日期**: 2026-12-12
- **状态**: 已完成实测评估并形成选型结论
- **测试基准**: Minecraft 1.21.1、NeoForge 21.1.264、5 个锁定 Fabric 模组（`appleskin 3.0.6+mc1.21`、`clumps 19.0.0.1`、`ferrite-core 7.0.3`、`jade 15.10.6+fabric`，以及路线 A 的 `fabric-api 0.116.17+1.21.1` / 路线 B 的 `forgified-fabric-api 0.116.15+2.3.6+1.21.1`）

## 实验构建与复现方式

- **方案 A（默认路线）**
  - 运行时产物：`trinity-runtime-1.0.0-SNAPSHOT-all.jar`（7,694,412 字节）+ 官方 `fabric-api.jar`（2,452,735 字节）
  - 复现命令：`python build/alpha-production/prepare.py beta-p2-final3` 后分别执行 `launch.py beta-p2-final3 cold pair` 与 `warm pair`
- **方案 B（FFAPI 独立实验构建）**
  - 运行时产物：`trinity-runtime-1.0.0-SNAPSHOT-all-ffapi.jar`（7,595,423 字节，通过 Gradle 任务 `trinityFatRuntimeModFfapi` 剥离 `net/fabricmc/fabric/api/**`、`net/fabricmc/loader/api/**` 与 `net/fabricmc/api/**`）+ `forgified-fabric-api-0.116.15+2.3.6+1.21.1.jar`（5,612,888 字节）
  - 运行期适配：`TrinityMod` 检测到 `fabric_api` 已加载时，自动关闭 Trinity 自身的事件/网络/创造栏桥接与 `FabricLoader` 垫片安装，并将客户端环境初始化提前至 `RegisterKeyMappingsEvent`（`EventPriority.HIGH`）
  - 复现命令：`python build/alpha-production/prepare.py beta-p3-ffapi4 --ffapi` 后执行 `launch.py beta-p3-ffapi4 cold pair`

## 实测对照数据

| 指标 | 方案 A（自研垫片 + 官方 Fabric API） | 方案 B（FFAPI `0.116.15+2.3.6+1.21.1`） |
| --- | --- | --- |
| 5 模组冷/热联机验收 | 冷启动退出码 0、热启动退出码 0，全部探针通过 | 服务端到达 `P5_GAME_READY`；客户端在资源重载阶段因 `ThemeHelper` 缺失默认主题失败 |
| 客户端入口点降级数 | 0 | 修复初始化时机前 1（`KeyBindingHelper`）；提前至 `RegisterKeyMappingsEvent` 后 0 |
| 客户端 Mixin 目标降级数 | 4（`fabric-dimensions-v1` 2 项 + `jade` 2 项） | 2（仅 `jade` 2 项，`fabric-dimensions-v1` 清零） |
| 重映射缓存产物数（`remapped_count`） | 77（含 Fabric API 内嵌子模块） | 8（仅业务模组与早阶段合成包） |
| 服务端冷启动就绪耗时 | ~60s | ~30s |
| 外部产物总大小（运行时 + API） | ~10.15 MB | ~13.21 MB |

## 方案 B 暴露的三个结构性耦合问题

1. **JPMS 加载器包冲突**：FFAPI 内嵌了 `forgified-fabric-loader`，同时导出 `net.fabricmc.loader.api.*` 与 `net.fabricmc.api.*`。Trinity 必须同时剥离 Fabric API 垫片与自身的 `FabricLoader` 垫片，导致 Trinity 发现的 Fabric 模组无法直接出现在 `FabricLoader.getInstance()` 的容器视图中。
2. **生命周期窗口耦合**：FFAPI 的 `KeyBindingHelper` 强依赖 NeoForge 的 `RegisterKeyMappingsEvent` 窗口，而 Trinity 原有 `ClientModInitializer` 调度在 `FMLClientSetupEvent` 阶段，需要针对 FFAPI 单独调整客户端初始化时机。
3. **资源包与 `ModList` 归属断层**：FFAPI 的 `fabric-resource-loader-v0` 仅挂载注册在 NeoForge `ModList` / `forgified-fabric-loader` 中的模组资源包。由于 Trinity 通过 `GAMELIBRARY` 定位器加载 Fabric 模组，`jade.jar` 的 `assets/` 未被 FFAPI 资源加载器挂载，导致 `snownee.jade.impl.theme.ThemeHelper.apply` 抛出 `Missing default theme`。要彻底解决此问题，Trinity 需要将所有 Fabric 模组以完整 FML `IModFile` 形态注册进 NeoForge，架构上会演变为与 Sinytra Connector 高度重叠的路线。

## 选型结论

- **长期主线维持方案 A（自研核心垫片 + 官方 `fabric-api.jar`）**：方案 A 已在 5 个锁定真实模组上实现冷/热启动联机全绿与 0 入口点降级，不引入第三方兼容层依赖，且保持 Trinity 对 `FabricLoader`、资源包与生命周期的完整控制权。
- **保留 `trinityFatRuntimeModFfapi` 与 `--ffapi` 实验开关**：作为后续回归基准与架构对照工具，不作为默认发布产物。
