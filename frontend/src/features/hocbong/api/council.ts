import {revision as isRevision,row as isRow,groups} from './council-wire.mjs';
import type {AuthClient} from '../../../shared/types/api';
import type {ResultGroup} from '../types/run';
import type {Page} from '../types/grouped-round';
import type {CouncilCommand,CouncilContext,CouncilDetail,CouncilRevision,CouncilPreview,CouncilRow} from '../types/council';
import {record,id,integer,nullableText,invalid,requestSignal,pageParams} from './validation.mjs';
import {isGroup,groupKey} from './group-contract.mjs';
import {commandInput,hash,uuid,ids,money} from './council-draft.mjs';
export const COUNCIL_MEDIA='application/vnd.ctsv.hocbong.council-1+json';
const headers={Accept:COUNCIL_MEDIA};
const decimal=(v:unknown):v is string=>typeof v==='string'&&/^-?(0|[1-9][0-9]*)(\.[0-9]+)?$/.test(v);
const tag=(v:CouncilRevision)=>`"hb-council-${v.runId}-${v.id}-${v.datasetHash}"`;
function path(round:string,run:string){if(!id(round)||!id(run))throw invalid();return `/api/ctsv/hoc-bong/kkht/dot-xet/${round}/lan-xet/${run}/hoi-dong`;}
export function revision(v:unknown,run:string):v is CouncilRevision{return isRevision(v,run);}
export async function readCouncilContext(client:AuthClient,round:string,run:string,signal?:AbortSignal):Promise<CouncilContext>{const r=await client.request(path(round,run),{headers,signal:requestSignal(signal)}),v=record(await r.json());if(!v||v.runId!==run||!hash(v.resultHash)||!(v.current===null||revision(v.current,run)&&v.current.resultHash===v.resultHash)||typeof v.canSave!=='boolean'||!Array.isArray(v.blockingReasons)||!v.blockingReasons.every(s=>typeof s==='string')||v.canSave&&v.blockingReasons.length||v.councilEtag!==(v.current===null?`"hb-council-${run}-0-${v.resultHash}"`:tag(v.current as CouncilRevision))||r.headers.get('ETag')!==v.councilEtag)throw invalid();return v as CouncilContext;}
export async function readCouncilRevision(client:AuthClient,round:string,run:string,key:string,signal?:AbortSignal):Promise<CouncilDetail>{if(!id(key))throw invalid();const r=await client.request(path(round,run)+'/phien/'+key,{headers,signal:requestSignal(signal)}),v:unknown=await r.json();if(!revision(v,run)||v.id!==key||r.headers.get('ETag')!==tag(v)||!ids((v as CouncilDetail).documentIds))throw invalid();return v as CouncilDetail;}
function page<T>(v:unknown,p:number,check:(x:unknown)=>boolean):Page<T>{const r=record(v);if(!r||r.page!==p||r.size!==20||!integer(r.totalElements,0,Number.MAX_SAFE_INTEGER)||!Array.isArray(r.items)||r.items.length!==Math.min(20,Math.max(0,r.totalElements-p*20))||!r.items.every(check))throw invalid();return r as Page<T>;}

