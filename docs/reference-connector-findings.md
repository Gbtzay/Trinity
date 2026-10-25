# Sinytra Connector / Forgified Fabric API 参考研读（阶段 1 产出）

> 来源：github.com/Sinytra/Connector 与 github.com/Sinytra/ForgifiedFabricAPI（Apache-2.0），
> 2026-10 快照，对应 Connector 支持 NeoForge 21.1 / MC 1.21.1 的现代架构。
> 本文档记录 Trinity 批判性（扬弃）参考的结论与具体映射。

## 1. Connector 现代架构速写（与我们对照）

Connector 不再使用 ITransformationService（旧版方案），而是走 **NeoForge 21.1 FML 的官方 SPI 扩展缝**：

| SPI 接口 | Connector 实现 | 作用 |
|---|---|---|
| `IModFileCandidateLocator` / `IDependencyLocator` | `ConnectorLocator.scanMods` | 在 **FML mod 发现阶段**接管 Fabric mod |
| `IModFileReader` | `ConnectorModFileReader` | 读 fabric.mod.json 生成 Stub mod 文件 |
| `IModLanguageLoader` | `ConnectorPrelaunch` / launchpad 的 Fabric 语言加载器 | fabric mod 以一等 FML mod 身份构造 |
| `ClassProcessor` | `ConnectorClassProcessor` 等 | 字节码修补管线 |

数据流：mods 目录 → Stub 发现 → `JarTransformer.transform()` **离线整体 jar 转换**
（intermediary→Mojmap 重映射 + 行为修补 + 生成 adapter mixin jar）→ 转换后 jar 经
`FabricModFactory.createModFile` 变成正常 FML mod 文件 → **FML 内建 mixin 管线**
（`FMLMixinService`/`FMLMixinClassProcessor`）托管全部 mixin → fabric-loader（forgified 补丁版）
在 `ConnectorEarlyLoader.init` 完成入口点调度。

## 2. 三个可直接移植的机制

### 2.1 mixin 时机（根治我们 TagKey/attachment 边界）

关键事实：**NeoForge 21.1 FML 内建 mixin 支持，注册发生在 mod 发现阶段之后、任何游戏类加载之前**。
我们的 `FabricMixinRegistrar` 在 mod construction 期调 `Mixins.addConfiguration` 太晚——
目标类（TagKey 等）此时已加载。

移植方案（不必整体改架构）：注册一个 `IDependencyLocator`（或 `IModFileCandidateLocator`），
在其中扫描 mods 目录的 fabric.mod.json 并**提前注册 mixin 配置**。我们的运行时重映射缓存
（RemapCacheManager）与 mixin 后处理（MixinRemapProcessor）已就绪，只缺这个早期触发点。
配套：FML 21.1 的 `FMLMixinService` 提供与 fabric mixin fork 兼容的服务（我们 trinity-mixin
已有自己的 service，需要评估切换或共存）。

### 2.2 MixinTransformSafeguard（预检会失败的 mixin）

`JarTransformer` 转换时产出 `AuditTrail`（哪些 mixin 类/方法在当前目标上会失败），
`MixinTransformSafeguard` 在启动前聚合并**拒绝启动并列出明细**（可配置关闭）。

移植映射：Trinity 的重映射管线（TrinityRemapEngine + MixinRemapProcessor）可以在
`applyMixinRemap` 时同样预检 mixin 可应用性，把结果写入降级登记表——"预检降级"比
"运行时 LinkageError 降级"提前一个生命周期，且能覆盖 required mixin 硬崩溃的场景。

### 2.3 SplitPackageMerger（JPMS split-package 通用解）

我们在 fat runtime mod 上用手工白名单解决的模块层包冲突，Connector 有系统化方案：
`SplitPackageMerger.mergeSplitPackages` 按 FML 已加载模块的包集合过滤转换后 jar 的路径。
若 Trinity 未来需要把 fabric mod 类放进模块层（而非自有 classloader），此方案直接可用。

## 3. 依赖版图（阶段 2 试验对象）

- **forgified-fabric-loader**：打过补丁的真实 fabric-loader（`org.sinytra` 组），提供完整
  loader 实现（元数据/入口点/自定义值全真数据）——对应我们 29 个垫片类中的 loader 面。
