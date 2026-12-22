import { readFileSync, readdirSync, existsSync, statSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { parse } from 'parse5';
const linkAttributes = {a:'href',link:'href',img:'src',script:'src',source:'srcset'};
const attribute = (element,name) => element.attrs.find(attr=>attr.name === name)?.value;
function elementsOf(html) {
  const elements = [];
  // Scripting stays off so that links inside <noscript> are parsed and checked too.
  const pending = [parse(html,{scriptingEnabled:false})];
  while (pending.length) {
    const node = pending.pop();
    if (node.tagName) elements.push(node);
    pending.push(...[...(node.childNodes ?? []),...(node.content ? [node.content] : [])].reverse());
  }
  return elements;
}
function readPage(file) {
  const elements = elementsOf(readFileSync(file,'utf8'));
  return {
    links: elements.filter(element=>Object.hasOwn(linkAttributes,element.tagName)),
    ids: new Set(elements.map(element=>attribute(element,'id')).filter(id=>id !== undefined)),
    titles: elements.filter(element=>element.tagName === 'h1').length,
  };
}
export function validateSite(root) {
  const files = readdirSync(root,{recursive:true}).filter(file=>file.endsWith('.html'));
  const pages = new Map(files.map(file=>[path.join(root,file), readPage(path.join(root,file))]));
  const errors = [];
  for (const [file,page] of pages) {
    const base = new URL('https://documentation.invalid/'+path.relative(root,file).replace(/index\.html$/,''));
    page.links.forEach(element=>{
      const raw = attribute(element,linkAttributes[element.tagName]);
      if (!raw || /^(?:mailto:|data:|tel:|javascript:)/.test(raw)) return;
      const url = new URL(raw,base);
      if (url.origin !== base.origin) {
        if (element.tagName !== 'a') errors.push(`${file}: external runtime resource ${raw}`);
        return;
      }
      let target = path.join(root,decodeURIComponent(url.pathname));
      if (existsSync(target) && statSync(target).isDirectory()) target = path.join(target,'index.html');
      if (!existsSync(target)) { errors.push(`${path.relative(root,file)}: missing ${raw}`); return; }
      if (element.tagName === 'a' && url.hash && target.endsWith('.html')) {
        const fragment = decodeURIComponent(url.hash.slice(1));
        const destination = pages.get(target);
        if (!destination || !destination.ids.has(fragment)) errors.push(`${path.relative(root,file)}: missing fragment ${raw}`);
      }
    });
    if (page.titles !== 1) errors.push(`${file}: expected exactly one page title`);
  }
  if (!existsSync(path.join(root,'pagefind/pagefind.js'))) errors.push('Missing local search index');
  if (errors.length) throw new Error(errors.join('\n'));
  return files.length;
}
if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const root = fileURLToPath(new URL('../dist/',import.meta.url));
  const count = validateSite(root);
  console.log(`Validated ${count} HTML pages, internal links, anchors, assets and search`);
}
