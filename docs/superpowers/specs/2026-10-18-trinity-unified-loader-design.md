# 三位一体计划 (Project Trinity)：全兼容统一模组加载器技术规范

**文档版本：** 1.0.0  
**制定日期：** 2026-10-18  
**目标游戏版本：** Minecraft 1.21.1  
**状态：** 评审通过 (Approved)  

---

## 1. 概述与核心愿景 (Overview & Vision)

**三位一体计划（Project Trinity）** 旨在打破 Minecraft 模组生态长期以来的加载器割裂局面（Fabric、NeoForge、Forge 三足鼎立）。Trinity 通过自研独立的根级类加载器（Root Loader）、构建微内核变换管道、引入持久化重映射缓存，并在 NeoForge 现代基底上深度融合 Fabric API 转译体系与 Forge 1.21 兼容垫片，打造真正的 **“零感知、一键混用”** 的全兼容模组加载器。

### 1.1 核心目标 (Goals)
1. **单一游戏目录全混用：** 玩家和整合包作者仅需安装 Trinity 运行环境，即可将原生的 Fabric 模组（`.jar`）、NeoForge 模组（`.jar`）和 Forge 模组（`.jar`）直接放置于同一个 `mods` 文件夹内无缝协同运行。
2. **单一 Mojmap 世界观（Single Truth World）：** 游戏运行时以 Mojang 官方映射（Mojmap）作为唯一规范命名空间，消除符号混淆差异。
3. **原生级性能与秒级加载：** Fabric 模组的 Intermediary 转译结果采用 SHA-256 校验和落盘持久化缓存，二次启动实现零开销秒启；NeoForge 原生模组零转换损耗直通。
4. **全生态互通互操作（Cross-Ecosystem Interoperability）：** 打通 Fabric Transfer API 与 NeoForge 现代 Capabilities（物品、流体、能量），使跨加载器的管道与机器实现双向自动化交互。
5. **智能故障诊断（Trinity Crash Doctor）：** 运行时拦截底层 Mixin 与类转换冲突，将晦涩的字节码堆栈翻译为通俗的“冲突归因与排错建议”。

### 1.2 非目标 (Non-Goals)
1. 本规范首发版本专注 Minecraft 1.21.1，不兼容 1.12.2、1.16.5 等旧版架构。
2. 不支持利用原生 C++ JNI/Hook 深度侵入非标准 JVM 内部未导出的非公开 API 的黑客类模组。

---

## 2. 总体架构与系统拓扑 (Architecture & System Topology)

Trinity 采用“微内核 + 分层变换管道”的架构模型，共分为 5 个逻辑层级：

```
+-------------------------------------------------------------------------+
|                  Minecraft 1.21.1 游戏运行态 (Game Runtime)             |
+-------------------------------------------------------------------------+
| [Layer 4: 模组生态层 (Mod Ecosystem)]                                   |
|   Fabric 模组 (.jar)    |  NeoForge 模组 (.jar)   |  Forge 模组 (.jar)  |
+-------------------------------------------------------------------------+
| [Layer 3: 统一语义与 API 兼容层 (Trinity API & Shims)]                  |
|   - Fabric API Bridge (事件/网络/流体/渲染 映射到 NeoForge 原生)        |
|   - Forge 1.21 Shim   (Capabilities -> Data Attachments, EventBus 桥接) |
|   - NeoForge Runtime  (原生直通透传，零损耗)                             |
+-------------------------------------------------------------------------+
| [Layer 2: 统一变换与 Mixin 仲裁服务 (Unified Transform & Mixin Engine)] |
|   - TrinityMixinService: 统一调度三方 Mixin 配置，集中仲裁优先级与冲突   |
|   - Bytecode Transformer: 合并 NeoForge 1.21 基础 Patch 与 Forge 钩子   |
|   - Fast Remapper: 将 Fabric 的 Intermediary 字节码高速转译至 Mojmap    |
+-------------------------------------------------------------------------+
| [Layer 1: 统一依赖与元数据发现器 (Unified Mod Discovery Engine)]         |
|   - 扫描 mods 目录，解析 fabric.mod.json / neoforge.mods.toml / mods.toml|
|   - 统一构建三方统一依赖有向无环图（DAG），检测缺失与版本冲突           |
+-------------------------------------------------------------------------+
| [Layer 0: Trinity 微内核引导层 (Micro-Kernel Bootstrapper)]              |
|   - 独立 Main Class (org.trinityloader.core.TrinityLauncher)            |
|   - TrinityClassLoader: 基于 Java 21 的层级化类加载架构                 |
|   - 持久化缓存系统 (.minecraft/.trinity/cache/)                          |
+-------------------------------------------------------------------------+
```

