import {statSync} from 'node:fs';
import {readFile,mkdir,writeFile,rm} from 'node:fs/promises';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {groups,repository} from './content-map.mjs';

const root=fileURLToPath(new URL('../../',import.meta.url));
const output=path.join(root,'website/src/content/docs');
const read=source=>readFile(path.join(root,source),'utf8');
const readme=await read('README.md');
const release=readme.match(/^\*\*版本：(V\d+\.\d+\.\d+)\*\*$/m)?.[1];
if(!release)throw new Error('Missing repository version in README.md');
const commit=process.env.CF_PAGES_COMMIT_SHA;
if(commit && !/^[a-f0-9]{40}$/i.test(commit))throw new Error('Invalid CF_PAGES_COMMIT_SHA');
const sourceRef=commit || release;
const integration=await read('docs/project-integration.md');
const cli=await read('docs/cli-agent.md');
const sourceRoutes=new Map(groups.flatMap(g=>g.pages.filter(p=>p[2]).map(([slug,,source])=>[source,`/${slug}/`])));

function section(text,heading){
  const lines=text.split(/\r?\n/);
  const start=lines.findIndex(line=>line===`## ${heading}`);
  if(start<0)throw new Error(`Missing source section: ${heading}`);
  let end=start+1;
  while(end<lines.length&&!lines[end].startsWith('## '))end++;
  return lines.slice(start+1,end).join('\n').trim();
}

function links(text,source,excerpt){
  return text.replace(/\[([^\]\n]*)\]\(([^\s)]+)\)/g,(match,label,href)=>{
    // An excerpt may link to a heading outside the selected section.
    if(href.startsWith('#'))return excerpt?`[${label}](${sourceRoutes.get(source)}${href})`:match;
    if(/^(https?:|mailto:|\/)/.test(href))return match;
    const [file,fragment]=href.split('#');
    const target=path.posix.join(path.posix.dirname(source),decodeURIComponent(file));
    if(target==='..'||target.startsWith('../'))throw new Error(`Link outside repository: ${source} → ${href}`);
    let route=sourceRoutes.get(target);
    if(!route){
      // Fallback links use the same snapshot as the pages and distinguish GitHub directories.
      const kind=statSync(path.join(root,target)).isDirectory()?'tree':'blob';
      route=`${repository}/${kind}/${sourceRef}/${target.split('/').map(encodeURIComponent).join('/')}`;
    }
    return `[${label}](${route}${fragment?'#'+fragment:''})`;
  });
}

// Reuse the CLI and integration docs. Each complete Markdown page has one source in content-map.
const pieces={
  'introduction/use-cases':`## 从你的任务开始

- **第一次参加 FTC**　[准备 SDK](/tutorials/sdk/)，然后读 [RookieBot 项目](/tutorials/rookiebot/)。
- **准备改动赛季代码**　先[对照 20827 和 16093 的实现](/tutorials/biobuzz/)，再根据自己项目的固定版本[取得生效规则](/agent/workflow/)。
- **维护队伍知识**　从[候选审阅](/reference/candidates/)开始，在[本地管理台](/guides/knowledge-dashboard/)核对来源和历史检查。

## 使用边界

静态检查只能覆盖已定义的检查项。代码还要编译，机器人行为要在实际设备上验证。详见[版本与验证范围](/reference/status/)。`,
  'concepts/rules':`## 一条规则从哪里来

每条规则都有 ID、主题、要求、理由和证据。Git 证据标出固定提交及文件中的符号或行号。网页证据注明发布者、地址、核验日期和章节。校验命令检查记录格式，不会联网核实来源。

## 哪些规则适用

队号、赛季和显式选择的 profile 一起确定适用范围。裁决结果会把候选列入排除项。对同一主题，内核按 **OFFICIAL > GLOBAL > LOCAL > SHARED** 裁决。最高层级并列时需先处理冲突。参见[裁决过程](/concepts/resolution/)。

## 哪些改动需要处理

生效规则带有 \`checks\` 时，违规会进入硬检查结果。其余规则给出待复核的软提醒。指定了 \`reviewTriggers\` 的提醒只在条件命中时出现。即使退出码为 0，也要逐项复核提醒。

详见[JSON 契约](/reference/kernel/)和[检查语义](/reference/checks/)。`,
  'concepts/approval':`## 从候选到生效

提取工具提出的规则首先是候选。负责人检查内容、证据和适用范围，再决定批准或驳回。批准后还要对项目的实际队号、赛季和 profile 进行裁决。

[查看两队的赛季案例](/tutorials/biobuzz/)时，先区分代码中观察到的做法和已批准的要求。候选没有进入 \`activeRules\`，不能作为拦截代码的依据。

## 用一份补丁试跑

在已构建的知识库根目录，在独立示例库中试跑模拟规则。两队的正式送料规则已获批。仓库自带的[合成补丁](../fixtures/candidates/feed-20827.patch)只增加一行代码，无需连接机器人。

\`\`\`bash
apps/knowledge-cli/build/install/ftckb/bin/ftckb candidates fixtures/candidates/preview --preview \\
  --team 20827 --season 2026-2027 --profile command-based \\
  --id team-20827.example-feed --diff fixtures/candidates/feed-20827.patch --json
\`\`\`

结果中的 \`effect=add\` 表示这条候选若获批会新增一条生效规则。\`signal=conditional_soft\` 和 \`locations\` 指出补丁第 35 行会触发复核。试跑不会批准规则，也不能取代正式的 \`check\`。

操作见[候选提取与审批](/reference/candidates/)和[审批权限](/reference/approval/)。`,
  'guides/local-web':section(cli,'本地网页会话（ftckb serve）')+'\n\n只需查看规则、审计或复核记录时，请使用[本地规则管理台](/guides/knowledge-dashboard/)，无需模型密钥。',
  'agent/workflow':'## 先确认项目接入状态\n\n'+section(integration,'只读接入诊断')+'\n\n## 取得规则、修改代码并检查\n\n'+section(integration,'每次编码与验收'),
  'agent/configuration':section(integration,'配置与重复执行'),
  'agent/verification':section(integration,'分阶段准备与验收')+'\n\n接入完成后，按[编码流程](/agent/workflow/)检查本次改动。遇到失败时，先查看[恢复步骤](/agent/upgrades/)。',
  'agent/upgrades':section(integration,'fresh clone、升级和失败恢复'),
  'reference/status':`## 版本说明

本站对应仓库 **${release}**。[查看对应源码](${repository}/tree/${sourceRef}) · [查看已发布版本](${repository}/releases)

在本地执行 \`ftckb --version\` 确认 CLI 和内核契约版本。已接入项目使用配置中固定的完整提交。要切换版本，请按[升级流程](/agent/upgrades/)操作。

## 已知限制

${section(integration,'规则会不会太严格？')}

## 开发验收记录

以下命令与历史结果来自项目接入指南。构建文档站只验证文档，没有重新执行机器人测试。

${section(integration,'开发验收')}`,
};

