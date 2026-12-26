import type {AuthClient} from '../../../shared/types/api';
import type {PdfGeometry} from '../../../shared/ui/pdf';
import {id,record,integer,invalid,requestSignal} from './validation.mjs';
import {uuid} from './council-draft.mjs';
import {listFilterParams,type ListReadFilters} from './list-filters.mjs';
export type SigningKind='minutes'|'awards'|'tt-minutes'|'tt-awards';
export const sponsoredSigning=(kind:SigningKind)=>kind.startsWith('tt-');
export const awardsSigning=(kind:SigningKind)=>kind.endsWith('awards');
export const signingRoles=(kind:SigningKind)=>kind==='tt-minutes'?[0,2]:awardsSigning(kind)?[1,2]:[0,1,2];
export const MINUTES_MEDIA='application/vnd.ctsv.hocbong.minutes-signing-1+json';
export const signingBase=(kind:SigningKind)=>'/api/ctsv/hoc-bong/'+(sponsoredSigning(kind)?'quan-ly/tai-tro/':'kkht/')+(awardsSigning(kind)?'ky-danh-sach':'ky-bien-ban');
const base=signingBase;
export const signingMedia=(kind:SigningKind)=>({Accept:'application/vnd.ctsv.hocbong.'+(sponsoredSigning(kind)?'sponsored-':'')+(awardsSigning(kind)?'awards':'minutes')+'-signing-1+json'});
const media=signingMedia;
export type MinutesFile={id:string;fileName:string;sha256:string};
export type MinutesStep={order:number;role:string;email:string;state:string;actorId:string|null;signedAt:string|null;output:MinutesFile|null;geometry:PdfGeometry|null;errorCode:string|null};
export type MinutesDetail={reviewId:string;roundId:string;runId:string;roundName:string;requestId:string|null;mode:'TEST';state:string;etag:string;currentStep:number;canPrepare:boolean;canSign:boolean;canRecover:boolean;configured:boolean;original:MinutesFile|null;input:MinutesFile|null;steps:MinutesStep[]};
export type MinutesItem=Pick<MinutesDetail,'reviewId'|'roundId'|'runId'|'roundName'|'state'|'currentStep'>;
export type MinutesPage={items:MinutesItem[];page:number;size:number;totalElements:number};
export type MinutesIntent={kind?:Exclude<SigningKind,'minutes'>;accountId:string;key:string;reviewId:string;order:number;etag:string;geometry?:PdfGeometry};
const states=['unprepared','waiting','queued','upload_intent','uploaded','sign_intent','receipt','unknown','completed','stopped'];
const roles=['cv_ctsv','pho_truong_phong','pho_hieu_truong'],emails=['officer.e@dut.udn.vn','staff.c@dut.udn.vn','officer.e@dut.udn.vn'];
const account=(v:unknown)=>typeof v==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(v);
const tag=(v:unknown,kind:SigningKind='minutes')=>typeof v==='string'&&new RegExp('^"hb-'+(sponsoredSigning(kind)?'tt-':'')+(awardsSigning(kind)?'awards':'minutes')+'-[1-9][0-9]*-(?:new-)?[A-Za-z0-9_-]{11}"$').test(v);
export const geometry=(v:unknown):v is PdfGeometry=>{const g=record(v);return !!g&&integer(g.page,1,2147483647)&&['x','y','width','height'].every(k=>typeof g[k]==='number'&&Number.isFinite(g[k])&&(g[k] as number)>=0)&&(g.width as number)>0&&(g.height as number)>0;};
const file=(v:unknown)=>{const f=record(v);return !!f&&id(f.id)&&typeof f.fileName==='string'&&!!f.fileName&&typeof f.sha256==='string'&&/^[a-f0-9]{64}$/.test(f.sha256);};
const item=(v:unknown,kind:SigningKind='minutes')=>{const d=record(v);return !!d&&id(d.reviewId)&&id(d.roundId)&&id(d.runId)&&typeof d.roundName==='string'&&states.includes(String(d.state))&&integer(d.currentStep,0,signingRoles(kind).length);};
function root(review:string,kind:SigningKind='minutes'){if(!id(review))throw invalid();return base(kind)+'/'+review;}
export async function readMinutes(client:AuthClient,review:string,signal?:AbortSignal,kind:SigningKind='minutes'):Promise<MinutesDetail>{
 const r=await client.request(root(review,kind),{headers:media(kind),signal:requestSignal(signal)});return detail(r,review,kind);
}
async function detail(r:Response,review:string,kind:SigningKind='minutes'):Promise<MinutesDetail>{
 const d=record(await r.json());
 if(!d||!item(d,kind)||d.reviewId!==review||d.mode!=='TEST'||!(d.requestId===null||id(d.requestId))||!tag(d.etag,kind)||d.etag!==r.headers.get('ETag')
  ||['canPrepare','canSign','canRecover','configured'].some(k=>typeof d[k]!=='boolean')||!(file(d.original)&&file(d.input)||(awardsSigning(kind)||sponsoredSigning(kind))&&d.requestId===null&&d.original===null&&d.input===null&&!d.canPrepare&&!d.canSign)||!Array.isArray(d.steps)||d.steps.length!==(d.requestId===null?0:signingRoles(kind).length))throw invalid();
 const steps=d.steps as MinutesStep[];
 if(steps.some((s,i)=>!record(s)||s.order!==i+1||s.role!==roles[signingRoles(kind)[i]]||s.email!==emails[signingRoles(kind)[i]]||!states.includes(s.state)||!['waiting','queued','upload_intent','uploaded','sign_intent','receipt','unknown','completed'].includes(s.state)
  ||!(s.actorId===null||id(s.actorId))||!(s.errorCode===null||typeof s.errorCode==='string'&&/^[A-Z0-9_]{1,100}$/.test(s.errorCode))
  ||!(s.geometry===null||geometry(s.geometry))||!(s.output===null||file(s.output))||!(s.signedAt===null||Number.isFinite(Date.parse(s.signedAt)))
  ||s.state==='completed'&&(!s.output||!s.actorId||!s.signedAt)||s.state!=='completed'&&s.output!==null))throw invalid();
 const next=steps.length?steps.findIndex(s=>s.state!=='completed')+1:1;
 if(d.currentStep!==next||d.state==='completed'&&next!==0||d.canPrepare&&d.requestId!==null||d.canSign&&(!d.configured||!next||steps[next-1]?.state!=='waiting'))throw invalid();
 const source=next<=1?d.original:steps[next-2].output;
 const expected=next===0?steps.at(-1)?.output:source;
 if(!((awardsSigning(kind)||sponsoredSigning(kind))&&expected===null&&d.input===null)&&(!expected||['id','fileName','sha256'].some(k=>(expected as Record<string,unknown>)[k]!==record(d.input)?.[k])))throw invalid();
 return d as MinutesDetail;
}
export async function listMinutes(client:AuthClient,p=0,signal?:AbortSignal,kind:SigningKind='minutes',filters:ListReadFilters={}):Promise<MinutesPage>{
 if(!integer(p,0,5000))throw invalid();const params=new URLSearchParams({page:String(p),size:'20'});for(const [key,value] of listFilterParams(filters))params.set(key,value);
 const r=await client.request(base(kind)+'?'+params,{headers:media(kind),signal:requestSignal(signal)}),v=record(await r.json());
 if(!v||v.page!==p||v.size!==20||!integer(v.totalElements,0,Number.MAX_SAFE_INTEGER)||!Array.isArray(v.items)||v.items.length!==Math.min(20,Math.max(0,(v.totalElements as number)-p*20))||!v.items.every(x=>item(x,kind)&&(!filters.state||x.state===filters.state))||new Set(v.items.map(x=>x.reviewId)).size!==v.items.length)throw invalid();return v as MinutesPage;
}
function intent(v:unknown):v is MinutesIntent {const x=record(v);return !!x&&account(x.accountId)&&uuid(x.key)&&id(x.reviewId)&&(x.kind===undefined||['awards','tt-minutes','tt-awards'].includes(String(x.kind)))&&integer(x.order,0,signingRoles((x.kind??'minutes') as SigningKind).length)&&tag(x.etag,(x.kind??'minutes') as SigningKind)&&(x.order===0?x.geometry===undefined:geometry(x.geometry));}
export async function sendMinutes(client:AuthClient,v:MinutesIntent):Promise<MinutesDetail>{
 if(!intent(v))throw invalid();const kind=v.kind??'minutes',headers=media(kind),suffix=v.order===0?'/chuan-bi':'/buoc/'+v.order;
 const r=await client.request(root(v.reviewId,kind)+suffix,{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':v.etag,'Idempotency-Key':v.key},body:JSON.stringify(v.order===0?{}:{geometry:v.geometry,confirmReviewed:true})});return detail(r,v.reviewId,kind);
}
export async function lookupMinutes(client:AuthClient,v:MinutesIntent){
 if(!intent(v))throw invalid();const kind=v.kind??'minutes';try{const r=await client.request(base(kind)+'/lenh/'+v.key,{headers:media(kind)}),d=record(await r.json());if(!d||d.requestId!==v.key||d.reviewId!==v.reviewId||d.order!==v.order)throw invalid();return await readMinutes(client,v.reviewId,undefined,kind);}catch(e){if(e&&typeof e==='object'&&'status'in e&&e.status===404)return null;throw e;}
}
export async function recoverMinutes(client:AuthClient,v:MinutesDetail,kind:SigningKind='minutes'){const headers=media(kind),r=await client.request(root(v.reviewId,kind)+'/phuc-hoi',{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':v.etag},body:'{}'});return detail(r,v.reviewId,kind);}
const storageKey=(owner:string,kind:SigningKind='minutes')=>{if(!account(owner))throw invalid();return 'ctsv:hb:'+kind+'-signing:'+owner;};
export function saveMinutesIntent(storage:Storage,v:MinutesIntent){if(!intent(v))throw invalid();const text=JSON.stringify(v);storage.setItem(storageKey(v.accountId,v.kind??'minutes'),text);if(storage.getItem(storageKey(v.accountId,v.kind??'minutes'))!==text)throw invalid();}
export function restoreMinutesIntent(storage:Storage,owner:string,kind:SigningKind='minutes'):MinutesIntent|null{const raw=storage.getItem(storageKey(owner,kind));if(raw===null)return null;const v:unknown=JSON.parse(raw);if(!intent(v)||(v as MinutesIntent).accountId!==owner||((v as MinutesIntent).kind??'minutes')!==kind)throw invalid();return v as MinutesIntent;}
export function clearMinutesIntent(storage:Storage,owner:string,kind:SigningKind='minutes'){storage.removeItem(storageKey(owner,kind));}

export function signingApi(kind:SigningKind){return {
 readMinutes:(client:AuthClient,review:string,signal?:AbortSignal)=>readMinutes(client,review,signal,kind),
 listMinutes:(client:AuthClient,page=0,signal?:AbortSignal,filters:ListReadFilters={})=>listMinutes(client,page,signal,kind,filters),
 sendMinutes,lookupMinutes,saveMinutesIntent,
 recoverMinutes:(client:AuthClient,v:MinutesDetail)=>recoverMinutes(client,v,kind),
 restoreMinutesIntent:(storage:Storage,owner:string)=>restoreMinutesIntent(storage,owner,kind),
 clearMinutesIntent:(storage:Storage,owner:string)=>clearMinutesIntent(storage,owner,kind)
};}
