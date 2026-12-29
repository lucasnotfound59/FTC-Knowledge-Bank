# 用 ftckb check 检查代码变更

在 V1.7.0 中，`resolve` 决定哪些已批准规则在当前队号、赛季和 profile 下生效，`check` 用相同上下文检查变更。硬违规需要修复。soft 需要逐项复核，并说明适用情况和验证范围。

在已接入项目中优先使用[工作收据](project-integration.md)。若要从外部检查一个机器人仓库，见[独立 CI 门禁](ci-gate.md)。

## 1. 命令与契约

```bash
# 默认合并 HEAD→index 与 HEAD→工作区（含非忽略 untracked）的变化
ftckb check <repo-root> --team 20827 --season 2025-2026 --generic-profile [--json]
# 或检查一个补丁/任意 diff（外部 Agent 常用：提交前自检）
ftckb check <repo-root> --team 20827 --season 2025-2026 --generic-profile --diff <file.patch> [--json]
# 显式 test/dev 工作模式（逐任务临时参数；用户明确指定时才使用）
ftckb resolve knowledge --team 20827 --season 2025-2026 --profile ftclib-command --work-mode test --json
ftckb check <repo-root> --team 20827 --season 2025-2026 --profile command-based --diff <file.patch> --work-mode dev --json
```

JSON 契约（沿用 kernel 风格，退出码扩展）：

```json
{
  "schemaVersion": 2,
  "command": "check",
  "team": "20827", "season": "2025-2026", "profiles": [],
  "ok": true,
  "violations": [],
  "soft": [
    {"ruleId": "shared.limelight-check-result-validity",
     "note": "Check that the latest Limelight result exists and is valid before using target or pose fields."}
  ]
}
```

- 退出码：`0` 无硬违规；`1` 存在硬违规（violations 非空）；`2` 知识/仓库加载、校验、上下文或规则冲突失败；`64` 参数错误。
- 确定性：violations 按 ruleId+path+line 排序；soft 按 ruleId 排序；同输入同输出。
- 判定范围：路径 checks 检查所有触及路径（含删除、只删行、空文件、重命名前后路径）。regex checks 只检查新增行，不报全库历史债；`regex-required` 按单条新增行匹配，`regex-forbidden` 先按单条新增行匹配，再可在连续新增行组成的同一块中跨行匹配。`--diff` 使用同样的路径/新增行语义；非空坏补丁报错，不静默通过。
- 默认同时检查 HEAD→index 和 HEAD→工作区并去重，避免暂存违规仅在工作区撤销后漏检；仅存在于 index 的行号可能与当前文件不同，应结合 staged diff 阅读。
- `check` 使用与 `resolve` 完全相同的生效规则集（含冲突检测），保证“告知什么就执法什么”。
- `--work-mode normal|test|dev` 是逐任务临时参数，省略等同 `normal`，不写入项目配置、不改变 team/season/profile，也不能按文件名、路径或依赖推断；只有用户明确指定测试代码或 dev 代码时才选择。`test` 只把 `global.command-responsibilities`、`shared.ftclib-command-candidate`、`global.solverslib-production-runtime` 与 `global.solverslib-production-imports` 移入 excludedRules（原因 `work-mode-test`），其余规则和硬检查（含 tests/utils 路径与 JUnit）继续执法。`check --work-mode dev` 必须提供本次改动的 `--diff FILE`（否则 usage/64），把每个 hard 命中连 ruleId/check/path/line/detail 转成 soft、`violations` 为空并退出 0，原有 soft 保留；加载/校验/冲突/坏补丁错误仍为 2/64。不能把 dev 输出描述为符合正式规则。

## 2. 路径和新增行如何匹配

- 单独的 `**/` 目录段匹配零层或多层目录。例如 `**/*.gradle` 同时匹配根目录的 `build.dependencies.gradle` 和 `TeamCode/build.gradle`。字符组、转义和花括号内部沿用 Java glob 语义。
- 路径检查覆盖纯删除、空文件、模式变化和重命名两端。Git 明确标为复制时，只检查新增目标，未改的源文件不会被当成改动。
- 支持带 `a/`、`b/` 的 Git 补丁和常见无前缀 unified diff。同一文件两侧名称相同时保留完整路径。无法识别的非空输入、缺少变更依据的残缺文件头、越出仓库的路径都会报错。
- 跨行正则只看同一快照、同一文件段的连续新增行。`^` 和 `$` 保留各行边界。暂存与工作区两个版本不能拼成一条从未出现过的声明。
- 同一规则的多个范围有交集时，规则 ID、检查类型、模式、路径、行号均相同的命中只报告一次，保留第一条说明。不同规则或不同模式的结果仍各自保留。

### 检查类型

