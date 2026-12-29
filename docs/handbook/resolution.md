# 校验、适用范围与确定性裁决

当前发布为 V1.7.0（CLI 2.2.0、YAML v4、kernel JSON v2、项目接入协议 v2）。

```bash
ftckb validate knowledge --json
ftckb resolve knowledge --team 20827 --season 2025-2026 --generic-profile --json
ftckb resolve knowledge --team 20827 --season 2025-2026 --profile command-based --json
```

这两条 resolve 分别展示 generic 与命令架构，不需要 API key；同项目 check 使用同一 profile。

来源 authority（official/team/shared）与策略 policyLevel（global/local/shared）不同。有效优先级为 **OFFICIAL > GLOBAL > LOCAL > SHARED**：official 来源始终最高，其余按 policyLevel，不按路径或 ID。

1. 只有 approved 能生效；candidate/deprecated/rejected 进入 excludedRules。
2. teams/seasons 空列表表示不限；非空按队号和赛季过滤。global 不意味着跨赛季：本次迁移保留 2025-2026。
3. profiles 为空表示无架构要求，非空时必须全部包含在 normalized profiles 中。generic 是显式空选择；rookiebot 隐含 simple-opmode，ftclib-command 隐含 command-based，simple-opmode 和 command-based 不兼容。不得根据依赖推断。
4. excludedRules 记录所有 status/team/season/profile 不匹配原因。
5. 同主题低有效层级进入 overriddenRules，记录 ruleId/topic/winnerIds/effectiveLevel（最高层级）。
6. 同主题最高有效层级存在两条以上规则即 conflict，即使来源 authority 不同；该主题没有 active 胜者，其余主题仍可输出。

kernel JSON v2 冲突含 topic/effectiveLevel/ruleIds/authorities。resolve 冲突退出 2、ok=false；文本模式抑制 active 行。缺 profile 是 context-required（2），未知/互斥 profile 是 invalid-context（2），语法错误是 usage（64）。

activeRules 按 id、conflicts 按 topic、excludedRules/overriddenRules 按 ruleId，嵌套 IDs/reasons/profiles 排序；同数据和上下文结果逐字节一致。不能用“最后一个规则”覆盖冲突。

## 本赛季的裁决示例

当前共 84（52 已批准 + 32 候选）。两队的 BIOBUZZ 候选都限定在 2026-2027 赛季。使用 `--profile command-based` 时，20827 的 17 条队内候选仅因状态被排除，16093 的 9 条还会因队号被排除。换成 16093 后，两组的队号条件对调。具体上下文以真实的 `resolve` 为准。

2026-2027 赛季的 normal 模式下，generic 有 17 条生效规则，command-based 有 26 条。后者要求使用固定版本的 [SolversLib](../../knowledge/guides/setup/solverslib.md)。旧名称 ftclib-command 仍包含 command-based。其余 profile 和上赛季的对照见[安装指南](installation.md)。

要了解候选会对某个补丁提出哪些复核建议，使用[只读试跑](../candidate-extraction.md)。候选试跑不改变正式裁决和审批。实际 `check` 仍按[机器契约](../kernel-contract.md)执行。
