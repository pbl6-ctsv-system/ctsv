import {isReviewFields,isAcademicEvidence} from './academic-evidence.mjs';
import {isTuitionEvidence,nonPositiveTuition} from './tuition-evidence.mjs';
import type {AuthClient} from '../../../shared/types/api';
import type {Page} from '../types/grouped-round';
import type {RunContext,RunCommand,RunAck,Run,RunResult,ResultPage,ResultDetail,ResultFilter} from '../types/run';
import {id,integer,invalid,nullableText,record,requestSignal} from './validation.mjs';
import {GROUP_MEDIA,isGroup,groupKey} from './group-contract.mjs';
const BASE='/api/ctsv/hoc-bong/kkht/dot-xet',headers={Accept:GROUP_MEDIA};
export const runRevision=(x:unknown):x is string=>typeof x==='string'&&/^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/.test(x);
export const runTag=(x:unknown):x is string=>typeof x==='string'&&/^"[A-Za-z0-9_-]+"$/.test(x);
export const runUuid=(x:unknown):x is string=>typeof x==='string'&&/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(x);
const decimal=(x:unknown):x is string=>typeof x==='string'&&/^-?(0|[1-9][0-9]*)(\.[0-9]+)?$/.test(x);
const numberOrNull=(x:unknown)=>x===null||decimal(x),date=(x:unknown)=>typeof x==='string'&&Number.isFinite(Date.parse(x));
const status=(x:unknown)=>typeof x==='string'&&['queued','running','retry_wait','succeeded','failed','stale'].includes(x);
export const activeRun=(x:Pick<Run,'status'>)=>['queued','running','retry_wait'].includes(x.status);
function root(round:string){if(!id(round))throw invalid();return BASE+'/'+round;}
function path(round:string,run:string){if(!id(run))throw invalid();return root(round)+'/lan-xet/'+run;}
function paging(p:number){if(!integer(p,0,5000))throw invalid();return new URLSearchParams({page:String(p),size:'20'});}
function page(x:Record<string,unknown>,p:number,rows:unknown){return x.page===p&&x.size===20&&integer(x.totalElements,0,Number.MAX_SAFE_INTEGER)&&Array.isArray(rows)&&rows.length===Math.min(20,Math.max(0,x.totalElements-p*20));}
export async function readRunContext(client:AuthClient,round:string,signal?:AbortSignal):Promise<RunContext>{
 const r=await client.request(root(round)+'/ngu-canh-chay-xet',{headers,signal:requestSignal(signal)}),v=record(await r.json());
 if(!v||!runTag(v.roundEtag)||!runRevision(v.contextRevision)||!(v.fundRevision===null||runRevision(v.fundRevision))||typeof v.canStart!=='boolean'||!Array.isArray(v.blockingReasons)||!v.blockingReasons.every(x=>typeof x==='string')||![v.activeRunId,v.latestRunId].every(x=>x===null||id(x))||v.canStart&&(v.blockingReasons.length>0||v.fundRevision===null||v.activeRunId!==null))throw invalid();
 return v as RunContext;
}
function ack(v:unknown,round:string,key?:string):v is RunAck{const r=record(v);return !!r&&id(r.id)&&r.roundId===round&&runUuid(r.requestId)&&(!key||r.requestId===key)&&status(r.status)&&r.statusUrl===path(round,r.id);}
export async function submitRun(client:AuthClient,round:string,c:RunCommand,tag:string):Promise<RunAck>{
 if(!runUuid(c.requestId)||!runRevision(c.contextRevision)||!runRevision(c.fundRevision)||!runTag(tag))throw invalid();
 const response=await client.request(root(round)+'/lan-xet',{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':tag},body:JSON.stringify({requestId:c.requestId,contextRevision:c.contextRevision,fundRevision:c.fundRevision}),signal:requestSignal()}),v:unknown=await response.json();
 if(![200,202].includes(response.status)||!ack(v,round,c.requestId))throw invalid();return v;
}
export async function lookupRun(client:AuthClient,round:string,key:string,signal?:AbortSignal):Promise<RunAck|null>{
 if(!runUuid(key))throw invalid();try{const r=await client.request(root(round)+'/yeu-cau-chay-xet/'+key,{headers,signal:requestSignal(signal)}),v:unknown=await r.json();if(!ack(v,round,key))throw invalid();return v;}catch(e){if(typeof e==='object'&&e!==null&&'status' in e&&e.status===404)return null;throw e;}
}
function isRun(value:unknown,round:string):value is Run{
 const v=record(value),p=record(v?.progress),c=record(v?.context),error=record(v?.error);
 if(!v||!p||!c||!id(v.id)||v.roundId!==round||!runUuid(v.requestId)||!status(v.status)||!['queued','validating','conditions','classification','amounts','ranking','publishing','finished'].includes(String(v.phase))||!integer(v.runNumber,1,2147483647)||!integer(v.attempt,0,10)||!integer(p.total,0,2147483647)||!integer(p.processed,0,Number(p.total))||!date(v.requestedAt)||!date(v.updatedAt)||!(v.startedAt===null||date(v.startedAt))||!(v.completedAt===null||date(v.completedAt))||!integer(v.nextPollAfterSeconds,0,3600)||typeof v.resultAvailable!=='boolean'||!(v.error===null||error&&typeof error.code==='string'&&typeof error.message==='string'&&typeof error.retryable==='boolean')||!integer(c.inputRevision,1,2147483647)||!id(c.scopeVersionId)||![c.contextRevision,c.sourceRevision,c.fundRevision].every(runRevision)||typeof c.pipelineVersion!=='string')return false;
 if(v.status==='succeeded')return v.resultAvailable&&v.phase==='finished'&&v.completedAt!==null&&v.startedAt!==null&&v.attempt>=1&&p.processed===p.total&&v.nextPollAfterSeconds===0;
 if(v.resultAvailable||v.completedAt!==null||v.phase==='finished')return false;
 if(v.status==='queued')return v.attempt===0&&v.startedAt===null&&p.processed===0&&v.phase==='queued';
 if(['failed','stale'].includes(String(v.status)))return v.nextPollAfterSeconds===0&&(v.attempt===0?v.startedAt===null:v.startedAt!==null);
 return v.attempt>=1&&v.startedAt!==null;
}
export async function readRun(client:AuthClient,round:string,run:string,signal?:AbortSignal):Promise<Run>{const r=await client.request(path(round,run),{headers,signal:requestSignal(signal)}),v:unknown=await r.json();if(!isRun(v,round)||v.id!==run)throw invalid();return v;}
export async function listRuns(client:AuthClient,round:string,p=0,signal?:AbortSignal):Promise<Page<Run>>{const q=paging(p),r=await client.request(root(round)+'/lan-xet?'+q,{headers,signal:requestSignal(signal)}),v=record(await r.json());if(!v||!page(v,p,v.items)||!(v.items as unknown[]).every(x=>isRun(x,round))||new Set((v.items as Run[]).map(x=>x.id)).size!==(v.items as Run[]).length)throw invalid();return v as Page<Run>;}
function result(value:unknown):value is RunResult{
 const r=record(value);if(!r||!isReviewFields(r)||(r.className!==undefined&&!nullableText(r.className))||!['id','studentId','programmeId','cohortId','groupId'].every(k=>id(r[k]))||!['studentNumber','studentName','reason'].every(k=>nullableText(r[k]))||!['DAT','KHONG_DAT','KHONG_XET'].includes(String(r.status))||!numberOrNull(r.academicAverage)||!numberOrNull(r.conductScore)||!decimal(r.tuition))return false;
 return r.status==='DAT'?['A','B','C'].includes(String(r.level))&&decimal(r.multiplier)&&numberOrNull(r.automaticAmount)&&integer(r.displayOrder,1,2147483647)&&r.academicAverage!==null&&r.conductScore!==null:r.level===null&&r.multiplier===null&&r.automaticAmount===null&&r.displayOrder===null;
}
export async function listResults(client:AuthClient,round:string,run:string,filter:ResultFilter={},signal?:AbortSignal):Promise<ResultPage>{
 const p=filter.page??0,q=paging(p);if(filter.needsReview!==undefined){if(typeof filter.needsReview!=='boolean')throw invalid();if(filter.needsReview)q.set('needsReview','true');}if(filter.status){if(!['DAT','KHONG_DAT','KHONG_XET'].includes(filter.status))throw invalid();q.set('status',filter.status);}if((filter.cohortId===undefined)!==(filter.groupId===undefined))throw invalid();if(filter.cohortId){if(!id(filter.cohortId)||!id(filter.groupId))throw invalid();q.set('cohortId',filter.cohortId);q.set('groupId',filter.groupId!);}
 if(filter.q!==undefined){if(typeof filter.q!=='string'||filter.q.length>100||/[\u0000-\u001f\u007f-\u009f]/.test(filter.q))throw invalid();const name=filter.q.trim().normalize('NFC');if(name)q.set('q',name);}
 const response=await client.request(path(round,run)+'/ket-qua?'+q,{headers,signal:requestSignal(signal)}),v=record(await response.json());
 if(!v||v.runId!==run||!runRevision(v.resultHash)||response.headers.get('ETag')!=='"'+v.resultHash+'"'||!page(v,p,v.items)||!Array.isArray(v.groups)||!v.groups.every(x=>{const g=record(x);return g&&isGroup(g.group)&&g.cohortId===g.group.cohortId&&g.groupId===g.group.groupId&&id(g.fundVersionId)&&['studentCount','eligibleCount','failedCount','notAssessedCount','selectedCount'].every(k=>integer(g[k],0,2147483647))&&Number(g.studentCount)===Number(g.eligibleCount)+Number(g.failedCount)+Number(g.notAssessedCount)&&['totalTuition','budget'].every(k=>decimal(g[k]))&&['totalAmount','remaining'].every(k=>numberOrNull(g[k]))&&(g.totalAmount===null)===(g.remaining===null);})||!(v.items as unknown[]).every(result))throw invalid();
 const b=v as ResultPage;if(new Set(b.items.map(x=>x.id)).size!==b.items.length||new Set(b.groups.map(g=>groupKey(g.group))).size!==b.groups.length||b.items.some(x=>!b.groups.some(g=>groupKey(g.group)===groupKey(x)&&g.group.programmes.some(p=>p.id===x.programmeId))||filter.needsReview&&x.needsReview!==true||filter.status&&x.status!==filter.status||filter.cohortId&&(x.cohortId!==filter.cohortId||x.groupId!==filter.groupId)))throw invalid();return b;
}
export async function readResult(client:AuthClient,round:string,run:string,key:string,hash:string,signal?:AbortSignal):Promise<ResultDetail>{
 if(!id(key)||!runRevision(hash))throw invalid();const response=await client.request(path(round,run)+'/ket-qua/'+key,{headers,signal:requestSignal(signal)}),v=record(await response.json());
 if(response.headers.get('ETag')!=='"'+hash+'"')throw invalid();return resultDetail(v,key,hash);
}
export function resultDetail(raw:unknown,key:string,hash:string):ResultDetail{const v=record(raw);
 if(!v||v.resultHash!==hash||!result(v.result)||v.result.id!==key||!Array.isArray(v.conditions)||!v.conditions.every(x=>{const c=record(x);return c&&typeof c.ma==='string'&&nullableText(c.thucTe)&&nullableText(c.nguong)&&['DAT','KHONG_DAT','KHONG_AP_DUNG','CANH_BAO'].includes(String(c.ketQua));})||!Array.isArray(v.classification)||!v.classification.every(x=>{const c=record(x);return c&&['A','B','C'].includes(String(c.loai))&&decimal(c.diemHocBongToiThieu)&&integer(c.diemRenLuyenToiThieu,0,100)&&typeof c.dat==='boolean';})||!record(v.sourceBasis))throw invalid();
 const source=record(v.sourceBasis)!;const a=record(v.amountBasis);if(source.tuition!==undefined&&!isTuitionEvidence(source.tuition))throw invalid();
 if(source.academic!==undefined){if(!isAcademicEvidence(source.academic)||JSON.stringify(record(source.academic)?.issues)!==JSON.stringify(v.result.reviewReasons))throw invalid();}
 if(v.result.needsReview&&!isAcademicEvidence(source.academic))throw invalid();
 if(v.conditions.some((c:unknown)=>{const check=record(c);return check?.ketQua==='CANH_BAO'&&(check.ma!=='COURSE_FINAL_GRADE_MIN'||check.nguong===null);}))throw invalid();
 if(v.conditions.some((c:unknown)=>record(c)?.ketQua==='CANH_BAO')&&!isAcademicEvidence(source.academic))throw invalid();
 if(v.result.status==='DAT'&&v.result.automaticAmount===null&&a?.stage!=='AMOUNT_UNAVAILABLE')throw invalid();
 if(v.amountBasis!==null){
  if(!a||!['ACTUAL_PAID_TUITION','TUITION_DUE'].includes(String(a.formula))||a.rounding!=='HALF_UP'||a.scale!==0||!decimal(a.multiplier))throw invalid();
  if(a.stage==='AMOUNT_UNAVAILABLE'){
   if(a.formula!=='TUITION_DUE'||v.result.status!=='DAT'||v.result.automaticAmount!==null||a.unrounded!==null||a.rounded!==null||!(a.tuition===null||nonPositiveTuition(a.tuition))||!isTuitionEvidence(source.tuition)||record(source.tuition)?.tuitionDue!==a.tuition||a.multiplier!==v.result.multiplier)throw invalid();
  }else if(a.stage!=='FINAL_AMOUNT'||!['tuition','unrounded','rounded'].every(k=>decimal(a[k])))throw invalid();
 }
 return v as ResultDetail;
}