规则 YAML 可含 `checks:`（schema v3/v4；有 checks 的规则是硬检查）或 v4 的 `reviewTriggers:`（审阅触发元数据）：

| kind | 语义 | 判定 |
| --- | --- | --- |
| `path-forbidden` | 禁止改动命中路径 | diff 触及 `pattern` 匹配的路径 → violation |
| `path-required` | 改动必须包含命中路径 | diff 未触及任何匹配路径 → violation（本身没有“改 X 才触发”的条件） |
| `regex-required` | 新增行必须含模式 | 匹配 `appliesTo` 路径的已加行中没有任何一行命中 `pattern` → violation |
| `regex-forbidden` | 新增行不得含模式 | 先检查每条已加行，再检查连续新增行块；任一命中 `pattern` → violation（行号=首次命中） |

字段：`kind`、`pattern`（glob 或正则，见下）、`appliesTo`（可选 glob，限定路径）、`note`（人类可读说明）。
`path-*` 的 pattern 是 glob；`regex-*` 的 pattern 是 Java 正则，`appliesTo` 是路径 glob。

`path-required` 本身没有“改 X 才触发”的条件字段；它要求本次变化集合包含匹配路径。`regex-required` 在匹配文件的新增行集合中寻找模式，并非 Java 控制流分析。resolve JSON 的 kind 使用下划线形式，check 输出违规种类使用连字符形式。

YAML 示例：

```yaml
  - id: shared.limelight-check-result-validity
    # ...既有字段...
    reviewTriggers:
      - paths: ["**/*.java"]
        addedLinePatterns:
          - '\b(?:Limelight3A|LLResult)\b'
          - '\.(?:getLatestResult|getBotpose(?:_[A-Za-z0-9]+)?|getTargetTimestamp|getStaleness)\s*\('
  - id: official.keep-customizations-in-teamcode
    checks:
      - kind: path-forbidden
        pattern: "build.common.gradle"
        note: "SDK 保留 build.common.gradle，定制放 TeamCode/build.gradle"
  - id: global.vendor-documented-build-dependencies
    checks: []
    reviewTriggers:
      - paths: ["build.dependencies.gradle"]
        addedLinePatterns: []
```

规则校验器同步扩展：`checks` 字段的 kind 必须合法、pattern 必须可编译、note 非空；
非法 checks 让 `validate` 失败（规则作者写错会立刻被发现）。

## 3. 本版的检查范围

2025-2026 赛季的 command-based 正式代码最多有 **6 条生效规则带硬检查**，generic 有 5 条。2026-2027 赛季分别是 4 条和 3 条。两条 SDK 规则的适用赛季没有自动延长。

| 规则 | 检查 |
| --- | --- |
| official.keep-customizations-in-teamcode | path-forbidden build.common.gradle |
| shared.ftc-sdk-pin-release | regex-forbidden 依赖行含 `+`/`SNAPSHOT`（RobotCore/Hardware/Inspection） |
| shared.ftc-sdk-preserve-build-tooling | path-forbidden gradle/wrapper/*、gradlew、gradlew.bat |
| shared.dashboard-pin-stable-dependency | regex-forbidden dashboard 依赖行含 `+`/`SNAPSHOT` |
| global.test-utility-layout | 跨赛季 path-forbidden 非规范 TeamCode tests/utils/source set 路径，及 regex-forbidden TeamCode JUnit import/dependency |
| global.solverslib-production-imports | 已选择 command-based 的正式代码禁止新增 FTCLib 命令引用和常见 core 依赖声明 |

### 怎样解读 soft

无 checks、无触发器的生效规则会给出无条件提醒。只有 `reviewTriggers` 的规则是**条件式 soft**。多项触发器中任一项命中即可，每项的路径条件和新增行条件要同时满足。新增行模式为空时只检查路径。

- `global.vendor-documented-build-dependencies` 在根目录 `build.dependencies.gradle` 有改动时给出一项提醒。核对第一方厂商文档或官方固定提交、依赖名、精确版本与实际 diff。规则引擎不联网验证这些证据，同一补丁也可能触发其他规则的硬检查。
- Limelight 的有效性与时效性只在相关类型或读取方法出现在新增行时提醒。没有硬违规时仍然退出 0。传感器数据和闭环控制要单独验证。
- `global.solverslib-production-runtime` 要求复核固定依赖、真实使用的运行时和调度归属。没有新增违规 import 不能证明调度正确。

## 4. 验证边界

`check` 不执行机器人代码或构建。历史存量、依赖版本目录中的动态表达式、硬件配置和实际部署都需要其他证据。候选不参与正式检查。要对一份补丁试跑尚未获批的建议，见[候选审阅](candidate-extraction.md)。

每个 soft 都要说明检查了什么、是否适用以及还缺少的证据。独立复核只关联执行时的检查快照，详见[管理台与审计](dashboard.md)。
