import type {AuthClient} from '../../../shared/types/api';
import type {PdfGeometry} from '../../../shared/ui/pdf';
import {id,record,integer,invalid,requestSignal} from './validation.mjs';
import {uuid} from './council-draft.mjs';
export const MINUTES_MEDIA='application/vnd.ctsv.hocbong.minutes-signing-1+json';
const BASE='/api/ctsv/hoc-bong/kkht/ky-bien-ban',headers={Accept:MINUTES_MEDIA};
export type MinutesFile={id:string;fileName:string;sha256:string};
export type MinutesStep={order:number;role:string;email:string;state:string;actorId:string|null;signedAt:string|null;output:MinutesFile|null;geometry:PdfGeometry|null;errorCode:string|null};
export type MinutesDetail={reviewId:string;roundId:string;runId:string;roundName:string;requestId:string|null;mode:'TEST';state:string;etag:string;currentStep:number;canPrepare:boolean;canSign:boolean;canRecover:boolean;configured:boolean;original:MinutesFile;input:MinutesFile;steps:MinutesStep[]};
export type MinutesItem=Pick<MinutesDetail,'reviewId'|'roundId'|'runId'|'roundName'|'state'|'currentStep'>;
export type MinutesPage={items:MinutesItem[];page:number;size:number;totalElements:number};
export type MinutesIntent={accountId:string;key:string;reviewId:string;order:number;etag:string;geometry?:PdfGeometry};
const states=['unprepared','waiting','queued','upload_intent','uploaded','sign_intent','receipt','unknown','completed','stopped'];
const roles=['cv_ctsv','pho_truong_phong','pho_hieu_truong'],emails=['officer.e@dut.udn.vn','staff.c@dut.udn.vn','officer.e@dut.udn.vn'];
const account=(v:unknown)=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const tag=(v:unknown)=>typeof v==='string'&&/^"hb-minutes-[1-9][0-9]*-(?:new-)?[A-Za-z0-9_-]{11}"$/.test(v);
export const geometry=(v:unknown):v is PdfGeometry=>{const g=record(v);return !!g&&integer(g.page,1,2147483647)&&['x','y','width','height'].every(k=>typeof g[k]==='number'&&Number.isFinite(g[k])&&(g[k] as number)>=0)&&(g.width as number)>0&&(g.height as number)>0;};
const file=(v:unknown)=>{const f=record(v);return !!f&&id(f.id)&&typeof f.fileName==='string'&&!!f.fileName&&typeof f.sha256==='string'&&/^[a-f0-9]{64}$/.test(f.sha256);};
const item=(v:unknown)=>{const d=record(v);return !!d&&id(d.reviewId)&&id(d.roundId)&&id(d.runId)&&typeof d.roundName==='string'&&states.includes(String(d.state))&&integer(d.currentStep,0,3);};
function root(review:string){if(!id(review))throw invalid();return BASE+'/'+review;}
export async function readMinutes(client:AuthClient,review:string,signal?:AbortSignal):Promise<MinutesDetail>{
 const r=await client.request(root(review),{headers,signal:requestSignal(signal)});return detail(r,review);
}
async function detail(r:Response,review:string):Promise<MinutesDetail>{
 const d=record(await r.json());
 if(!d||!item(d)||d.reviewId!==review||d.mode!=='TEST'||!(d.requestId===null||id(d.requestId))||!tag(d.etag)||d.etag!==r.headers.get('ETag')
  ||['canPrepare','canSign','canRecover','configured'].some(k=>typeof d[k]!=='boolean')||!file(d.original)||!file(d.input)||!Array.isArray(d.steps)||d.steps.length!==(d.requestId===null?0:3))throw invalid();
 const steps=d.steps as MinutesStep[];
 if(steps.some((s,i)=>!record(s)||s.order!==i+1||s.role!==roles[i]||s.email!==emails[i]||!states.includes(s.state)||!['waiting','queued','upload_intent','uploaded','sign_intent','receipt','unknown','completed'].includes(s.state)
  ||!(s.actorId===null||id(s.actorId))||!(s.errorCode===null||typeof s.errorCode==='string'&&/^[A-Z0-9_]{1,100}$/.test(s.errorCode))
  ||!(s.geometry===null||geometry(s.geometry))||!(s.output===null||file(s.output))||!(s.signedAt===null||Number.isFinite(Date.parse(s.signedAt)))
  ||s.state==='completed'&&(!s.output||!s.actorId||!s.signedAt)||s.state!=='completed'&&s.output!==null))throw invalid();
 const next=steps.length?steps.findIndex(s=>s.state!=='completed')+1:1;
 if(d.currentStep!==next||d.state==='completed'&&next!==0||d.canPrepare&&d.requestId!==null||d.canSign&&(!d.configured||!next||steps[next-1]?.state!=='waiting'))throw invalid();
 const source=next<=1?d.original:steps[next-2].output;
 const expected=next===0?steps[2]?.output:source;
 if(!expected||['id','fileName','sha256'].some(k=>(expected as Record<string,unknown>)[k]!==record(d.input)?.[k]))throw invalid();
 return d as MinutesDetail;
}
export async function listMinutes(client:AuthClient,p=0,signal?:AbortSignal):Promise<MinutesPage>{
 if(!integer(p,0,5000))throw invalid();const r=await client.request(BASE+'?'+new URLSearchParams({page:String(p),size:'20'}),{headers,signal:requestSignal(signal)}),v=record(await r.json());
 if(!v||v.page!==p||v.size!==20||!integer(v.totalElements,0,Number.MAX_SAFE_INTEGER)||!Array.isArray(v.items)||v.items.length!==Math.min(20,Math.max(0,(v.totalElements as number)-p*20))||!v.items.every(item)||new Set(v.items.map(x=>x.reviewId)).size!==v.items.length)throw invalid();return v as MinutesPage;
}
function intent(v:unknown):v is MinutesIntent {const x=record(v);return !!x&&account(x.accountId)&&uuid(x.key)&&id(x.reviewId)&&integer(x.order,0,3)&&tag(x.etag)&&(x.order===0?x.geometry===undefined:geometry(x.geometry));}
export async function sendMinutes(client:AuthClient,v:MinutesIntent):Promise<MinutesDetail>{
 if(!intent(v))throw invalid();const suffix=v.order===0?'/chuan-bi':'/buoc/'+v.order;
 const r=await client.request(root(v.reviewId)+suffix,{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':v.etag,'Idempotency-Key':v.key},body:JSON.stringify(v.order===0?{}:{geometry:v.geometry,confirmReviewed:true})});return detail(r,v.reviewId);
}
export async function lookupMinutes(client:AuthClient,v:MinutesIntent){
 if(!intent(v))throw invalid();try{const r=await client.request(BASE+'/lenh/'+v.key,{headers}),d=record(await r.json());if(!d||d.requestId!==v.key||d.reviewId!==v.reviewId||d.order!==v.order)throw invalid();return await readMinutes(client,v.reviewId);}catch(e){if(e&&typeof e==='object'&&'status'in e&&e.status===404)return null;throw e;}
}
export async function recoverMinutes(client:AuthClient,v:MinutesDetail){const r=await client.request(root(v.reviewId)+'/phuc-hoi',{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':v.etag},body:'{}'});return detail(r,v.reviewId);}
const storageKey=(owner:string)=>{if(!account(owner))throw invalid();return 'ctsv:hb:minutes-signing:'+owner;};
export function saveMinutesIntent(storage:Storage,v:MinutesIntent){if(!intent(v))throw invalid();const text=JSON.stringify(v);storage.setItem(storageKey(v.accountId),text);if(storage.getItem(storageKey(v.accountId))!==text)throw invalid();}
export function restoreMinutesIntent(storage:Storage,owner:string):MinutesIntent|null{const raw=storage.getItem(storageKey(owner));if(raw===null)return null;const v:unknown=JSON.parse(raw);if(!intent(v)||(v as MinutesIntent).accountId!==owner)throw invalid();return v as MinutesIntent;}
export function clearMinutesIntent(storage:Storage,owner:string){storage.removeItem(storageKey(owner));}
