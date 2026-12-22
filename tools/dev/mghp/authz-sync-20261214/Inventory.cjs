// Read-only source inventory; writes evidence only. No server/database access.
const fs = require('node:fs');
const path = require('node:path');
const root = path.resolve(__dirname, '../../../..');
const source = path.join(root, 'src/main/java/pbl6/ctsv/mghp');
const out = path.join(root, 'docs/mghp/main-authz-sync-20261214');
function walk(folder) {
  return fs.readdirSync(folder, {withFileTypes:true}).flatMap(entry => entry.isDirectory()
    ? walk(path.join(folder,entry.name)) : [path.join(folder,entry.name)]);
}
function attributes(text, offset) {
  while (/\s/.test(text[offset] ?? '')) offset++;
  if(text[offset] !== '(') return {value:'',end:offset};
  const start = offset++;
  let depth = 1, quote = false, escaped = false;
  while(offset < text.length && depth) {
    const ch = text[offset++];
    if(quote) { if(escaped) escaped=false; else if(ch === '\\') escaped=true; else if(ch === '"') quote=false; }
    else if(ch === '"') quote=true;
    else if(ch === '(') depth++;
    else if(ch === ')') depth--;
  }
  if(depth) throw new Error('Unbalanced mapping annotation');
  return {value:text.slice(start+1,offset-1),end:offset};
}
function mappingPaths(value) {
  const named = value.match(/\b(?:value|path)\s*=\s*(\{[^}]*\}|"(?:\\.|[^"\\])*")/);
  const positional = value.trim().match(/^(\{[^}]*\}|"(?:\\.|[^"\\])*")/);
  const expression = named?.[1] ?? positional?.[1];
  if(!expression) return [''];
  return [...expression.matchAll(/"((?:\\.|[^"\\])*)"/g)].map(match=>match[1]);
}
const records=[];
for(const file of walk(source).filter(file=>file.endsWith('Controller.java'))) {
  const text=fs.readFileSync(file,'utf8');
  const base=text.match(/@RequestMapping\b/);
  const bases=base?mappingPaths(attributes(text,base.index+base[0].length).value):[''];
  for(const match of text.matchAll(/@(Get|Post|Put|Delete|Patch)Mapping\b/g)) {
    const attr=attributes(text,match.index+match[0].length);
    const signature=text.slice(attr.end).match(/\b(\w+)\s*\([\s\S]*?\)\s*(?:throws\s+[\w.,\s]+)?\s*\{/);
    if(!signature) throw new Error('Missing handler at '+file+':'+match.index);
    records.push({
      controller:path.basename(file,'.java'),handler:signature[1],method:match[1].toUpperCase(),
      source:path.relative(root,file).replaceAll('\\','/'),line:text.slice(0,match.index).split('\n').length,
      paths:bases.flatMap(base=>mappingPaths(attr.value).map(tail=>base+tail)),
    });
  }
}
records.sort((a,b)=>a.controller.localeCompare(b.controller)||a.line-b.line);
fs.mkdirSync(out,{recursive:true});
fs.writeFileSync(path.join(out,'controller-inventory.json'),JSON.stringify(records,null,2));
const lines=['# MGHP HTTP inventory before AUTHZ cutover','',
  'Generated from current Java mappings. This inventories existing API only; permission/scoped-route mapping is reviewed separately.','',
  '| Controller / handler | HTTP | Existing route | Source |','|---|---|---|---|',
  ...records.flatMap(record=>record.paths.map(route=>`| ${record.controller}.${record.handler} | ${record.method} | \`${route}\` | ${record.source}:${record.line} |`))];
fs.writeFileSync(path.join(out,'controller-inventory.md'),lines.join('\n')+'\n');
const counts={}; for(const record of records) counts[record.controller]=(counts[record.controller]||0)+1;
console.log(JSON.stringify({handlers:records.length,controllers:Object.keys(counts).length,counts},null,2));
