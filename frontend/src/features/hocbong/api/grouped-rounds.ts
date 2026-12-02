import type {AuthClient} from '../../../shared/types/api';
import type {Semester,Page,Group,GroupChoice,GroupCatalog,GroupScope,GroupedRound,LegacyRound,RoundView,Summary,UpdateCommand,CreateCommand,DataCheck} from '../types/grouped-round';
import {id,integer,invalid,nullableText,record,requestSignal} from './validation.mjs';

const BASE='/api/ctsv/hoc-bong',ROUNDS=BASE+'/kkht/dot-xet';
export const GROUP_MEDIA='application/vnd.ctsv.hocbong.groups-1+json';
const headers={Accept:GROUP_MEDIA};
const revision=(v:unknown):v is string=>typeof v==='string'&&/^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/.test(v);
const etag=(v:unknown):v is string=>typeof v==='string'&&/^"[A-Za-z0-9_-]+"$/.test(v);
const decimal=(v:unknown)=>v===null||typeof v==='string'&&/^-?\d+(\.\d+)?$/.test(v);
const nullableId=(v:unknown)=>v===null||id(v);
const unique=(values:string[])=>new Set(values).size===values.length;
export const groupKey=(g:{cohortId:string;internalMajorId:string})=>g.cohortId+':'+g.internalMajorId;
function semester(v:unknown):v is Semester{
 const r=record(v);return !!r&&id(r.id)&&typeof r.code==='string'&&nullableText(r.name)&&nullableText(r.academicYear)
  &&(r.semesterOrder===null||integer(r.semesterOrder,1,2))&&nullableText(r.startDate)&&nullableText(r.endDate)&&typeof r.selectable==='boolean'
  &&(r.selectable?r.unavailableReason===null:typeof r.unavailableReason==='string');
}
function page<T>(v:unknown,p:number,s:number,valid:(x:unknown)=>x is T):v is Page<T>{
 const r=record(v);return !!r&&r.page===p&&r.size===s&&integer(r.totalElements,0,Number.MAX_SAFE_INTEGER)&&Array.isArray(r.items)
  &&r.items.every(valid)&&r.items.length===Math.min(s,Math.max(0,r.totalElements-p*s));
}
function queryPage(p=0,s=20){if(!integer(p,0,100000)||!integer(s,1,100)||p*s>100000)throw new Error('Trang dữ liệu không hợp lệ.');return new URLSearchParams({page:String(p),size:String(s)});}
export async function listSemesters(client:AuthClient,{q='',page:p=0,size=20}:{q?:string;page?:number;size?:number}={},signal?:AbortSignal):Promise<Page<Semester>>{
 const qv=q.trim(),query=queryPage(p,size);if(Array.from(qv).length>128)throw new Error('Từ khóa học kỳ tối đa 128 ký tự.');if(qv)query.set('q',qv);
 const res=await client.request(BASE+'/hoc-ky?'+query,{signal:requestSignal(signal)}),body:unknown=await res.json();
 if(!page(body,p,size,semester))throw invalid();return body;
}
export async function readSemester(client:AuthClient,key:string,signal?:AbortSignal):Promise<Semester>{
 if(!id(key))throw invalid();const r=await client.request(BASE+'/hoc-ky/'+key,{signal:requestSignal(signal)}),b:unknown=await r.json();if(!semester(b)||b.id!==key)throw invalid();return b;
}
export async function defaultSemester(client:AuthClient,signal?:AbortSignal):Promise<Semester|null>{
 const r=await client.request(BASE+'/hoc-ky/mac-dinh',{signal:requestSignal(signal)}),b=record(await r.json());
 if(!b||(b.semester===null?b.reason!=='NO_ELIGIBLE_SEMESTER':!semester(b.semester)||!b.semester.selectable||b.reason!==null))throw invalid();return b.semester as Semester|null;
}
function group(v:unknown):v is Group{
 const r=record(v);if(!r||!id(r.cohortId)||!id(r.internalMajorId)||!nullableId(r.facultyId)||!nullableId(r.nationalMajorId)
  ||!(r.admissionYear===null||integer(r.admissionYear,1,9999))||!['cohortCode','facultyCode','facultyName','nationalMajorCode','nationalMajorName','internalMajorCode','internalMajorName'].every(k=>nullableText(r[k]))||!Array.isArray(r.programmes))return false;
 return r.programmes.every(v=>{const p=record(v);return p&&id(p.id)&&nullableText(p.code)&&nullableText(p.name)&&(p.programType===null||p.programType==='CN'||p.programType==='KS')&&nullableId(p.startSemesterId)&&nullableText(p.startSemesterCode);})&&unique(r.programmes.map(p=>String(record(p)?.id)));
}
function available(g:Group){return id(g.facultyId)&&id(g.nationalMajorId)&&g.admissionYear!==null&&g.programmes.length>0&&g.programmes.every(p=>id(p.startSemesterId)&&typeof p.startSemesterCode==='string');}
function scope(v:unknown):v is GroupScope{
 const r=record(v);return !!r&&r.formatVersion===5&&id(r.id)&&integer(r.revision,1,2147483647)&&r.mode==='groups'&&revision(r.catalogRevision)&&r.membershipRevision===null&&r.studentCount===null
  &&Array.isArray(r.groups)&&r.groups.length>0&&r.groups.length<=2000&&r.groups.every(g=>group(g)&&available(g))&&unique((r.groups as Group[]).map(groupKey));
}
export async function loadGroupCatalog(client:AuthClient,semesterId:string,roundId?:string,signal?:AbortSignal):Promise<GroupCatalog>{
 if(!id(semesterId)||roundId!==undefined&&!id(roundId))throw invalid();const items:GroupChoice[]=[],seen=new Set<string>();let rev:string|undefined,total:number|undefined;
 for(let p=0;p*100<=100000;p++){
  const q=queryPage(p,100);q.set('semesterId',semesterId);if(roundId)q.set('roundId',roundId);
  const res=await client.request(BASE+'/kkht/pham-vi-nguon?'+q,{headers,signal:requestSignal(signal)}),b=record(await res.json());
  const choice=(x:unknown):x is GroupChoice=>{const c=record(x);return !!c&&group(c.group)&&typeof c.selectable==='boolean'&&(c.selectable?c.unavailableReason===null&&available(c.group):typeof c.unavailableReason==='string');};
  const catalogRevision=b?.catalogRevision;
  if(!b||b.formatVersion!==5||!revision(catalogRevision)||!page(b,p,100,choice))throw invalid();
  if(rev===undefined){rev=catalogRevision;total=b.totalElements;}
  if(rev!==catalogRevision||total!==b.totalElements)throw new Error('Danh mục nhóm đã thay đổi. Hãy đọc lại danh mục.');
  for(const c of b.items){const key=groupKey(c.group);if(seen.has(key))throw invalid();seen.add(key);items.push(c);}
  if(items.length===total)return{catalogRevision:rev!,items};
 }
 throw new Error('Danh mục nhóm vượt giới hạn có thể tải đầy đủ.');
}
const config=(r:Record<string,unknown>)=>id(r.ruleVersionId)&&typeof r.applyGraduationEligibility==='boolean'&&['CN','KS','KHONG_LOC'].includes(String(r.programTypeFilter));
function grouped(v:unknown):v is GroupedRound{
 const r=record(v);return !!r&&r.inputModel==='GROUPED'&&id(r.id)&&semester(r.semester)&&integer(r.number,1,2147483647)&&typeof r.name==='string'&&typeof r.status==='string'&&id(r.createdBy)&&integer(r.inputRevision,1,2147483647)&&config(r)&&scope(r.scope);
}
function legacy(value:unknown):LegacyRound|null{
 const envelope=record(value),f=record(envelope?.legacyFoundation);if(!envelope||envelope.inputModel!=='LEGACY'||!id(envelope.id)||!f||f.id!==envelope.id||!semester(f.semester))return null;
 const canonical=f.inputModel==='FOUNDATION',r=canonical?f:record(f.legacyRound),s=record(canonical?f.scope:f.legacyScope);
 if(!r||!integer(r.number,1,2147483647)||typeof r.name!=='string'||typeof r.status!=='string'||!nullableId(r.ruleVersionId)||!(r.applyGraduationEligibility===null||typeof r.applyGraduationEligibility==='boolean')||!(r.programTypeFilter===null||['CN','KS','KHONG_LOC'].includes(String(r.programTypeFilter))))return null;
 if(canonical&&s?.formatVersion!==4||!canonical&&f.inputModel!=='LEGACY')return null;
 const groups:{label:string;programmes:string[]}[]=[];
 if(s){if(!Array.isArray(s.groups))return null;for(const v of s.groups){const g=record(v);if(!g)return null;const texts=['cohortCode','majorName','nationalMajorName','programName'].map(k=>g[k]).filter((x):x is string=>typeof x==='string');groups.push({label:texts.join(' · ')||'Nhóm lịch sử',programmes:[]});}}
 return{id:envelope.id,inputModel:'LEGACY',semester:f.semester,number:r.number,name:r.name,status:r.status,ruleVersionId:r.ruleVersionId as string|null,applyGraduationEligibility:r.applyGraduationEligibility as boolean|null,programTypeFilter:r.programTypeFilter as LegacyRound['programTypeFilter'],upgradeable:canonical,groups};
}
export async function readGroupedRound(client:AuthClient,key:string,signal?:AbortSignal):Promise<RoundView>{
 if(!id(key))throw invalid();const r=await client.request(ROUNDS+'/'+key,{headers,signal:requestSignal(signal)}),b:unknown=await r.json(),tag=r.headers.get('ETag');
 const round=grouped(b)?b:legacy(b);if(!round||round.id!==key||!etag(tag))throw invalid();return{round,etag:tag};
}
export async function listGroupedRounds(client:AuthClient,semesterId:string,{page:p=0,number}:{page?:number;number?:number}={},signal?:AbortSignal):Promise<Page<Summary>>{
 if(!id(semesterId)||number!==undefined&&!integer(number,1,2147483647))throw new Error('Học kỳ hoặc số đợt không hợp lệ.');const q=queryPage(p,20);q.set('semesterId',semesterId);if(number!==undefined)q.set('number',String(number));
 const r=await client.request(ROUNDS+'?'+q,{headers,signal:requestSignal(signal)}),b:unknown=await r.json();
 const summary=(v:unknown):v is Summary=>{const x=record(v);return !!x&&id(x.id)&&x.semesterId===semesterId&&integer(x.number,1,2147483647)&&typeof x.name==='string'&&typeof x.status==='string'&&['GROUPED','LEGACY'].includes(String(x.inputModel));};
 if(!page(b,p,20,summary))throw invalid();return b;
}
function command(c:UpdateCommand):UpdateCommand{
 const r=record(c),s=record(r?.scope);if(!r||!config(r)||!revision(r.catalogRevision)||!s||s.mode!=='groups'||!Array.isArray(s.groups)||s.groups.length<1||s.groups.length>2000)throw new Error('Hãy chọn nhóm và đầy đủ cấu hình trước khi lưu.');
 const groups=s.groups.map(v=>{const g=record(v);if(!g||!id(g.cohortId)||!id(g.internalMajorId)||Object.keys(g).some(k=>!['cohortId','internalMajorId'].includes(k)))throw invalid();return{cohortId:g.cohortId,internalMajorId:g.internalMajorId};});
 if(!unique(groups.map(groupKey)))throw new Error('Phạm vi có nhóm trùng nhau.');return{catalogRevision:r.catalogRevision,scope:{mode:'groups',groups},ruleVersionId:c.ruleVersionId,applyGraduationEligibility:c.applyGraduationEligibility,programTypeFilter:c.programTypeFilter};
}
function matches(r:GroupedRound,c:UpdateCommand){return r.ruleVersionId===c.ruleVersionId&&r.applyGraduationEligibility===c.applyGraduationEligibility&&r.programTypeFilter===c.programTypeFilter&&unique(r.scope.groups.map(groupKey))&&r.scope.groups.length===c.scope.groups.length&&c.scope.groups.every(g=>r.scope.groups.some(x=>groupKey(x)===groupKey(g)));}
export async function createGroupedRound(client:AuthClient,c:CreateCommand,key:string):Promise<RoundView&{replayed:boolean}>{
 if(!id(c.semesterId)||!(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(key)))throw invalid();const payload={semesterId:c.semesterId,...command(c)};
 const r=await client.request(ROUNDS,{method:'POST',headers:{...headers,'Content-Type':'application/json','Idempotency-Key':key},body:JSON.stringify(payload),signal:requestSignal()}),b:unknown=await r.json(),tag=r.headers.get('ETag'),replay=r.headers.get('Idempotency-Replayed');
 if(!(r.status===201&&replay==='false'||r.status===200&&replay==='true')||!grouped(b)||b.semester.id!==c.semesterId||!etag(tag)||r.status===201&&(b.status!=='draft'||!matches(b,payload)))throw invalid();return{round:b,etag:tag,replayed:replay==='true'};
}
export async function updateGroupedRound(client:AuthClient,key:string,c:UpdateCommand,tag:string):Promise<RoundView>{
 if(!id(key)||!etag(tag))throw invalid();const payload=command(c),r=await client.request(ROUNDS+'/'+key,{method:'PUT',headers:{...headers,'Content-Type':'application/json','If-Match':tag},body:JSON.stringify(payload),signal:requestSignal()}),b:unknown=await r.json(),next=r.headers.get('ETag');
 if(r.status!==200||!grouped(b)||b.id!==key||b.status!=='draft'||!matches(b,payload)||!etag(next))throw invalid();return{round:b,etag:next};
}
export async function checkStudentData(client:AuthClient,key:string,tag:string,{page:p=0,notAssessed}:{page?:number;notAssessed?:boolean}={},signal?:AbortSignal):Promise<DataCheck>{
 if(!id(key)||!etag(tag)||notAssessed!==undefined&&typeof notAssessed!=='boolean')throw invalid();const q=queryPage(p,20);if(notAssessed!==undefined)q.set('notAssessed',String(notAssessed));
 const r=await client.request(ROUNDS+'/'+key+'/kiem-tra-du-lieu?'+q,{headers:{...headers,'If-Match':tag},signal:requestSignal(signal)}),b=record(await r.json()),ctx=record(b?.context);
 if(!b||!ctx||!grouped(ctx.round)||ctx.round.id!==key||ctx.roundEtag!==tag||!scope(ctx.scope)||JSON.stringify(ctx.scope)!==JSON.stringify(ctx.round.scope)||!revision(b.sourceRevision)||typeof b.canUseData!=='boolean'
  ||!integer(b.studentCount,0,2147483647)||!integer(b.notAssessedCount,0,b.studentCount)||!integer(b.courseCount,0,2147483647)||!integer(b.errorCount,0,2147483647)||!integer(b.totalElements,0,b.studentCount)||!decimal(b.tuitionTotal)
  ||b.page!==p||b.size!==20||!Array.isArray(b.errors)||b.errors.length!==Math.min(100,b.errorCount)||!b.errors.every(v=>{const e=record(v);return e&&nullableId(e.studentId)&&typeof e.field==='string'&&typeof e.code==='string';})||!Array.isArray(b.students)||b.students.length!==Math.min(20,Math.max(0,b.totalElements-p*20)))throw invalid();
 const rows=b.students as unknown[];if(!rows.every(v=>{const s=record(v);return s&&id(s.studentId)&&['programmeId','cohortId','internalMajorId'].every(k=>nullableId(s[k]))&&['mssv','fullName','notAssessedReason'].every(k=>nullableText(s[k]))&&['academicAverage','conductScore','tuition'].every(k=>decimal(s[k]))&&(s.graduationEligible===null||typeof s.graduationEligible==='boolean')&&integer(s.courseCount,0,2147483647);})||!unique(rows.map(v=>String(record(v)?.studentId))))throw invalid();
 return b as DataCheck;
}