export async function listCouncilRevisions(client:AuthClient,round:string,run:string,p=0,signal?:AbortSignal):Promise<Page<CouncilRevision>>{const r=await client.request(path(round,run)+'/phien?'+pageParams(p),{headers,signal:requestSignal(signal)});return page(await r.json(),p,x=>revision(x,run));}
export function row(v:unknown):v is CouncilRow{return isRow(v);}
export async function selectionIds(client:AuthClient,round:string,run:string,resultHash:string,
 filter:{throughId?:string;revisionId?:string},signal?:AbortSignal):Promise<string[]>{
 const q=new URLSearchParams();
 if(filter.throughId!==undefined){if(!id(filter.throughId)||filter.revisionId!==undefined)throw invalid();q.set('throughId',filter.throughId);}
 if(filter.revisionId!==undefined){if(!id(filter.revisionId))throw invalid();q.set('revisionId',filter.revisionId);}
 const res=await client.request(path(round,run)+'/ma-ket-qua'+(q.size?'?'+q:''),{headers,signal:requestSignal(signal)});
 const v=record(await res.json());
 if(!v||!hash(resultHash)||v.resultHash!==resultHash||v.revisionId!==(filter.revisionId??null)
    ||v.throughId!==(filter.throughId??null)||!ids(v.resultIds))throw invalid();
 const values=v.resultIds as string[];
 if(filter.throughId&&values.at(-1)!==filter.throughId)throw invalid();
 return values;
}
export async function listCouncilRows(client:AuthClient,round:string,run:string,revision:string,filter:{page?:number;decision?:string;groupId?:string;q?:string}={},signal?:AbortSignal):Promise<Page<CouncilRow>>{if(!id(revision))throw invalid();const p=filter.page??0,q=pageParams(p);if(filter.decision){if(!['CAP','KHONG_CAP'].includes(filter.decision))throw invalid();q.set('decision',filter.decision);}if(filter.groupId){if(!id(filter.groupId))throw invalid();q.set('groupId',filter.groupId);}if(filter.q){if(filter.q.length>100||/[\u0000-\u001f\u007f-\u009f]/.test(filter.q))throw invalid();q.set('q',filter.q.trim());}const r=await client.request(path(round,run)+'/phien/'+revision+'/ket-qua?'+q,{headers,signal:requestSignal(signal)});const v=page<CouncilRow>(await r.json(),p,row);if(new Set(v.items.map(x=>x.resultId)).size!==v.items.length||v.items.some(x=>filter.decision&&x.decision!==filter.decision||filter.groupId&&x.autoResult.groupId!==filter.groupId))throw invalid();return v;}
export async function previewCouncil(client:AuthClient,round:string,run:string,input:CouncilCommand,signal?:AbortSignal):Promise<CouncilPreview>{const c=commandInput(input),r=await client.request(path(round,run)+'/xem-truoc',{method:'POST',headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify(c),signal:requestSignal(signal)}),v=record(await r.json());if(!v||v.runId!==run||v.resultHash!==c.resultHash||!(v.sourceExportId===null||id(v.sourceExportId))||!integer(v.eligibleCount,0,2147483647)||!integer(v.grantedCount,0,Number(v.eligibleCount))||!decimal(v.totalAmount)||!groups(v.groups)||!ids(v.affectedAdjustmentResultIds)||(v.groups as ResultGroup[]).reduce((n,g)=>n+g.selectedCount,0)!==v.grantedCount)throw invalid();return v as CouncilPreview;}
export async function saveCouncil(client:AuthClient,round:string,run:string,input:CouncilCommand,etag:string,key:string){const c=commandInput(input);if(!uuid(key)||!/^"hb-council-[^"\s]+"$/.test(etag))throw invalid();const r=await client.request(path(round,run),{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':etag,'Idempotency-Key':key},body:JSON.stringify(c),signal:requestSignal()}),v:unknown=await r.json();if(![200,201].includes(r.status)||!revision(v,run)||v.resultHash!==c.resultHash||r.headers.get('ETag')!==tag(v)||!['true','false'].includes(r.headers.get('Idempotency-Replayed')??''))throw invalid();return{revision:v,etag:tag(v),unchanged:r.headers.get('Unchanged')==='true'};}
export async function lookupCouncil(client:AuthClient,round:string,run:string,key:string,signal?:AbortSignal):Promise<string|null>{if(!uuid(key))throw invalid();try{const r=await client.request(path(round,run)+'/lenh/'+key,{headers,signal:requestSignal(signal)}),v=record(await r.json());if(!v||v.requestId!==key||!id(v.revisionId))throw invalid();return v.revisionId;}catch(e){if(e&&typeof e==='object'&&'status'in e&&e.status===404)return null;throw e;}}