await mkdir(output,{recursive:true});
// This directory contains generated public docs only; authoring sources live elsewhere.
await rm(output,{recursive:true,force:true});
await mkdir(output,{recursive:true});
for(const group of groups){
  for(const [slug,title,source] of group.pages){
    let body=source?await read(source):pieces[slug];
    if(!body)throw new Error(`No content for ${slug}`);
    body=body.replace(/^# [^\n]+\n/,'');
    const origin=source??(slug==='guides/local-web'?'docs/cli-agent.md':'docs/project-integration.md');
    body=links(body,origin,!source);
    const file=path.join(output,slug+'.md');
    await mkdir(path.dirname(file),{recursive:true});
    await writeFile(file,`---\ntitle: ${JSON.stringify(title)}\ndescription: ${JSON.stringify(`FTC Knowledge Bank · ${group.label} · ${title}`)}\n---\n\n${body}\n`);
  }
}
await writeFile(path.join(output,'404.md'),`---
title: 404 · 没找到这篇文档
template: splash
pagefind: false
---

可以使用搜索框查找队号、规则 ID 或工具名，也可以直接前往[新手指南](/getting-started/first-use/)、[BIOBUZZ 代码对照](/tutorials/biobuzz/)或[文档首页](/)。
`);
await writeFile(path.join(output,'index.mdx'),`---
title: FTC 编程指南与队伍规则
description: 查阅赛季代码，按队伍和架构选择规则，检查 FTC 项目改动。
template: splash
hero:
  title: 让 AI 按队伍规则写 FTC 代码
  tagline: 按住射击键，什么时候开始送料？对照两队源码，用一行补丁检查队内规则。
  actions:
    - text: 对照两队的 BIOBUZZ 代码
      link: /tutorials/biobuzz/
      icon: right-arrow
    - text: 第一次使用
      link: /getting-started/first-use/
      variant: secondary
---

import {LinkCard, CardGrid} from '@astrojs/starlight/components';

## 看本赛季的代码

<CardGrid>
  <LinkCard title="20827" href="/tutorials/biobuzz/20827/" description="自动路径、机构控制与射击条件" />
  <LinkCard title="16093" href="/tutorials/biobuzz/16093/" description="位姿交接、瞄准与视觉纠偏" />
</CardGrid>

两队都用 [SolversLib](/tutorials/solverslib/)，调度方式各有不同。可以先看[命令架构](/tutorials/command-based/)，再[在示例库试跑候选](/concepts/approval/#用一份补丁试跑)。

## 让 AI 检查自己的改动

1. [接入项目](/getting-started/integrate/)，明确队号、赛季和架构，固定已审阅的版本。
2. [取得规则和收据](/agent/workflow/)，让 AI 按本次裁决修改代码。
3. 用同一收据[检查改动](/reference/checks/)，修复硬违规，逐项复核提醒，再编译和验证机器人。

## 从问题找到文档

<CardGrid>
${groups.map(g=>`  <LinkCard title="${g.label}" href="/${g.pages[0][0]}/" description="${g.pages.map(p=>p[1]).slice(0,3).join(' · ')}" />`).join('\n')}
</CardGrid>

浏览教程无需安装。项目接入和规则检查在本地执行，无需额外的模型密钥。[内置聊天](/guides/cli/)需要另行配置模型服务。
`);
console.info(`Generated ${groups.reduce((n,g)=>n+g.pages.length,0)+1} public pages across ${groups.length} sections.`);
