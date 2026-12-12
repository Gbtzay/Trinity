# 六模组与七模组打包联机验收

在 Windows x64 图形桌面上，从仓库根目录运行。准备 Python 3.11 以上版本、Gradle 可发现的 JDK 24 工具链，并让 PATH 中的 java 指向 Java 21。首次构建需要联网。

## 准备基础实例

在仓库外建一个目录，例如 D:\Minecraft\bases。使用自己的 Minecraft 启动器完成原版 1.21.1 安装。使用 NeoForge 21.1.264 官方安装器分别执行客户端安装和独立服务端安装。按以下结构存放，目录名需要一致。

```text
bases/
  neoforge-installer.jar
  dotmc/
    versions/1.21.1/                 原版 JSON 和 JAR
    versions/neoforge-21.1.264/      NeoForge JSON
    libraries/                       客户端库及安装器处理结果
    assets/                          可选资源缓存
  server/
    libraries/                       服务端库、处理结果及 win_args.txt
    eula.txt
```

仅在你已阅读并接受 Minecraft EULA 后使用已配置的服务端。脚本会核对已有的 eula.txt。基础实例无需 Trinity、模组或启动器账号文件。资源优先从本地缓存读取，缺失时从 Mojang 下载并校验。

## 发布文件复验

构建四个发布组件后，运行下列命令收集当前版本。输出目录必须是新目录。CI 使用相同脚本收集文件，并在标签构建中核对标签版本。

```powershell
.\gradlew.bat :trinity-runtime-neoforge:trinityVerifyRuntimeArtifactSplit :trinity-installer:fatJar :trinity-doctor:jar
python scripts/production/distribution.py build/local-dist
```

复验已下载的版本时，将四个 JAR 及 SHA256SUMS.txt 放在同一目录，检出对应版本源码，设置上文的基础实例路径。下面的命令检查文件名、JAR 完整性、许可证和 SHA-256，使用下载的安装器、运行时和定位器创建两个新实例。校验清单应来自可信发布页。

```powershell
$env:TRINITY_E2E = 'D:\Minecraft\bases'
.\gradlew.bat :trinity-runtime-neoforge:downloadRealMods
python scripts/production/distribution.py build/downloaded --verify
python scripts/production/run.py release-six --dist build/downloaded
python scripts/production/run.py release-seven --chunky --dist build/downloaded
```

## 构建与执行

```powershell
.\gradlew.bat :trinity-runtime-neoforge:downloadRealMods :trinity-runtime-neoforge:trinityVerifyRuntimeArtifactSplit :trinity-installer:fatJar
if ($LASTEXITCODE) { throw "Gradle build failed" }
$env:TRINITY_E2E = 'D:\Minecraft\bases'
python scripts/production/run.py rc1-six
if ($LASTEXITCODE) { throw "Six-mod baseline failed" }
python scripts/production/run.py stable-seven --chunky
```

每次执行选一个新实例名。脚本在 build/production/instances 下创建独立副本，默认使用 Fabric API、AppleSkin、Clumps、FerriteCore、Jade 和 Mouse Tweaks。测试服务端仅监听本机回环地址，客户端自动进入世界并退出。热启动复用冷启动实例。

加上 `--chunky` 时，两端额外安装固定版本的 Forge Chunky。每轮服务端就绪后，脚本向控制台发送一次 `chunky help`，要求随后出现一次 `Chunky Commands` 标题和 `chunky start` 帮助项。脚本不会启动区块生成。两端应分别初始化一次 Chunky，Mouse Tweaks 只在客户端初始化。缺失、重复或停服异常会使验收失败。

退出码 0 表示两轮双端正常退出、联机探针和核心降级检查通过，且重映射、游戏和暂存 JAR 的文件名、SHA-256 和修改时间均未变化。查看实例内的 summary.json 和 runs/{cold,warm}/outcome.json。失败时检查对应轮次的 *.console.log。若准备资源时失败且实例尚未建立，请查看终端错误。分享日志前请清理本机路径等个人信息。

无需游戏即可复跑 CI 判定测试。

```powershell
python -m unittest discover -s scripts/production -v
```