- **Forgified Fabric API（FFAPI）**：fabric-api 全模块为 NeoForge 重编译的发行物
  （含网络模块的原生 NeoForge 实现）。阶段 2 直接以伴随库试验。
- **adapter / BytecodeFixerUpper**：运行时字节码修补库（生成 adapter mixin）——暂不引入，
  属于"深度修补"路线，与我们降级隔离路线取向不同。

## 4. 扬弃结论

**拿**：早期注册触发点（SPI locator）、mixin 预检审计、split-package 合并、
FFAPI 作为 API 面规格书与潜在伴随库、compat 分类方法论。

**不拿**：整体"fabric mod 变 FML 一等 mod + 离线全 jar 转换"架构（与 Trinity 自有
kernel/生命周期/降级观测体系冲突，且引入双上游版本耦合）；forgified-fabric-loader
整体替换我们的 loader 垫片（阶段 3 依数据再议）；BytecodeFixerUpper 运行时修补路线。

**身份确认**：Trinity 的差异化 = 生产部署链路（安装器/自举 classpath）+ 降级可观测性
（Doctor/登记表）+ 细粒度隔离 + 多版本抽象。参考 Connector 解决"怎么更早、更全"，
不照搬"怎么变成另一个 Connector"。

## 5. 后续行动

1. [阶段2] FFAPI 伴随库生产试验（类冲突观察 → 降级变化测量）
2. [短期] mixin 预检审计并入 MixinRemapProcessor
3. [中期] IDependencyLocator 早期 mixin 注册（根治时机类边界）
4. [配套] 评估 NeoForge GameTest 作为功能级验收基建（Connector 的测试方法论）


## 6. 阶段 2 试验结果（FFAPI 伴随库，方案 A）

**结论：当前架构下垫片与 FFAPI 不可共存——模块层硬失败。**

实测（生产客户端，5 真实模组 + Trinity + Forgified Fabric API 0.116.15+2.3.6）：

```
ResolutionException: Modules fabric_lifecycle_events_v1 and trinity export package
net.fabricmc.fabric.api.event.lifecycle.v1 to module neoforge
```

FFAPI 以 45 个 jar-in-jar 模块成为 FML 一等 mod（589 API 类 + 381 实现类），与
Trinity fat mod 的垫片包在 JPMS 解析期双导出冲突——不是运行时遮蔽问题，是启动即死。

**有价值的正面发现**：FFAPI 的 lifecycle impl 自带 NeoForge 事件接线
（`LifecycleEventsImpl` 直接挂 NeoForge 事件总线），且其 mods.toml 只依赖 neoforge/minecraft
（不依赖 Connector）——意味着**方案 B（剥离重叠垫片，FFAPI 作唯一 fabric.api 提供方）技术上成立**：
- 编译期：垫片类退化为编译契约（FFAPI jar 作 compileOnly）
- 运行期：fabric mod 与 Trinity 自身代码均解析到 FFAPI 的实现，事件/网络由 FFAPI 原生 NeoForge 接线
- Trinity 保留：RegisterEvent 窗口调度、FabricLoader 垫片、发现/重映射管线、降级体系

方案 B 属于阶段 3 架构决策（垫片层大幅退役，Trinity 身份进一步聚焦管线+部署+观测），
建议在 mixin 预检与早期注册两个短期移植完成后，以"降级数与功能可用性对比"数据驱动决策。


## 7. 实测补充：mixin 时机边界的量化（Clumps 案例）

GameTest 功能级探针 + `-Xlog:class+load` 量化了时机边界的真实规模：
`net.minecraft.world.entity.ExperienceOrb` 在 **~10.6s** 加载，
`FabricMixinRegistrar`（mod 构造期）在 **~19.2s** 才注册 mixin 配置——
目标类在注册前 9 秒已被转换。这把"早期注册"从定性判断变成定量事实：
mod 侧任何注册时机都晚于游戏类加载，根治只能走 pre-mod 入口
（SPI `IDependencyLocator`/`IModFileCandidateLocator`，即 Connector 的路线）。

已落地的半个修复：ModLauncher 的 mixin 类解析走 TCCL
（`ModLauncherClassProvider.findClass` 实测），registrar 现在把 Trinity 游戏
类加载器提升为全线程 TCCL（27 线程，InnocuousThread 安全跳过）——
这解决了"mixin 类引用自身辅助类型"的可见性半边，时机半边仍需 pre-mod 入口。