---

## 3. 子系统详细规范 (Subsystem Specifications)

### 3.1 引导层与类加载器架构 (Micro-Kernel & ClassLoader)

#### 3.1.1 启动引导
- **主启动类：** `org.trinityloader.core.TrinityLauncher`
- **JVM 环境要求：** Java 21 (64-bit)
- **启动参数配置：** 兼容 Mojang 官方启动参数，附加 `--trinity.version <ver>` 及 `--trinity.gameDir <dir>`。

#### 3.1.2 类加载器层级 (ClassLoader Hierarchy)
1. **BootClassLoader (JDK 根加载器)：** 基础运行时（`java.base` 等）。
2. **TrinityKernelClassLoader：** 隔离加载 Trinity 内核自身、ASM 9.7、TinyRemapper 及元数据解析库。此隔离层避免向游戏运行时泄漏 Trinity 专有依赖。
3. **TrinityGameClassLoader：** 转换期与运行期核心加载器。所有打桩后的 Minecraft 核心类、NeoForge 补丁类、以及经转译后的三方模组均由本 ClassLoader 统一定义，确保类型系统对等，跨模组反射与直接类引用无壁垒。

---

### 3.2 动态重映射与持久化缓存 (Remapping & Caching Engine)

#### 3.2.1 运行时重映射规范
- **输入：** 使用 Fabric 编译标准（基于 Intermediary 映射）的 JAR。
- **输出：** 符合 1.21.1 Mojang 官方映射的字节码结构。
- **映射规则库：** Trinity 内核内嵌 `mappings/1.21.1-intermediary-to-mojmap.tiny` 静态字典。
- **转译范围：**
  - 类继承结构与泛型签名；
  - 方法指令调用（INVOKEVIRTUAL, INVOKESTATIC, INVOKESPECIAL, INVOKEINTERFACE）；
  - 字段访问指令（GETFIELD, PUTFIELD, GETSTATIC, PUTSTATIC）；
  - `fabric.mod.json` 中声明的 `mixins`、`accessWidener` 文件内容与类目标识。

#### 3.2.2 持久化缓存协议
- **缓存根目录：** `.minecraft/.trinity/cache/`
- **缓存文件命名规范：** `remapped/<modid>-<version>-<content-sha256>.jar`
- **索引清单：** `cache/index.json`，记录模组最后修改时间（mtime）、文件大小、SHA-256 及 Trinity 映射器版本。
- **缓存失效触发条件：**
  - 模组 JAR 被替换或内容发生变化；
  - Trinity 核心版本升级；
  - 用户启动时指定参数 `--trinity.cleanCache`。

---

### 3.3 统一 Mixin 仲裁服务 (Unified Mixin Service)

#### 3.3.1 服务实现
- Trinity 实现 SpongePowered Mixin 标准服务接口 `org.spongepowered.asm.service.IMixinService`，全权掌管全局静态状态 `MixinEnvironment`。
- 严禁任何子系统在内部重复初始化次级 Mixin 引擎。

#### 3.3.2 配置聚合与解析
- 扫描并注册全部 Mixin 声明文件：
  - Fabric: `fabric.mod.json` -> `mixins`
  - NeoForge: `META-INF/neoforge.mods.toml` -> `[[mixins]]` 或 MANIFEST.MF `MixinConfigs`
  - Forge: `META-INF/mods.toml` 或 MANIFEST.MF `MixinConfigs`

#### 3.3.3 冲突仲裁机制 (Conflict Arbitrator)
- **阶段排序：**
  `PRE_INIT (底座增强补丁)` -> `NEOFORGE_MIXIN` -> `FABRIC_MIXIN` -> `FORGE_MIXIN` -> `DEFAULT`
- **Overwrite 降级保护：**
  若多个模组对同一非原版增强方法使用 `@Overwrite`，Trinity Mixin 变换器动态重写字节码，将其转换为带高优先级取消标识的 `@Inject(method = "...", at = @At("HEAD"), cancellable = true)`，避免抛出不可恢复的 Mixin 致命异常。

---

### 3.4 统一依赖求解与生命周期调度 (Mod Discovery & Lifecycle)

