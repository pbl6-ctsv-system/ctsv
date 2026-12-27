import type {AuthClient} from '../../../../shared/types/api';
import {invalid,record,id} from '../../api/validation.mjs';
export const COUNCIL_MEDIA='application/vnd.ctsv.hocbong.sponsored-council-1+json';
const base='/api/ctsv/hoc-bong/quan-ly/tai-tro/hoi-dong';
export type CouncilRow={applicationId:string;studentId:string;studentCode:string;fullName:string|null;className:string|null;facultyName:string|null;submissionId:string;candidateId:string|null;provisional:string|null;waitingCouncil:boolean;frozenAmount:string;ready:boolean;decision:'CAP'|'KHONG_CAP';amount:string;reason:string|null};
export type Revision={id:string;number:number;createdAt:string;confirmedAt:string|null;count:number;datasetHash:string};
export type CouncilView={noticeId:string;title:string;academicYear:string;etag:string;withdrawalLocked:boolean;canFreeze:boolean;canSave:boolean;canConfirm:boolean;canExport:boolean;current:Revision|null;history:Revision[];rows:CouncilRow[]};
export type CouncilIntent={key:string;noticeId:string;operation:'chot-danh-sach'|'luu'|'xac-nhan';etag:string;rows?:Decision[]};
export type Decision=Pick<CouncilRow,'applicationId'|'decision'|'reason'>;
const root=(notice:string)=>{if(!id(notice))throw invalid();return base+'/'+notice;};
const revision=(r:unknown):r is Revision=>{const x=record(r);return !!x&&id(x.id)&&typeof x.number==='number'&&Number.isSafeInteger(x.number)&&x.number>0&&typeof x.count==='number'&&Number.isSafeInteger(x.count)&&x.count>=0&&typeof x.datasetHash==='string'&&/^[a-f0-9]{64}$/.test(x.datasetHash)&&typeof x.createdAt==='string'&&Number.isFinite(Date.parse(x.createdAt))&&(x.confirmedAt===null||typeof x.confirmedAt==='string'&&Number.isFinite(Date.parse(x.confirmedAt)));};
export type CouncilSummary=Pick<CouncilView,'noticeId'|'title'|'academicYear'|'current'|'canExport'>;
export async function readCouncilSummary(client:AuthClient,notice:string,signal:AbortSignal):Promise<CouncilSummary>{
 const r=await client.request(root(notice)+'/tong-quan',{headers:{Accept:COUNCIL_MEDIA},signal});
 const v=record(await r.json());
 if(!v||v.noticeId!==notice||typeof v.title!=='string'||typeof v.academicYear!=='string'||typeof v.canExport!=='boolean'||
    !(v.current===null||revision(v.current))||'rows' in v)throw invalid();
 return v as CouncilSummary;
}
function parseView(r:Response,notice:string,raw:unknown,total?:number){const v=record(raw);if(!v||v.noticeId!==notice||v.etag!==r.headers.get('ETag')||typeof v.etag!=='string'||!/^"hbtt-council-[A-Za-z0-9_-]{43}"$/.test(v.etag)||typeof v.title!=='string'||typeof v.academicYear!=='string'||!['withdrawalLocked','canFreeze','canSave','canConfirm','canExport'].every(k=>typeof v[k]==='boolean')||!Array.isArray(v.rows)||!Array.isArray(v.history))throw invalid();
 if(v.rows.some(r=>!record(r)||!id(r.applicationId)||!id(r.studentId)||!id(r.submissionId)||!(r.candidateId===null||id(r.candidateId))||!['CAP','KHONG_CAP'].includes(r.decision)||typeof r.frozenAmount!=='string'||!/^\d{1,19}$/.test(r.frozenAmount)||typeof r.amount!=='string'||!/^\d{1,19}$/.test(r.amount)||typeof r.ready!=='boolean'||typeof r.waitingCouncil!=='boolean'||typeof r.studentCode!=='string'||![r.fullName,r.className,r.facultyName,r.reason].every(t=>t===null||typeof t==='string'))||new Set(v.rows.map(r=>r.applicationId)).size!==v.rows.length)throw invalid();
 if(!v.history.every(revision)||!(v.current===null||revision(v.current))||v.current!==null&&(v.current.id!==v.history[0]?.id||v.current.count!==(total??v.rows.length)))throw invalid();return v as CouncilView;
}
async function view(r:Response,notice:string){return parseView(r,notice,await r.json());}
export type CouncilPage={view:CouncilView;total:number;matched:number;granted:number;totalAmount:string;page:number;size:number};
type Query={page:number;q:string;decision:string;provisional:string;beforeMeeting:boolean;order:{key:string;direction:string}|null};
export async function readCouncilPage(client:AuthClient,notice:string,query:Query,signal?:AbortSignal):Promise<CouncilPage>{
 const params=new URLSearchParams({page:String(query.page),size:'20',beforeMeeting:String(query.beforeMeeting)});
 if(query.q.trim())params.set('q',query.q.trim());
 if(query.decision&&!query.beforeMeeting)params.set('decision',query.decision);
 if(query.provisional)params.set('provisional',query.provisional);
 if(query.order){params.set('sort',query.order.key);params.set('direction',query.order.direction);}
 const r=await client.request(root(notice)+'/trang?'+params,{headers:{Accept:COUNCIL_MEDIA},signal});
 const p=record(await r.json());
 const count=(n:unknown):n is number=>typeof n==='number'&&Number.isSafeInteger(n)&&n>=0;
 if(!p||p.page!==query.page||p.size!==20||!count(p.total)||!count(p.matched)||!count(p.granted)||p.matched>p.total||p.granted>p.total||
    typeof p.totalAmount!=='string'||!/^\d{1,38}$/.test(p.totalAmount))throw invalid();
 const parsed=parseView(r,notice,p.view,p.total);
 if(parsed.rows.length!==Math.min(20,Math.max(0,p.matched-query.page*20)))throw invalid();
 return {view:parsed,matched:p.matched,granted:p.granted,total:p.total,totalAmount:p.totalAmount,page:query.page,size:20};
}
export function mergeDecisions(full:CouncilView,etag:string,changes:ReadonlyMap<string,Decision>):Decision[]{
 if(full.etag!==etag)throw new Error('Phiên Hội đồng đã thay đổi. Hãy tải lại trước khi chỉnh sửa.');
 let found=0;
 const result=full.rows.map(({applicationId,decision,reason})=>{
  const edited=changes.get(applicationId);
  if(!edited)return {applicationId,decision,reason};
  if(edited.applicationId!==applicationId)throw invalid();
  found++;
  return {applicationId,decision:edited.decision,reason:edited.reason};
 });
 if(found!==changes.size)throw invalid();
 return result;
}
export async function readCouncil(client:AuthClient,notice:string,signal?:AbortSignal){return view(await client.request(root(notice),{headers:{Accept:COUNCIL_MEDIA},signal}),notice);}
export function councilIntent(v:unknown,notice:string):CouncilIntent{const x=record(v);if(!x||x.noticeId!==notice||!id(x.noticeId)||typeof x.key!=='string'||!/^[-0-9a-f]{36}$/i.test(x.key)||typeof x.etag!=='string'||!/^"hbtt-council-[A-Za-z0-9_-]{43}"$/.test(x.etag)||!['chot-danh-sach','luu','xac-nhan'].includes(String(x.operation))||Object.keys(x).some(k=>!['key','noticeId','operation','etag','rows'].includes(k)))throw invalid();if(x.operation==='luu'){if(!Array.isArray(x.rows)||!x.rows.length||x.rows.length>10000||x.rows.some(r=>!record(r)||!id(r.applicationId)||!['CAP','KHONG_CAP'].includes(r.decision)||!(r.reason===null||typeof r.reason==='string'&&r.reason.length<=2000)||Object.keys(r).some(k=>!['applicationId','decision','reason'].includes(k)))||new Set(x.rows.map(r=>r.applicationId)).size!==x.rows.length)throw invalid();}else if(x.rows!==undefined)throw invalid();return x as CouncilIntent;}
export async function writeCouncil(client:AuthClient,v:CouncilIntent,rows?:Decision[]){if(!['chot-danh-sach','luu','xac-nhan'].includes(v.operation))throw invalid();return view(await client.request(root(v.noticeId)+'/'+v.operation,{method:'POST',headers:{Accept:COUNCIL_MEDIA,'Content-Type':'application/json','If-Match':v.etag,'Idempotency-Key':v.key},body:JSON.stringify(v.operation==='luu'?{rows:v.rows??rows}: {})}),v.noticeId);}
export async function lookupCouncil(client:AuthClient,v:CouncilIntent){try{const r=await client.request(base+'/lenh/'+v.key,{headers:{Accept:COUNCIL_MEDIA}});const receipt=record(await r.json());if(!receipt||receipt.noticeId!==v.noticeId||!id(receipt.revisionId)||!['freeze','save','confirm'].includes(String(receipt.operation)))throw invalid();return readCouncil(client,v.noticeId);}catch(e){if(e&&typeof e==='object'&&'status'in e&&e.status===404)return null;throw e;}}
export async function exportCouncil(client:AuthClient,notice:string){const r=await client.request(root(notice)+'/excel',{headers:{Accept:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'}});const blob=await r.blob();const url=URL.createObjectURL(blob);try{const a=document.createElement('a');a.href=url;a.download='HBTT_'+notice+'.xlsx';a.click();}finally{setTimeout(()=>URL.revokeObjectURL(url),1000);}}
export async function exportBeforeMeeting(client:AuthClient,notice:string,etag:string){const r=await client.request(root(notice)+'/excel-truoc-hoi-dong',{headers:{Accept:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet','If-Match':etag}});const url=URL.createObjectURL(await r.blob());try{const a=document.createElement('a');a.href=url;a.download='HBTT_'+notice+'_TruocHoiDong.xlsx';a.click();}finally{setTimeout(()=>URL.revokeObjectURL(url),1000);}}
