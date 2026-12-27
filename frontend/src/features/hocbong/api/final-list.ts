import type {AuthClient} from '../../../shared/types/api';
import {id,record,integer,invalid,requestSignal} from './validation.mjs';
import {uuid} from './council-draft.mjs';
import {readMinutes,type MinutesFile} from './minutes-signing';
import {listFilterParams,type ListReadFilters} from './list-filters.mjs';
export const FINAL_MEDIA='application/vnd.ctsv.hocbong.awards-signing-1+json';
const base='/api/ctsv/hoc-bong/kkht/ky-danh-sach',published='/api/ctsv/hoc-bong/kkht/ket-qua-cong-bo',headers={Accept:FINAL_MEDIA};
export type Publication={id:string;reviewId:string;roundName:string;publishedAt:string;file:MinutesFile};
export type Completion={reviewId:string;minutesCompleted:boolean;canUpload:boolean;canPublish:boolean;publication:Publication|null;etag:string};
export type FinalIntent={accountId:string;reviewId:string;key:string;etag:string;action:'upload'|'publish';sha?:string};
const tag=(v:unknown)=>typeof v==='string'&&/^"hb-awards-[1-9][0-9]*-(?:new-)?[A-Za-z0-9_-]{11}"$/.test(v);
const sha=(v:unknown)=>typeof v==='string'&&/^[a-f0-9]{64}$/.test(v);
function publication(v:unknown):v is Publication{const p=record(v),f=record(p?.file);return !!p&&id(p.id)&&id(p.reviewId)&&typeof p.roundName==='string'&&typeof p.publishedAt==='string'&&Number.isFinite(Date.parse(p.publishedAt))&&!!f&&id(f.id)&&typeof f.fileName==='string'&&sha(f.sha256);}
function root(review:string){if(!id(review))throw invalid();return base+'/'+review;}
export async function readCompletion(client:AuthClient,review:string,signal?:AbortSignal):Promise<Completion>{
 const r=await client.request(root(review)+'/hoan-tat',{headers,signal:requestSignal(signal)}),d=record(await r.json());
 if(!d||d.reviewId!==review||['minutesCompleted','canUpload','canPublish'].some(k=>typeof d[k]!=='boolean')||!tag(d.etag)||d.etag!==r.headers.get('ETag')||!(d.publication===null||publication(d.publication)&&d.publication.reviewId===review)||d.canPublish&&(!d.minutesCompleted||d.publication!==null)||d.canUpload&&!d.minutesCompleted)throw invalid();return d as Completion;
}
export async function uploadFinalPdf(client:AuthClient,v:FinalIntent,file:File){
 if(v.action!=='upload')throw invalid();const body=new FormData();body.set('file',file);
 await client.request(root(v.reviewId)+'/tai-len',{method:'POST',headers:{...headers,'If-Match':v.etag,'Idempotency-Key':v.key},body});
 return readMinutes(client,v.reviewId,undefined,'awards');
}
export async function bindStoredFinalPdf(client:AuthClient,v:FinalIntent){
 if(v.action!=='upload')throw invalid();await client.request(root(v.reviewId)+'/gan-tep-da-tai',{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':v.etag,'Idempotency-Key':v.key},body:'{}'});return readMinutes(client,v.reviewId,undefined,'awards');
}
export async function publishFinal(client:AuthClient,v:FinalIntent){
 if(v.action!=='publish')throw invalid();const r=await client.request(root(v.reviewId)+'/cong-bo',{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':v.etag,'Idempotency-Key':v.key},body:'{}'}),p:unknown=await r.json();if(!publication(p)||p.reviewId!==v.reviewId)throw invalid();return p;
}
function intent(v:unknown):v is FinalIntent{const d=record(v);return !!d&&uuid(d.accountId)&&id(d.reviewId)&&uuid(d.key)&&tag(d.etag)&&(d.action==='upload'?sha(d.sha):d.action==='publish'&&d.sha===undefined);}
const key=(account:string)=>{if(!uuid(account))throw invalid();return 'ctsv:hb:final-list-command:'+account;};
export function storeFinalIntent(storage:Storage,v:FinalIntent){if(!intent(v))throw invalid();const text=JSON.stringify(v);storage.setItem(key(v.accountId),text);if(storage.getItem(key(v.accountId))!==text)throw invalid();}
export function restoreFinalIntent(storage:Storage,account:string):FinalIntent|null{const text=storage.getItem(key(account));if(text===null)return null;const d:unknown=JSON.parse(text);if(!intent(d)||d.accountId!==account)throw invalid();return d;}
export function clearFinalIntent(storage:Storage,account:string){storage.removeItem(key(account));}
export async function listPublications(client:AuthClient,page=0,signal?:AbortSignal,filters:ListReadFilters={}){
 if(!integer(page,0,5000))throw invalid();const params=new URLSearchParams({page:String(page),size:'20'});for(const [key,value] of listFilterParams(filters))params.set(key,value);
 const r=await client.request(published+'?'+params,{headers,signal:requestSignal(signal)}),d=record(await r.json());
 if(!d||d.page!==page||d.size!==20||!integer(d.totalElements,0,Number.MAX_SAFE_INTEGER)||!Array.isArray(d.items)||!d.items.every(publication)||d.items.length!==Math.min(20,Math.max(0,Number(d.totalElements)-page*20))||new Set(d.items.map(v=>v.id)).size!==d.items.length)throw invalid();return d as {items:Publication[];page:number;size:number;totalElements:number};
}
