import {id,record,integer,invalid} from './validation.mjs';
export const money=v=>typeof v==='string'&&/^(0|[1-9][0-9]{0,37})$/.test(v);
export const hash=v=>typeof v==='string'&&/^[A-Za-z0-9_-]{43}$/.test(v);
export const uuid=v=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(v);
export const ids=v=>Array.isArray(v)&&v.every(id)&&new Set(v).size===v.length;
export const councilTag=(run,revision)=>`"hb-council-${run}-${revision?.id??'0'}-${revision?.datasetHash??revision?.resultHash}"`;
function keys(value,allowed,required=allowed){if(!record(value)||Object.keys(value).some(k=>!allowed.includes(k))||required.some(k=>!Object.hasOwn(value,k)))throw invalid();}
export function commandInput(v){
 keys(v,['resultHash','baseRevisionId','selection','changes','confirmAdjustmentRemoval']);if(!hash(v.resultHash)||!(v.baseRevisionId===null||id(v.baseRevisionId))||typeof v.confirmAdjustmentRemoval!=='boolean')throw invalid();
 const s=v.selection;if(!record(s))throw invalid();const allowed=s.mode==='explicit'?['mode','resultIds']:s.mode==='export'?['mode','exportId']:['mode'];keys(s,allowed);
 if(!['all','none','previous','explicit','export'].includes(s.mode)||s.mode==='previous'&&v.baseRevisionId===null||s.mode==='explicit'&&!ids(s.resultIds)||s.mode==='export'&&!id(s.exportId))throw invalid();
 if(!Array.isArray(v.changes)||new Set(v.changes.map(c=>c.resultId)).size!==v.changes.length)throw invalid();
 for(const c of v.changes){keys(c,['resultId','finalAmount','reason'],['resultId']);if(!id(c.resultId)||Object.keys(c).length<2||Object.hasOwn(c,'finalAmount')&&!money(c.finalAmount)||Object.hasOwn(c,'reason')&&(typeof c.reason!=='string'||c.reason.length>2000||/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f]/.test(c.reason)))throw invalid();}
 return structuredClone(v);
}
/** Preserve automatic A/B/C and previously adjusted money while changing decisions. */
export function rowDecision(row,selection,changes,exportIds=[]){
 return indexDecisions(selection,changes,exportIds)(row);
}
export function indexDecisions(selection,changes,exportIds=[]){
 const ids=selection.mode==='explicit'?selection.resultIds:selection.mode==='export'?exportIds:[];
 const chosen=new Set(ids);
 if(chosen.size!==ids.length)throw invalid();
 const edits=new Map();
 for(const change of changes){
  if(edits.has(change.resultId))throw invalid();
  edits.set(change.resultId,change);
 }
 return row=>{
  const a=row.autoResult,edit=edits.get(row.resultId);
  const selected=selection.mode==='all'||selection.mode==='previous'&&row.decision==='CAP'||chosen.has(row.resultId);
  return {...row,decision:selected?'CAP':'KHONG_CAP',finalAmount:selected?(edit?.finalAmount??(row.decision==='CAP'?row.finalAmount:a.automaticAmount)):'0',reason:edit?.reason??(row.decision===(selected?'CAP':'KHONG_CAP')?row.reason:null)};
 };
}
/** Called only by a selection operation needing concrete IDs, never ordinary page navigation. */
export async function collectIds(load,key){const result=[],seen=new Set();let total=null;for(let page=0;page<=5000;page++){
 const v=await load(page);if(!integer(v.totalElements,0,100020)||!integer(v.size,1,200)||v.page!==page||total!==null&&total!==v.totalElements||v.items.length!==Math.min(v.size,Math.max(0,v.totalElements-page*v.size)))throw invalid();total=v.totalElements;
 for(const row of v.items){const value=key(row);if(!id(value)||seen.has(value))throw invalid();seen.add(value);result.push(value);}if((page+1)*v.size>=total)return result;
 }throw invalid();}
const intentKey=(a,r,u)=>'hocbong:council:1:'+a+':'+r+':'+u;
export function storeIntent(storage,v){const input=commandInput(v.input);if(!v.accountId||!id(v.roundId)||!id(v.runId)||!uuid(v.key)||typeof v.etag!=='string')throw invalid();storage.setItem(intentKey(v.accountId,v.roundId,v.runId),JSON.stringify({...v,input}));}
export function restoreIntent(storage,account,round,run){const raw=storage.getItem(intentKey(account,round,run));if(raw===null)return null;const v=JSON.parse(raw);keys(v,['accountId','roundId','runId','key','etag','input']);if(v.accountId!==account||v.roundId!==round||v.runId!==run||!uuid(v.key)||typeof v.etag!=='string')throw invalid();v.input=commandInput(v.input);return v;}
export function removeIntent(storage,a,r,u){storage.removeItem(intentKey(a,r,u));}