#### 3.4.1 多元数据扫描与去重
- 支持识别并解包 Fabric `Jar-in-Jar` (`META-INF/jars/`) 与 NeoForge `jarjar` (`META-INF/jarjar/`)。
- **重复 Mod ID 处理策略：**
  若同一 `modid` 在 `mods/` 目录同时存在 Fabric 版本与 NeoForge 版本，Trinity 优先保留并激活 **NeoForge 原生版本**，并将 Fabric 版本标记为 `SUPPRESSED_DUPLICATE`，输出日志提示。

#### 3.4.2 虚拟提供者（Virtual Providers）
在构建依赖拓扑图时，Trinity 自动向依赖求解器注入下列虚拟节点，以满足各生态前置检查：
- `trinity` = 当前运行版本 (如 `1.0.0`)
- `minecraft` = `1.21.1`
- `fabricloader` = `0.16.5` (虚拟提供)
- `fabric-api` = `0.102.0+1.21.1` (映射为内置转译桥接层)
- `neoforge` = `21.1.x` (原生提供)
- `forge` = `51.0.x` (虚拟垫片提供)

#### 3.4.3 统一生命周期锁步时序 (Unified Lifecycle Lockstep)

| 阶段代码 | 阶段名称 | NeoForge / Forge 触发 | Fabric 触发 (Trinity 映射对齐) |
| :--- | :--- | :--- | :--- |
| **P0** | **Bootstrap & Discovery** | 扫描 TOML，构建依赖 | 扫描 JSON，构建虚拟依赖 |
| **P1** | **Construction** | 实例化 `@Mod` 类，注册事件监听 | 加载类并调用静态初始块 |
| **P2** | **Common Initialization** | 触发 `FMLCommonSetupEvent` | 调用 `ModInitializer.onInitialize()` |
| **P3** | **Environment Setup** | 触发 `FMLClientSetupEvent` / `FMLDedicatedServerSetupEvent` | 调用 `ClientModInitializer` / `DedicatedServerModInitializer` |
| **P4** | **Load Complete** | 触发 `FMLLoadCompleteEvent` | 触发 `ServerLifecycleEvents.SERVER_STARTING` |
| **P5** | **Game Ready** | 进入主循环 | 触发 `ServerLifecycleEvents.SERVER_STARTED` |

---

### 3.5 API 桥接体系与垫片规范 (API Bridging & Forge Shim)

#### 3.5.1 Fabric API 桥接实现
1. **事件回调系统：**
   - 在 NeoForge 原生 `NeoForge.EVENT_BUS` 上注册全局桥接监听器。
   - 映射关键事件：
     - `UseItemOnBlockEvent` -> `UseBlockCallback.EVENT.invoker().interact(...)`
     - `AttackEntityEvent` -> `AttackEntityCallback.EVENT.invoker().interact(...)`
     - `ServerTickEvent.Pre / Post` -> `ServerTickEvents.START_SERVER_TICK / END_SERVER_TICK`
2. **网络包协议（CustomPacketPayload）：**
   - Fabric 的 `PayloadTypeRegistry` 统一注册到 NeoForge 的 `RegisterPayloadHandlersEvent`。
   - 保持基于 Java 21 `StreamCodec` 的零拷贝传输。
3. **物品/流体传输互通（Transfer API vs NeoForge Capabilities）：**
   - 建立双向适配包装器：
     - `NeoForgeItemHandlerStorage`：实现 Fabric `Storage<ItemVariant>`，委托给 NeoForge 的 `IItemHandler`。
     - `FabricStorageItemHandler`：实现 NeoForge 的 `IItemHandler`，委托给 Fabric 的 `Storage<ItemVariant>`。
     - 包含针对 Fabric 事务机制（`TransactionContext`）的原子性提交与回滚模拟。
4. **渲染管道（FRAPI）：**
   - 实现符合 `FabricBakedModel` 标准的 NeoForge 烘焙模型桥接器，无损兼容 Indigo 渲染管线。

#### 3.5.2 Forge 1.21 兼容垫片 (Forge-to-NeoForge Shim)
1. **Legacy Capability 仿真：**
   - 提供 `net.minecraftforge.common.capabilities.*` 垫片包；
   - 仿真 `LazyOptional<T>`，内部映射为 NeoForge 1.21 的 Data Attachments 与注册式 Capability，实现旧版 API 无感知运行。
