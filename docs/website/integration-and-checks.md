# 接入与检查的文档来源

V1.7.0 的文档站直接从以下文件生成。更新命令、协议和验收范围时，请在对应章节修改，避免同一流程的多份说明互相矛盾。

| 读者需要完成的事 | 维护位置 |
| --- | --- |
| 第一次使用或升级 | [新手指南](../getting-started.md) · [项目接入与恢复](../project-integration.md) |
| 选择赛季与 profile | [规则裁决](../handbook/resolution.md) · [两队赛季对照](../../knowledge/guides/architecture/biobuzz.md) |
| 用一份补丁试跑候选 | [候选审阅和审批](../candidate-extraction.md) |
| 读懂检查输出 | [内核 JSON v2](../kernel-contract.md) · [检查语义](../standardizer-check.md) |
| 在 PR 中检查代码 | [独立 CI 门禁](../ci-gate.md) |
| 浏览规则和复核审计 | [本地管理台](../dashboard.md) |

站点入口由[内容映射](../../website/scripts/content-map.mjs)维护。在 `website/` 目录运行 `npm ci` 和 `npm run build`，构建会核对页面、链接与搜索索引。详见[文档站维护说明](../../website/README.md)。
