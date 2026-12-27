const fs=require('node:fs');
const path=require('node:path');
const root=path.resolve(process.argv[2]||'');
if(!root.toLowerCase().startsWith('d:\\ctsv-test-artifacts\\mghp\\')) throw new Error('Use the approved D: run directory');
const directory=path.join(root,'integration');
const files=fs.readdirSync(directory).filter(name=>name.startsWith('anonymous-endpoints-')&&name.endsWith('.json'));
const manifestFile=files.sort((a,b)=>fs.statSync(path.join(directory,a)).mtimeMs-fs.statSync(path.join(directory,b)).mtimeMs).at(-1);
if(!manifestFile) throw new Error('No executed endpoint inventory');
const manifest=JSON.parse(fs.readFileSync(path.join(directory,manifestFile),'utf8'));
const observations=[];
for(const name of fs.readdirSync(directory).filter(name=>name.startsWith('http-observations-')&&name.endsWith('.json')))
  observations.push(...JSON.parse(fs.readFileSync(path.join(directory,name),'utf8')));
function regex(template) {
  let expression='';let at=0;
  for(const match of template.matchAll(/\{([^}]+)\}/g)) {
    expression+=template.slice(at,match.index).replace(/[.*+?^${}()|[\]\\]/g,'\\$&');
    const colon=match[1].indexOf(':');expression+=colon>=0?'(?:'+match[1].slice(colon+1)+')':'[^/]+';at=match.index+match[0].length;
  }
  expression+=template.slice(at).replace(/[.*+?^${}()|[\]\\]/g,'\\$&');return new RegExp('^'+expression+'$');
}
const coverage=manifest.map(endpoint=>{
  const route=regex(endpoint.template);
  const calls=observations.filter(item=>item.method===endpoint.method&&route.test(item.path.split('?')[0]));
  const statuses=[...new Set(calls.map(item=>item.status))].sort((a,b)=>a-b);
  return {method:endpoint.method,template:endpoint.template,handler:endpoint.handler,observations:calls.length,statuses,
    anonymousDenied:statuses.includes(401),withoutGrantDenied:endpoint.withoutGrantStatus===403,
    observedSuccess:statuses.some(status=>status>=200&&status<300),observedNon401Negative:statuses.some(status=>status>=400&&status!==401),
    observedScopedNegative:calls.some(item=>item.actorKind==='authenticated' && item.status>=400 && item.status!==401)};
});
const result={manifest:manifestFile,recordedOperations:coverage.length,observedSuccess:coverage.filter(item=>item.observedSuccess).length,
  anonymousDenied:coverage.filter(item=>item.anonymousDenied).length,withoutGrantDenied:coverage.filter(item=>item.withoutGrantDenied).length,
  observedOtherNegative:coverage.filter(item=>item.observedNon401Negative).length,
  observedScopedNegative:coverage.filter(item=>item.observedScopedNegative).length,
  limitations:['Recorded HTTP coverage is not branch/line coverage.','Upload helper assertions and SQL-worker execution are proved by test reports/ledgers; older HTTP observations do not record every upload call.','Only-401 entries still require business tests; do not label them fully tested.'],endpoints:coverage};
fs.writeFileSync(path.join(root,'endpoint-coverage.json'),JSON.stringify(result,null,2));
console.log(JSON.stringify({...result,endpoints:undefined},null,2));
