# Android Studio 插件

插件把知识库的询问、编辑和差异查看放在 Android Studio 的「FTC 知识库」工具窗口。它复用 CLI 的会话、规则裁决和检查逻辑。只想查阅教程或在本地执行检查时，可以直接使用[命令行](cli-agent.md)，无需配置模型。

## 安装 V1.7.0

1. 从 [GitHub Releases](https://github.com/lucasnotfound59/FTC-Knowledge-Bank/releases/tag/V1.7.0) 下载 `ftckb-as-1.7.0.zip`。保留 ZIP 格式。
2. 在 Android Studio 打开 **Settings → Plugins → ⚙ → Install Plugin from Disk**，选择这个 ZIP，按 IDE 提示重新启动。
3. 打开 FTC 工程，在「FTC 知识库」窗口点击最左侧的「设置」。首次使用需要主动填写队号、赛季并选择规则 profile。填写后核对状态栏中的队号、赛季、模型提供方、架构和模式。
4. 先在询问模式下检查回答及引用。有修改需求时再切到编辑模式，确认当前 Git 分支与工作区。

插件声明最低 IntelliJ 平台构建号为 252。构建和离线测试不覆盖所有 Android Studio 版本、工具窗口交互和模型服务。

## 设置项目

| 设置 | 填写方式 |
| --- | --- |
| 队伍编号、赛季 | 填写实际数字队号和相邻的两个年份，例如 `2026-2027`。已有明确保存的值会继续读取。旧设置中未保存的默认值需重新确认。 |
| 规则 Profile | 明确选择 `generic`、`simple-opmode`、`rookiebot`、`command-based` 或兼容名称 `ftclib-command`。后两者的正式代码执行 [SolversLib 政策](../knowledge/guides/setup/solverslib.md)。 |
| Provider 名称、配置文件路径 | 名称须与[模型配置](cli-agent.md)一致，路径为空时读取 `~/.ftckb/config.yaml`。模型调用可能产生费用。 |
| 知识库路径 | 留空使用随插件打包的知识库。如需与已接入项目保持一致，填写项目固定副本中实际的 `knowledge` 目录，并核对相同的队号、赛季和 profile。 |

模型凭据优先从提供方配置指定的环境变量读取，其次读取 IDE PasswordSafe。仍然缺少时会提示输入，保存方式取决于 IDE 的 PasswordSafe 设置。不要把凭据写进项目、聊天文本或共享配置。

插件不会从依赖猜测架构，也不会替机器人项目安装、切换或升级固定版本。项目级接入与显式工作收据仍使用[接入工具](project-integration.md)。切换规则上下文前，请回到询问模式，先处理尚未确认的 Agent 修改。设置应用失败时保留原会话。

## 查看编辑和检查结果

- **询问模式** 会区分已批准规则、代码观察、模型推断和证据不足。回答前重新读取本次知识快照。
- **编辑模式** 要求可读的 Git 工作树和有名字的当前分支。写入前检查本次预览补丁，硬违规会阻止写入。请在「显示差异」中逐个核对修改。
- **工作区检查** 在写入后另查整个 Git 工作区，包括编辑前已有的改动。窗口分别显示硬违规、需要复核的 soft 及其来源。知识无效、规则冲突或仓库不可读会显示检查未完成。工作区检查失败不会撤销已经成功写入的文件。
- **撤销、放弃** 依赖当前分支和会话历史。检测到冲突时，先核对文件再决定如何保留修改。插件不会自动提交或推送。
- **保存会话** 将内容保存到当前用户的 `.ftckb/sessions` 目录。保存失败会显示错误。共享前请检查记录中的项目信息。

插件使用共享的 `SessionRuntime`。模型请求、写入前检查和恢复事务沿用 `chat` 审计入口，单看这个入口无法区分插件与命令行聊天。写入后的工作区检查在插件进程内执行，不会生成独立的 CLI 检查收据。审计范围见[管理台指南](dashboard.md)。

## 内置知识如何更新

插件从打包清单读取各个资源，以相对路径和文件内容共同确定缓存目录。内置知识存放于当前用户的 `.ftckb/cache/android-studio` 下。即使只改动同名文件中的一条规则，更新插件后也会使用新的目录。旧版本和被手动改过的缓存会保留。需要长期维护自定义规则时，应配置独立的知识库路径。

资源缺失或清单不完整时请重新核对发行包。若运行期间内置缓存发生变化，请重新打开设置确认知识来源。检查器发现空库或零条生效规则时，不会报告工作区通过。

## 从源码构建

在仓库根目录运行以下命令。默认使用 IntelliJ IDEA 2025.2.6.1 平台依赖。

```sh
./gradlew :apps:android-studio-plugin:test :apps:android-studio-plugin:buildPlugin
```

也可以将 `IDE_HOME` 设置为已安装的 Android Studio 根目录，在 macOS 上选择应用的 `.app` 目录。下列参数只对这次构建生效。首次构建仍可能需要联网下载与该平台对应的 JetBrains 编译器工具。

```sh
./gradlew "-PlocalPlatformPath=$IDE_HOME" \
  :apps:android-studio-plugin:test :apps:android-studio-plugin:buildPlugin
```

产物位于 `apps/android-studio-plugin/build/distributions/ftckb-as-1.7.0.zip`。打包后应核对插件描述中的版本、`knowledge-file-list.txt` 和清单内每个文件，确认两队赛季资料和 SolversLib 规则都在包内。插件自带 Kotlin 标准库及 JGit，仍需在目标 IDE 验证加载、凭据读取、询问、编辑、差异查看和撤销。插件不执行机器人部署，软件检查也不能替代 Robot Controller、Driver Station 及真机验证。
