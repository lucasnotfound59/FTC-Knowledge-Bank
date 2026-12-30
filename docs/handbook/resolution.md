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

当前源码共 84（84 已批准 + 0 候选）。发布 V1.7.0 后获批的 BIOBUZZ 队内规则都限定在 2026-2027 赛季。20827 的 `command-based` 会得到 17 条本队规则，16093 得到 9 条。generic 分别得到 5 条和 7 条本队规则。队号不匹配的规则在 `excludedRules` 中带有 `team`，架构不匹配带有 `profile`。

2026-2027 赛季的 normal 模式下，20827 的 generic 共 26 条、command-based 共 47 条。16093 分别为 28 和 39 条。命令架构沿用 [SolversLib 的正式要求](../../knowledge/guides/setup/solverslib.md)。详见[两队两赛季对照](installation.md)。

2025-2026 赛季保留两条带有历史 ID 后缀 `-candidate` 的 global 规则，分别要求通过 Hardwares 访问硬件，以及用显式状态机管理多步机构动作。两条都已批准，不会扩展至 BIOBUZZ。四条 official 指示灯规则不限队伍、赛季或架构。

新提案仍可用[独立样例试跑](../candidate-extraction.md)。实际裁决和检查以[机器契约](../kernel-contract.md)为准。
