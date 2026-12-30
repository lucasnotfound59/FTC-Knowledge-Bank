# FTC Knowledge Bank

**版本：V1.7.0**

> 下文以当前源码为准。2026-12-29 的 32 条审批晚于 V1.7.0 发布，已发布的标签和下载包保留原状态。

FTC Knowledge Bank 把队伍的工程经验、来源和复核要求放在同一个仓库。写代码前，`resolve` 根据队号、赛季和项目架构列出生效规则。改完后，`check` 检查 Git 变更，区分硬违规和需要人工判断的提醒。这两个命令都在本地运行，无需模型或 API key。

[新手指南](docs/getting-started.md) · [BIOBUZZ 两队对照](knowledge/guides/architecture/biobuzz.md) · [接入机器人项目](docs/project-integration.md) · [版本与下载](https://github.com/lucasnotfound59/FTC-Knowledge-Bank/releases/tag/V1.7.0) · [文档站](https://ftckb.lucasxl.com)

## 先试一个例子

为什么按下射击键后，闸门和送料电机有时不会同时动作？[20827 的 17 条队内规则](knowledge/teams/20827/README.md)和 [16093 的 9 条队内规则](knowledge/teams/16093/README.md)分别记录了两支队伍在 2026-2027 赛季的做法。下面用一行模拟改动查看相关建议，不需要下载机器人代码。

在仓库根目录使用 JDK 21 或更高版本。首次构建需要 Gradle 依赖缓存或网络。

```sh
./gradlew :apps:knowledge-cli:installDist
ftckb=apps/knowledge-cli/build/install/ftckb/bin/ftckb
"$ftckb" validate knowledge --json
"$ftckb" resolve knowledge --team 20827 --season 2026-2027 --profile command-based --json
"$ftckb" check . --knowledge knowledge --team 20827 --season 2026-2027 \
  --profile command-based --diff fixtures/candidates/feed-20827.patch --json
```

在输出的 `soft` 中查看 `team-20827.biobuzz-shoot-feed-gating`。这条规则要求复核飞轮就绪和云台范围。需要了解如何审阅尚未批准的建议时，可用[独立示例试跑](docs/candidate-extraction.md)。

下载了 [CLI 发行包](https://github.com/lucasnotfound59/FTC-Knowledge-Bank/releases/tag/V1.7.0) 的用户可在解压目录中直接使用 `bin/ftckb` 或 `bin\ftckb.bat`，跳过构建。若使用原版 V1.7.0，请按压缩包内的候选试跑示例操作。Windows 源码构建、环境配置和命令示例见[安装指南](docs/handbook/installation.md)。

## 接入与日常开发

首次接入需要 Git、Python 3.10+、`jsonschema` 和 JDK 21+。给编码 Agent 提供真实项目路径、队号、赛季及明确的 profile，让它先读[接入 Skill](.agents/skills/ftckb-integrate/SKILL.md)。预览安装范围后，按 `doctor → dry-run → prepare → CLI accept` 完成接入，固定审阅过的 tag 或完整提交。安装器不会替你提交或推送。

已接入的项目在**机器人项目根目录**执行以下命令。使用准备阶段返回的同一审计环境。

```sh
project=tools/FTC-Knowledge-Bank/.agents/skills/ftckb-integrate/scripts/project.py
python3 "$project" doctor --project .
python3 "$project" work resolve --project .
# 按实际裁决修改代码，再执行上一步 nextSteps 返回的命令
python3 "$project" work check --project . --receipt "$RECEIPT_ID"
```

`RECEIPT_ID` 使用本次 resolve 返回的 UUID。配置、固定源码或实际规则变化后重新 resolve。旧版本没有这些入口时，按[恢复与升级指南](docs/project-integration.md)操作。发布新版本不会修改已接入项目的固定提交。

| 想做的事 | 入口 |
| --- | --- |
| 从独立知识库检查机器人项目或 PR | [CI 脚本与补丁范围](docs/ci-gate.md) |
| 了解本次为何触发或排除规则 | [规则裁决](docs/handbook/resolution.md) · [检查语义](docs/standardizer-check.md) |
| 从队伍代码提炼经验、预演与审批 | [候选规则](docs/candidate-extraction.md) · [审批权限](docs/handbook/approval.md) |
| 接入外部编码工具 | [AGENTS.md](AGENTS.md) · [Kernel JSON v2](docs/kernel-contract.md) · [JSON Schema](docs/kernel-contract.schema.json) |
| 使用内置聊天、网页或 IDE | [CLI 与本地网页](docs/cli-agent.md) · [Android Studio 插件](docs/android-studio-plugin.md) |

## 当前源码有哪些规则

知识库共 84（84 已批准 + 0 候选）。来源 `authority` 和策略 `policyLevel` 分开记录，优先级为 **OFFICIAL > GLOBAL > LOCAL > SHARED**。同一主题的最高层级并列时会报告冲突。未审批、上下文不匹配和被覆盖的规则分别可在 `excludedRules` 与 `overriddenRules` 查到。

| 2026-2027 赛季，normal 模式 | 20827 生效 | 16093 生效 | 各队带硬检查 |
| --- | ---: | ---: | ---: |
| generic 或 simple-opmode | 26 | 28 | 3 |
| rookiebot | 38 | 40 | 3 |
| command-based 或兼容名称 ftclib-command | 47 | 39 | 4 |

新增审批保留原队号和赛季。两队的 26 条规则按条件提示复核，未增加硬检查。2025-2026 赛季另有特定规则，见[两赛季对照](docs/handbook/installation.md)。选择 `command-based` 的正式代码须使用固定版本的 [SolversLib](knowledge/guides/setup/solverslib.md)。旧 `ftclib-command` 也继承该要求。检查器会拦截新增的 FTCLib 命令引用和常见 core 依赖声明，实际运行时、资源归属与停止行为仍需复核。

默认 `check` 同时检查暂存改动、工作区和未忽略的新文件。硬违规退出 1，soft 需要逐项复核和报告。只有用户明确指定测试代码或 dev 任务时才使用对应的 `--work-mode`，dev 检查还要提供 `--diff FILE`。模式不会写入项目配置。[检查边界与退出码](docs/standardizer-check.md)

## 人需要时再打开 Dashboard

AI 接入与编码可以独立使用 CLI。需要浏览规则、审计调用或记录逐项复核时，先复用知识库路径和审计目录一致的实例。没有可用实例时，在构建完成的仓库中运行以下命令。受保护的启动入口支持 Python 3.10+ 和 POSIX 系统。

```sh
python3 .agents/skills/ftckb-integrate/scripts/dashboard_runtime.py \
  --distribution apps/knowledge-cli/build/install/ftckb \
  --knowledge knowledge --no-browser
```

打开本次终端输出的完整本机链接，确认页面已连接、路径与规则总数正确。不要公开访问凭据。管理台只展示实际记录的调用。复核声明与原检测结果分开保存。[管理台指南](docs/dashboard.md)

## 实例与验收

- [Command-Based 职责](knowledge/guides/architecture/command-based.md) · [FTC SDK](knowledge/guides/setup/android-studio-ftc-sdk.md) · [Limelight](knowledge/guides/tools/limelight-3a.md)
- Pedro Pathing 3 的[参数字典](knowledge/guides/tools/pedro-pathing.md#safepedroauto-参数字典)、[四阶段实车测试清单](knowledge/guides/tools/pedro-pathing.md#四阶段实车测试清单)和[默认锁定的 SafePedroAuto](knowledge/examples/pedro/SafePedroAuto.java)。配置 `ANDROID_HOME` 后用 `./gradlew verifyPedroRelease` 检查隔离示例。编译成功不代表部署或实机验证通过，当前没有已完成的 Pedro 实机验证记录。
- 运行 `scripts/smoke.sh` 可检查安装产物、实际 JSON 和退出码。其他验收步骤见[开发指南](docs/handbook/development.md)。

仓库 V1.7.0、CLI 2.2.0、YAML v4、kernel JSON v2、项目接入协议 v2 分别管理。仓库新增功能递增次版本，修复递增补丁版本，大更新递增主版本。实际发布以 [GitHub Releases](https://github.com/lucasnotfound59/FTC-Knowledge-Bank/releases) 为准。