2. **EventBus 兼容层：**
   - 提供 `net.minecraftforge.common.MinecraftForge.EVENT_BUS` 静态实例；
   - 包装器将 Forge 的 `@SubscribeEvent` 方法包装为 NeoForge 对应事件的监听代理。
3. **注册系统委托：**
   - `net.minecraftforge.registries.DeferredRegister` 直接代理至 `net.neoforged.neoforge.registries.DeferredRegister`。

---

### 3.6 启动器集成与崩溃诊断 (Launcher & Diagnostics)

#### 3.6.1 启动器版本配置规范
- **文件路径：** `.minecraft/versions/Trinity-1.21.1/Trinity-1.21.1.json`
- **基础元数据：**
  ```json
  {
    "id": "Trinity-1.21.1",
    "inheritsFrom": "1.21.1",
    "type": "release",
    "mainClass": "org.trinityloader.core.TrinityLauncher",
    "arguments": {
      "game": [
        "--trinity.version", "1.0.0"
      ]
    }
  }
  ```
- **主流启动器兼容：** 原生支持 Prism Launcher、PCL2、HMCL、CurseForge、Modrinth App 及原版启动器。

#### 3.6.2 Trinity Crash Doctor 智能归因
- 捕获 `Throwable` 于启动期与 Mixin 应用期；
- 崩溃报告输出至 `logs/trinity-crash-<timestamp>.txt` 与 `logs/trinity.log`；
- 格式化输出示例：
  ```
  ================== [TRINITY CRASH DOCTOR] ==================
  检测到模组在字节码注入阶段发生不可恢复冲突：
  - 目标游戏类: net.minecraft.world.level.block.Block
  - 涉事模组: [Fabric] example_fabric_mod v1.2.0 (source: mods/example_fabric_mod-1.2.0.jar)
  - 冲突原因: 该模组使用了 @Overwrite 覆盖 useWithoutItem 方法，与 NeoForge 原生扩展补丁产生冲突。
  - 诊断建议:
    1. 检查是否存在该模组的 NeoForge 原生版本；
    2. 或向 Trinity 报告该方法的 Mixin 仲裁适配规则。
  ============================================================
  ```

---

## 4. 实施阶段规划 (Implementation Roadmap)

整个项目按复杂度划分为 4 个推进阶段：

1. **第一阶段：内核引导与基础 ClassLoader (Trinity Core & ClassLoader)**
   - 搭建项目 Gradle 多模块骨架；
   - 实现 `TrinityLauncher` 与 `TrinityGameClassLoader`；
   - 集成并配置标准 SpongePowered Mixin 0.8.7 单例服务。
2. **第二阶段：元数据发现器与重映射缓存系统 (Discovery & Fast Remapper)**
   - 实现多元数据扫描器（Fabric/NeoForge/Forge）；
   - 集成 TinyRemapper 并构建 SHA-256 磁盘持久化缓存机制；
   - 跑通 Fabric 模组字节码转译至 Mojmap 的独立离线与在线测试。
3. **第三阶段：API 桥接层与垫片开发 (Fabric Bridge & Forge Shim)**
   - 实现 Fabric 生命周期对齐与事件总线监听分发；
   - 实现 Fabric CustomPacketPayload 网络协议映射；
   - 实现 Forge 1.21 Legacy Capability -> NeoForge Data Attachment 垫片；
   - 实现 Transfer API 与 NeoForge Capabilities 双向互通。
4. **第四阶段：安装器构建、诊断系统与集成测试 (Packaging & QA)**
   - 编写 `trinity-installer`（CLI 与 Swing 图形界面）；
   - 集成 Trinity Crash Doctor 崩溃拦截器；
   - 进行三方混合模组自动化无头集成测试（Fabric + NeoForge + Forge 联合启动至服务端就绪）。

---

## 5. 测试与质量保证 (Testing & Verification)

1. **单元测试矩阵：**
   - 字节码重映射签名准确性（涵盖嵌套类、Lambda 与泛型签名）；
   - 依赖 DAG 求解测试（正常拓扑、版本冲突、循环依赖与虚拟提供者）；
   - 双向包装器一致性测试（Transfer API 事务提交/回滚在 NeoForge 管道上的行为一致性）。
2. **集成测试基准：**
   - 单环境基准测试：纯原版、纯 Fabric Mod、纯 NeoForge Mod、纯 Forge Mod 启动测试；
   - 混合压力测试：混合装载 20+ 个跨端主流模组，检验服务端启动成功率及 TPS 稳定性。
