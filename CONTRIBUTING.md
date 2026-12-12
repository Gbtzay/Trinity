# 开发与贡献

## 参与方式与署名

- **反馈兼容性问题**　先搜索[已有问题](https://github.com/Gbtzay/Trinity/issues)，再用[兼容性模板](https://github.com/Gbtzay/Trinity/issues/new?template=compatibility.md)提交最小复现步骤。验证已有修复时，请在原 Issue 补充测试版本和结果。
- **改进文档或代码**　从 `master` 创建工作分支，完成修改后向 `Gbtzay/Trinity` 的 `master` 提交 PR，并关联对应 Issue。
- **记录代码贡献**　提交前用 `git config user.email` 核对署名邮箱。可从 [GitHub 邮箱设置](https://github.com/settings/emails) 复制自己的隐私邮箱，在本仓库运行 `git config --local user.email "你的 GitHub 隐私邮箱"`。共同编写代码时，经合作者同意，在提交说明末尾空一行后为每人添加一行 `Co-authored-by: 姓名 <邮箱>`。
- **致谢测试和问题报告**　在 PR 中链接对应的复现报告或验证评论。经本人同意，可在发布说明中列出其 GitHub 用户名和具体贡献。

## 持续集成

[Trinity CI](https://github.com/Gbtzay/Trinity/actions/workflows/ci.yml) 在推送到 `master`、向该分支发起 PR 或推送 `v*` 标签时运行，也支持手动触发。工作流先下载并核对固定模组，再执行单元测试、构建、产物隔离检查和严格 GameTest。

运行成功后，在该次运行的 Artifacts 中下载四个 JAR 和 `SHA256SUMS.txt`，保留期为 14 天。运行失败时可查看已生成的测试报告与服务端日志，保留期为 7 天。

## 构建

需要复现 RC.1 六模组冷启动、热启动和联机时，参阅[打包联机验收](scripts/production/README.md)。CI 只运行这套脚本的自动化判定测试，实际客户端需要 Windows 图形桌面。

安装器与 Doctor 的开发版行为、失败测试及手动恢复步骤见[升级与回滚验收](docs/1.0-upgrade.md)。

在仓库根目录使用 Gradle Wrapper。项目采用 **JDK 24** 工具链并以 Java 21 为编译目标。首次构建需要联网获取依赖、Minecraft 映射和 NeoForge 开发资源。

```powershell
.\gradlew.bat test :trinity-runtime-neoforge:trinityVerifyRuntimeArtifactSplit :trinity-installer:fatJar :trinity-doctor:jar
```

Linux 和 macOS 可将 `.\gradlew.bat` 换成 `./gradlew`。构建产物位于各模块的 `build/libs/` 下。隔离检查会构建并验证运行时与早期定位器两个 JAR。

## 验证真实模组

改动涉及模组发现、重映射、Mixin、事件或网络桥接时，运行严格 GameTest。任务会准备独立的测试目录和 [7 个固定版本的模组](trinity-runtime-neoforge/gradle/real-mods.json)。请使用专用目录，任务会写入测试配置和模组文件。

```powershell
.\gradlew.bat -PtrinityEarlyMixin -PtrinityGametest -PtrinityStrictRealMods -PtrinityServerRunDir=build/strict-gametest :trinity-runtime-neoforge:runServer
```

RC 1 的基准是 9 项验收通过。检查控制台的 `TRINITY GAMETEST PASSED` 和 `trinity-runtime-neoforge/build/strict-gametest/logs/latest.log` 中的 `TRINITY_STRICT_REAL_MOD_PASS`。客户端界面或联机改动还需记录实际客户端验证结果。

## 提交变更

- 复现兼容性问题时，记录最小模组组合、运行端、加载器及各模组版本。
- 修复回归时，补上能重现问题的最小测试。新增真实模组时，同步更新版本清单、校验值和对应验收断言。
- 提交 PR 时说明影响范围、执行过的命令、结果和待验证的场景。兼容范围有变化时更新[兼容矩阵](docs/rc-1.21.1-release-notes.md)。
