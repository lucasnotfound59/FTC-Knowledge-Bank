# FTC Knowledge Bank V1.7.0

此包包含 CLI 2.2.0、知识库、两队的示例补丁和内核 JSON Schema。解压后在当前目录打开终端。运行需要 Java 21 或更高版本，下面的命令不调用模型。

## macOS 和 Linux

```sh
bin/ftckb --version
bin/ftckb validate knowledge --json
bin/ftckb resolve knowledge --team 20827 --season 2026-2027 --profile command-based --json
bin/ftckb candidates fixtures/candidates/preview --preview --team 20827 --season 2026-2027 \
  --profile command-based --diff fixtures/candidates/feed-20827.patch \
  --id team-20827.example-feed
```

## Windows PowerShell

```powershell
.\bin\ftckb.bat --version
.\bin\ftckb.bat validate knowledge --json
.\bin\ftckb.bat resolve knowledge --team 20827 --season 2026-2027 --profile command-based --json
.\bin\ftckb.bat candidates fixtures/candidates/preview --preview --team 20827 --season 2026-2027 --profile command-based --diff fixtures/candidates/feed-20827.patch --id team-20827.example-feed
```

本次构建的正式库共 84 条规则，全部已批准。试跑使用独立的示例库，指向模拟补丁第 35 行。使用自己的仓库时，按真实配置替换队号、赛季和 profile。试跑仅供审阅，实际检查请使用 `check`。

[本地赛季对照](knowledge/guides/architecture/biobuzz.md) · [完整文档与源码](https://github.com/lucasnotfound59/FTC-Knowledge-Bank/tree/V1.7.0) · [项目接入](https://github.com/lucasnotfound59/FTC-Knowledge-Bank/blob/V1.7.0/docs/project-integration.md)

本压缩包适合直接使用命令行。需要给机器人项目接入 Skill、固定 submodule 或构建 Android Studio 插件时，请使用同版本 Git 源码。
