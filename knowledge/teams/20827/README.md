# 20827 BIOBUZZ 队伍规则

规则文件：[biobuzz-2026-2027.yaml](biobuzz-2026-2027.yaml)。13 条规则已由 `lead-20827` 以 `team_software_lead` 身份批准，适用于 20827 队 2026-2027 赛季。项目使用包含本次审批的知识库版本后，符合上下文的规则会进入 `resolve.activeRules`。

## 固定来源与范围

- 来源仓库：[lucasnotfound59/FTC20827-BioBuzz](https://github.com/lucasnotfound59/FTC20827-BioBuzz)。
- 参考提交：[`092afccf13bbe97c13b6f0d90ab59e6a27f8fbfd`](https://github.com/lucasnotfound59/FTC20827-BioBuzz/commit/092afccf13bbe97c13b6f0d90ab59e6a27f8fbfd)。本次核对本地 Git 对象；远端可访问性不由 validate 保证。
- 每条证据记录完整 commit、文件以及 symbol 或 README 的具体章节行号；不引用未提交工作区。
- `authority: team`、`policyLevel: local`、`teams: ["20827"]`、`seasons: ["2026-2027"]`。
- 架构相关规则限定 `command-based`；坐标、点位读取、命名、排版、调参来源规则不限制 profile。空 profiles 表示无架构限制，不表示仅 generic。
- 本批只提炼代码组织、接口与行为约定，不把电机功率、射速、坐标、PID 系数或场地尺寸推广到新机器人和新赛季。前期直接驱动与后期 Pedro 两方案都保留；默认旋转生成 BLUE，并允许单点独立精调；允许 `hMap`。
- 每条用路径触发的 `reviewTriggers` 提示 soft 复核。本批的检查输出供审阅者核对职责、时序和实现，硬检查由其他生效规则执行。

## 已批准条目

| 规则 ID | 内容 | Profile |
| --- | --- | --- |
| `team-20827.biobuzz-source-layout` | 按队内职责组织 TeamCode | command-based |
| `team-20827.biobuzz-solverslib-hardware-ownership` | 使用现有 SolversLib 运行时并明确硬件归属 | command-based |
| `team-20827.biobuzz-drivetrain-stages` | 按调试阶段选择直接驱动或 Pedro 底盘 | command-based |
| `team-20827.biobuzz-follower-update-owner` | 每个 Follower 明确唯一周期更新者 | command-based |
| `team-20827.biobuzz-field-points` | 统一场地单位，默认旋转生成蓝方并允许单点精调 | 不限 |
| `team-20827.biobuzz-point-read-timing` | 明确点位调参的读取时机 | 不限 |
| `team-20827.biobuzz-mechanism-tuning` | 机构共享参数归属 subsystem | command-based |
| `team-20827.biobuzz-shoot-feed-gating` | 沿用就绪门控与停止清理的射击语义 | command-based |
| `team-20827.biobuzz-autonomous-composition` | 使用 BaseAuto 的生命周期与命令组合 | command-based |
| `team-20827.biobuzz-live-controls` | 集中控制映射并区分按住与按下沿 | command-based |
| `team-20827.biobuzz-java-naming` | 使用完整语义 API 名称并允许 hMap | 不限 |
| `team-20827.biobuzz-java-formatting` | 统一队内 Java 排版并排除官方副本 | 不限 |
| `team-20827.biobuzz-vendor-tuning-provenance` | 保留 Pedro 调参副本来源，按流程更新配置 | 不限 |

## 核验与使用

在 FTCKB 根目录运行：

```bash
apps/knowledge-cli/build/install/ftckb/bin/ftckb validate knowledge --json
apps/knowledge-cli/build/install/ftckb/bin/ftckb resolve knowledge --team 20827 --season 2026-2027 --profile command-based --json
```

全库共 65 条规则（59 approved + 6 candidate）。审批复核逐项核对了固定提交中的 45 个证据位置，并确认 `pedro/procedures/` 的四个文件与 [Pedro Quickstart 固定提交](https://github.com/Pedro-Pathing/Quickstart/commit/9dc89787898fab6b5cd9095df38489a14bf51a95) 的 Git blob 一致。

| 20827 / 2026-2027 profile | 本批生效规则 | 全部生效规则 |
| --- | ---: | ---: |
| generic | 5 | 22 |
| command-based | 13 | 34 |
| ftclib-command（包含 command-based） | 13 | 34 |
| simple-opmode | 5 | 22 |
| rookiebot | 5 | 34 |

两队、两个赛季、五种 profile 的 20 个上下文均通过裁决。20827 的 2025-2026 赛季与 16093 的两个赛季保持原有生效集合。BioBuzz 的配置明确选择 `command-based`。

规则审批依据是固定源码与队伍约定。Robot Controller、Driver Station 和真机行为需要独立验证。
