# FTC Knowledge Bank 文档站

Astro Starlight 静态文档站。七个一级栏目由 `scripts/content-map.mjs` 定义，正文由 `scripts/content.mjs` 从仓库现有技术文档与教程生成。

## 本地工作

在本目录使用 Node.js 24：

```bash
npm ci
npm run build
npm run preview
```

`npm run build` 生成文档和搜索索引，随后通过 `npm test` 检查已构建的页面、站内链接、章节锚点和首页入口。可以在已有 `dist` 上单独运行 `npm test`。它使用 Astro 依赖树里已有的 `ultrahtml` 解析输出，不向外部网站发请求。

修改原始文档、内容清单或生成脚本即可。生成的 `src/content/docs` 与 `dist` 不入 Git。网站只导入清单中的文档，内容包括 `docs/`、`knowledge/guides/` 和两队的赛季说明。规则 YAML 只提供固定版本的源码链接。

[赛季对照](../knowledge/guides/architecture/biobuzz.md)及两队的说明分别映射到 `/tutorials/biobuzz/`、`/tutorials/biobuzz/20827/`、`/tutorials/biobuzz/16093/`。[SolversLib](../knowledge/guides/setup/solverslib.md) 和 [Command-Based 架构](../knowledge/guides/architecture/command-based.md) 可从同一栏目进入。

## 自动构建与部署

网站与知识库共用 GitHub 仓库 `lucasnotfound59/FTC-Knowledge-Bank`。Cloudflare Pages 项目为 `ftckb-docs`，生产分支为 `main`。

Cloudflare 配置：

| 设置 | 值 |
| --- | --- |
| Root directory | 仓库根目录（留空） |
| Build command | `npm --prefix website ci && npm --prefix website run build` |
| Build output directory | `website/dist` |
| NODE_VERSION | `24` |

必须保留整个仓库，因为构建会读取 README、docs 和 knowledge。根目录的 `.node-version` 固定 Node 主版本，`website/package-lock.json` 锁定依赖。

推送 main 后，Cloudflare 自动拉取源码、安装依赖、生成文档并部署。构建失败时保留上一次成功部署。PR 预览以 Cloudflare 项目设置为准。

文档域名 `ftckb.lucasxl.com` 已绑定到 `ftckb-docs`，CNAME 指向 `ftckb-docs.pages.dev`。原 Direct Upload 项目 `ftckb` 保留作为迁移回退。

原始 Markdown 中指向已导入文档的相对链接会映射到站内页面并保留章节锚点。其他相对链接会先检查本地目标，然后生成 GitHub 文件或目录链接。Cloudflare Pages 构建使用 `CF_PAGES_COMMIT_SHA` 指向同一提交，本地缺省使用 README 标注的版本标签。预览未发布的标签时，可显式提供已推送的完整提交 SHA 作为该环境变量。构建不会验证远端标签是否存在，发布时还应核对 GitHub Release。

## 已执行验证

2026-09-08：35 个内容页面加 404 页面在本地和 Cloudflare 构建成功，生成搜索索引；输出 HTML 的本地资源与页面链接无缺失；ftckb check 无硬违规。Cloudflare 已从 GitHub main 拉取源码完成首次部署。未将这些检查表述为机器人测试或核心 Kotlin 测试。


## README 内容迁移

第二版已发布：README 从 698 行精简至 41 行，详细内容迁入 docs/handbook 并生成 35 个内容页面。构建与链接、规则检查通过。用户手动上传构建包完成部署；2026-09-08 通过 Chrome 验证 https://ftckb.lucasxl.com/reference/rule-schema/ 正常加载，包含 schema v3 checks 字段和新增文档导航。
