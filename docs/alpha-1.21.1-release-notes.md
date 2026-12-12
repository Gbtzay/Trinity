# Trinity 1.21.1 Alpha 发布说明

## 支持版本与锁定模组清单

本版本面向 Minecraft 1.21.1 与 NeoForge 21.1.264，使用 Java 21 运行。发布产物包含以下三个 JAR。

- `trinity-runtime-1.0.0-SNAPSHOT-all.jar`（主运行时模组）
- `trinity-early-locator-1.0.0-SNAPSHOT-all.jar`（独立早期定位器与 SPI 提供者）
- `trinity-installer-1.0.0-SNAPSHOT-all.jar`（生产实例安装器）

固定验证的 Fabric 模组清单记录在 [real-mods.json](../trinity-runtime-neoforge/gradle/real-mods.json)，包含 AppleSkin `3.0.6+mc1.21`、Clumps `19.0.0.1`、Fabric API `0.116.17+1.21.1`、FerriteCore `7.0.3` 与 Jade `15.10.6+fabric`，下载与校验均使用固定 Modrinth 地址和 SHA-512。

## 已验证功能

- 运行时主模组与早期定位器完全隔离，`TrinityEarlyLocator` 位于独立 `earlyLocator` source set 与独立 JAR，开发运行和生产运行均避免 JPMS 拆包冲突。
- 早期 Mixin 队列在开启 `-Dtrinity.earlyMixin=true` 后可将重映射后的 `clumps.mixins.json` 提前入队，晚期注册器会跳过已入队配置，并在热启动时复用 `cache/gamelib` 与重映射缓存。
- Clumps 在独立服务端 GameTest 中成功将 `IClumpedOrb` 注入经验球，5 点与 7 点两个经验球在合并窗口后合成 1 颗、总计 12 点经验并可被玩家拾取。
- AppleSkin 在独立服务端注册 `appleskin:saturation` 与 `appleskin:exhaustion` 两个 S2C 通道。在打包客户端与独立服务端联机验收中，客户端经由 `trinity:bridge` 完成 `trinity:smoke` 往返，并接收并应用服务端同步的 `appleskin:exhaustion` 数值 `2.625`。

## 安装命令与运行开关

在已配置好 NeoForge 21.1.264 基础配置的客户端目录中执行安装器。

```powershell
java -jar trinity-installer-1.0.0-SNAPSHOT-all.jar `
  --install <minecraftDir> `
  --production neoforge-21.1.264 `
  --runtime-mod trinity-runtime-1.0.0-SNAPSHOT-all.jar `
  --early-locator trinity-early-locator-1.0.0-SNAPSHOT-all.jar
```

独立服务端将 `trinity-runtime-1.0.0-SNAPSHOT-all.jar`、`trinity-early-locator-1.0.0-SNAPSHOT-all.jar` 与 Fabric 模组放入服务端 `mods/` 目录。

早期 Mixin 注册通过 JVM 参数 `-Dtrinity.earlyMixin=true` 启用。Gradle 开发运行使用 `-PtrinityEarlyMixin` 控制客户端与服务端，省略该属性即可关闭早期注册并回退至原有晚期注册路径。

## 复现与验证命令

在仓库根目录通过 PowerShell 运行拆包校验、全量单元测试与严格真实模组 GameTest。

```powershell
.\gradlew.bat --offline :trinity-runtime-neoforge:trinityVerifyRuntimeArtifactSplit
.\gradlew.bat --offline test
.\gradlew.bat --offline :trinity-runtime-neoforge:downloadRealMods
.\gradlew.bat --offline -PtrinityEarlyMixin -PtrinityGametest -PtrinityStrictRealMods :trinity-runtime-neoforge:runServer
```

打包实例联机验收使用 `build/alpha-production/prepare.py` 与 `build/alpha-production/launch.py` 完成干净离线实例部署以及冷、热启动联机复验。

```powershell
python build/alpha-production/prepare.py alpha-final
python build/alpha-production/launch.py alpha-final cold pair
python build/alpha-production/launch.py alpha-final warm pair
```

## 已知降级与后续跟踪

- Jade `15.10.6+fabric` 在客户端加载阶段仍存在 `KeyAccess` 类型转换相关的兼容降级，将在后续针对 Jade 进世界与提示框的专项用例中单独跟踪修复。
- ModDev 集成服务器的单人世界加载问题与发行版独立服务端联机分开记录，当前 Alpha 联机验收以发行版客户端连接独立服务端为准。
