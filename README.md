# Trinity

[![Trinity CI](https://github.com/Gbtzay/Trinity/actions/workflows/ci.yml/badge.svg?branch=master)](https://github.com/Gbtzay/Trinity/actions/workflows/ci.yml)
[![MIT License](https://img.shields.io/badge/license-MIT-276749)](LICENSE)

Trinity 让 Minecraft 1.21.1 的 NeoForge 实例可以同时加载部分 Fabric 和 Forge 模组。当前候选版 **1.0.0-rc.1** 在 NeoForge **21.1.264** 上验证。

[下载 RC 1](https://github.com/Gbtzay/Trinity/releases/tag/v1.0.0-rc.1) · [兼容矩阵](docs/rc-1.21.1-release-notes.md) · [源码构建与测试](CONTRIBUTING.md) · [反馈问题](https://github.com/Gbtzay/Trinity/issues/new/choose)

## 快速安装

1. 准备已能启动的 Minecraft 1.21.1 + NeoForge 21.1.264 实例，使用 Java 21 或以上版本。
2. 从同一发布页下载下面两个文件，放在该实例的 `mods/` 目录。升级时请移走对应的旧版本，确保每个组件只有一份。
   - `trinity-runtime-1.0.0-rc.1-all.jar` 提供加载器和兼容层。
   - `trinity-early-locator-1.0.0-rc.1-all.jar` 在游戏类加载前注册 Mixin。
3. 在客户端启动器的 JVM 参数或独立服务端的 `user_jvm_args.txt` 中加入 `-Dtrinity.earlyMixin=true -Dtrinity.prod=true`。联机时在两端分别设置。
4. 将目标模组及其依赖放入 `mods/`。复现下方 Fabric 组合时使用官方 Fabric API `0.116.17+1.21.1`。启动 NeoForge，查看 `logs/latest.log` 中的 `P4_LOAD_COMPLETE` 和 `Fabric shim degradations`。

发布页另附客户端安装器、日志诊断工具和 `SHA256SUMS.txt`。使用安装器创建独立启动配置时，参见[安装与升级步骤](docs/rc-1.21.1-release-notes.md#安装器升级校验与回滚)。

## 已验证的组合

- **客户端连接独立服务端**　Fabric API、AppleSkin、Clumps、FerriteCore、Jade 和 Forge 版 Mouse Tweaks 共六个模组完成冷启动、热启动与联机验证。Mouse Tweaks 只在客户端启用。
- **独立服务端 GameTest**　在以上组合中加入 Forge 版 Chunky，验证其初始化与 `/chunky` 命令注册。

RC.1 发布后的[开发版兼容矩阵](docs/1.0-compatibility.md)补充了 Chunky 双端联机、命令执行和重启结果。已发布版本的验证范围见 [RC.1 发布说明](docs/rc-1.21.1-release-notes.md)。

兼容范围按具体版本记录。查看[模组版本、下载地址与 SHA-512](trinity-runtime-neoforge/gradle/real-mods.json)可复现测试组合。

## 排查加载问题

在实例根目录运行以下命令，将 `trinity-doctor` 的路径替换为下载位置。

```powershell
java -cp .\trinity-doctor-1.0.0-rc.1.jar org.trinityloader.doctor.DoctorMain .\logs\latest.log
```

优先检查 `Core degradations` 及对应的 `degraded:` 日志。缺少 JEI 等可选依赖时，相关联动会显示在 `Optional integrations skipped` 中。Doctor 根据日志中的注册记录归纳模组，反馈问题时请同时提供实际安装的模组版本。

## 贡献者

<a href="https://github.com/Gbtzay"><img src="https://avatars.githubusercontent.com/u/119421380?s=128" width="64" height="64" alt="Gbtzay"></a>

**项目维护者** · [@Gbtzay](https://github.com/Gbtzay)

<a href="https://github.com/codex"><img src="https://github.com/codex.png?size=128" width="64" height="64" alt="OpenAI Codex"></a>

**AI 开发贡献者** · [@codex](https://github.com/codex)（[OpenAI Codex](https://openai.com/codex/)）协助实现 Fabric 与 Forge 兼容层、编写 GameTest 回归测试、配置 GitHub Actions 并整理发布文档。

早期开发提交使用项目署名 `Trinity Developer`。可在 [GitHub 贡献者统计](https://github.com/Gbtzay/Trinity/graphs/contributors) 和 [提交历史](https://github.com/Gbtzay/Trinity/commits/master/) 中查看代码贡献。

欢迎提交模组兼容性复现、验证修复、改进文档或贡献代码。请参阅[参与方式与署名](CONTRIBUTING.md#参与方式与署名)，或直接[提交兼容性报告](https://github.com/Gbtzay/Trinity/issues/new?template=compatibility.md)。

感谢 NeoForge、Fabric 和 Forge 社区，以及为兼容性验证提供[测试模组](trinity-runtime-neoforge/gradle/real-mods.json)的各位作者。

## 许可证

Trinity 项目代码采用 [MIT 许可证](LICENSE)。第三方库、Minecraft 映射和测试模组各自适用其原有许可。
