# 从独立知识库检查机器人项目

`scripts/check-gate.sh` 是 `ftckb check --json` 的 POSIX shell 入口。已有项目接入配置时，日常开发优先使用[带收据的工作流](project-integration.md)。独立检查适合在 CI 中从已审阅的固定知识库检查另一个仓库，无需安装到机器人项目。

## 本地检查

假设当前目录下有两个独立 checkout，`FTC-Knowledge-Bank` 是已审阅的固定提交，`robot` 是待检查仓库。以下以 20827 的 2026-2027 赛季配置为例，实际项目要使用自己的队号、赛季和已选 profile。

```sh
set -eu
kb=./FTC-Knowledge-Bank
(cd "$kb" && ./gradlew :apps:knowledge-cli:installDist --no-daemon)
"$kb/apps/knowledge-cli/build/install/ftckb/bin/ftckb" resolve "$kb/knowledge" \
  --team 20827 --season 2026-2027 --profile command-based --json
# 按裁决结果修改机器人代码，再检查工作区
"$kb/scripts/check-gate.sh" ./robot "$kb/knowledge" 20827 2026-2027 command-based
```

- 参数依次为 `REPO KNOWLEDGE TEAM SEASON PROFILE_OR_GENERIC [DIFF]`。路径相对调用时的工作目录，可含空格。第五项只接收一个命名 profile，或明确传 `generic`。多 profile 请直接用 CLI。
- 脚本只在所属知识库内查找 CLI，缺产物时调用该处的 Gradle 包装器构建。源码或固定提交改变后需显式重建。它不会执行待检查机器人仓库的 Gradle 包装器，也不会安装或升级该项目的配置。
- 省略第六项会检查 Git 工作区的已暂存、未暂存和未忽略的新文件。提供补丁文件后，检查范围仅为该补丁。

## 检查已提交的 PR

PR checkout 通常是干净的工作区。CI 应提供可信的目标分支提交 `BASE_SHA`、PR 头提交 `HEAD_SHA`，并取回足够的历史。下例使用两者的共同祖先，避免把目标分支上其他改动算到 PR。脚本、CLI 和知识库应来自同一个已审阅的固定 checkout。

```sh
set -eu
kb=./FTC-Knowledge-Bank
patch=$(mktemp "${TMPDIR:-/tmp}/ftckb-pr.XXXXXXXX")
trap 'rm -f "$patch"' EXIT
base=$(git -C ./robot merge-base "$BASE_SHA" "$HEAD_SHA")
git -C ./robot diff --no-ext-diff --no-textconv --binary "$base" "$HEAD_SHA" -- > "$patch"
"$kb/scripts/check-gate.sh" ./robot "$kb/knowledge" 20827 2026-2027 command-based "$patch"
```

空补丁合法，必须先确认生成补丁的命令成功。保留检查的原始退出码，不要让后续管道覆盖它。CLI 的 stdout 是[内核 JSON v2](kernel-contract.md)，构建进度和诊断写入 stderr。脚本参数数量错误或路径参数为空、构建失败等尚未调用 CLI 的情况，stdout 可以为空。

| 退出码 | 处理 |
| --- | --- |
| 0 | 没有硬违规，逐项复核 `soft` |
| 1 | 检查 `violations` 中的硬违规 |
| 2 | 排查构建、加载、补丁、上下文或裁决失败 |
| 64 | 修正调用参数 |

缺少 JSON、命令或上下文不符、意外退出都应视为检查未完成。静态检查不涵盖 Gradle 编译、部署或真机验收。

## 知识库自身的冒烟检查

在知识库根目录运行 `scripts/smoke.sh`，需要 Python 3 标准库和 Gradle 构建环境。该脚本检查构建、帮助、版本、两个赛季的明确 profile 用例、预期参数和加载错误，以及空补丁与受保护文件补丁。使用的队号和 profile 是回归场景，不会改变任何机器人项目选择。

## 与 agent-guard 配合

参考 [agent-guard 已发布源码中的提交检查](https://github.com/lucasnotfound59/agent-guard/blob/dbe9169d49a739c9d87e560c884bd458b2a56ee8/src/agent_guard/gitcmd.py#L104-L128)。该版本检测到项目配置、项目脚本和已构建的 CLI 后，会在本地提交检查中调用 `project.py check --project .`。缺少 CLI 时会提示跳过。它的提醒不会阻止提交，也不提供 `work check` 的关联收据。

需要强制检查 PR 时，使用上面的独立命令，并由仓库维护者配置必需状态检查。Knowledge Bank 的安装器不会安装或替换 Git hooks。
