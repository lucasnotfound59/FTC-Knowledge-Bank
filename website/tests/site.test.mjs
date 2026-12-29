import assert from 'node:assert/strict';
import {readFile,readdir} from 'node:fs/promises';
import {sep} from 'node:path';
import test from 'node:test';
import {ELEMENT_NODE,parse,walkSync} from 'ultrahtml';
import {groups,repository,site} from '../scripts/content-map.mjs';

const output=new URL('../dist/',import.meta.url);
const files=new Set((await readdir(output,{recursive:true})).map(file=>file.replaceAll(sep,'/')));
const pages=new Map();
for(const file of files){
  if(!file.endsWith('.html'))continue;
  const ids=new Set();
  const links=new Set();
  const dom=parse(await readFile(new URL(file,output),'utf8'));
  walkSync(dom,node=>{
    if(node.type!==ELEMENT_NODE)return;
    const {href,id,rel,src}=node.attributes;
    if(id)ids.add(id);
    if(src)links.add(src);
    if(href && !(file==='404.html' && rel==='canonical'))links.add(href);
  });
  pages.set(file,{ids,links});
}

test('every public route builds exactly once with the search index',async()=>{
  const routes=['index.html','404.html',...groups.flatMap(g=>g.pages.map(([slug])=>`${slug}/index.html`))];
  assert.deepEqual([...pages.keys()].sort(),routes.sort());
  assert.ok(files.has('pagefind/pagefind.js'));
  const index=JSON.parse(await readFile(new URL('pagefind/pagefind-entry.json',output),'utf8'));
  // Keep 404 out of search but include every guide and the home page.
  assert.equal(index.languages['zh-cn'].page_count,routes.length-1);
});

test('internal pages, assets and section links exist in the built site',()=>{
  const missing=[];
  for(const [file,{links}] of pages){
    const from=new URL(file,site);
    for(const href of links){
      if(!URL.canParse(href,from)){
        missing.push(`${file} → malformed URL ${href}`);
        continue;
      }
      const url=new URL(href,from);
      if(url.origin!==from.origin)continue;
      const target=decodeURIComponent(url.pathname.slice(1))+(url.pathname.endsWith('/')?'index.html':'');
      const fragment=decodeURIComponent(url.hash.slice(1));
      if(!files.has(target)||fragment&&!pages.get(target)?.ids.has(fragment)){
        missing.push(`${file} → ${href}`);
      }
    }
  }
  assert.deepEqual(missing,[]);
});

test('the homepage leads directly to the season examples and the first-use workflow',()=>{
  const home=pages.get('index.html');
  for(const route of ['/tutorials/biobuzz/','/tutorials/biobuzz/20827/','/tutorials/biobuzz/16093/',
                     '/tutorials/solverslib/','/getting-started/first-use/','/agent/workflow/']){
    assert.ok(home.links.has(route),route);
  }
});

test('Markdown links retain section targets and use the current file or directory reference',async()=>{
  const readme=await readFile(new URL('../../README.md',import.meta.url),'utf8');
  const version=readme.match(/^\*\*版本：(V\d+\.\d+\.\d+)\*\*$/m)?.[1];
  const ref=process.env.CF_PAGES_COMMIT_SHA || version;
  const kernel=pages.get('reference/kernel/index.html');
  assert.ok(kernel.links.has(`${repository}/blob/${ref}/docs/kernel-contract.schema.json`));
  assert.ok(kernel.links.has(`${repository}/tree/${ref}/fixtures/kernel/`));
  const guide=pages.get('tutorials/pedro-verification/index.html');
  assert.ok([...guide.links].map(decodeURIComponent).includes('/tutorials/pedro/#safepedroauto-参数字典'));
});
