import {formId} from '../../forms/form-model.mjs';
import {parseApplication,parseApplicationItem,parseEvidence,noticeFields} from '../student/student-model.mjs';
export const SUPPLEMENT_MEDIA='application/vnd.ctsv.hocbong.sponsored-supplements-1+json';
export const REQUEST_STATUS={CHO_BO_SUNG:'Chờ bổ sung',DA_BO_SUNG:'Đã bổ sung',HET_HAN:'Hết hạn'};
const object=v=>v!==null&&typeof v==='object'&&!Array.isArray(v),stamp=v=>typeof v==='string'&&Number.isFinite(Date.parse(v));
const bad=()=>{throw new Error('Phản hồi bổ sung hồ sơ không hợp lệ. Hãy đọc lại dữ liệu.');};
const text=(v,max)=>typeof v==='string'&&!!v.trim()&&v.length<=max;
const canonical=v=>Array.isArray(v)?v.map(canonical):object(v)?Object.fromEntries(Object.keys(v).sort().map(k=>[k,canonical(v[k])])):v;
export function parseWorkspace(v,id,header){
 if(!object(v))bad();parseApplication(v.application,header);if(v.application.id!==id||!Array.isArray(v.requests)||!Array.isArray(v.submissions)||!v.submissions.length||typeof v.canRequest!=='boolean')bad();
 const seen=new Set(),subs=new Map();let previous=Infinity;
 for(const s of v.submissions){if(!formId(s.id)||!Number.isSafeInteger(s.number)||s.number<1||s.number>=previous||s.requestId!==null&&!formId(s.requestId)||!stamp(s.submittedAt)||seen.has(s.id)||subs.has(s.number))bad();previous=s.number;seen.add(s.id);subs.set(s.number,s);}
 if(v.submissions.at(-1).number!==1||v.submissions.length!==v.submissions[0].number)bad();
 const requests=new Set();for(const r of v.requests){if(!formId(r.id)||requests.has(r.id)||!seen.has(r.baseSubmissionId)||!text(r.content,2000)||!stamp(r.deadline)||!stamp(r.requestedAt)||Date.parse(r.deadline)<=Date.parse(r.requestedAt)||!Object.hasOwn(REQUEST_STATUS,r.status)||typeof r.canRespond!=='boolean'||r.respondedAt!==null&&!stamp(r.respondedAt))bad();if(r.status==='DA_BO_SUNG'&&(r.respondedAt===null||!v.submissions.some(s=>s.requestId===r.id)))bad();if(r.canRespond&&(r.status!=='CHO_BO_SUNG'||v.application.status!=='DA_NOP'))bad();requests.add(r.id);}
 for(const s of v.submissions)if(s.number===1?s.requestId!==null:!requests.has(s.requestId))bad();return v;
}
export function parseSnapshot(v,summary,workspace){
 if(!object(v)||v.id!==summary.id||v.number!==summary.number||v.requestId!==summary.requestId||v.submittedAt!==summary.submittedAt||!object(v.answers)||!object(v.profile)||v.profile.studentId!==workspace.application.studentId||!object(v.basis)||!Array.isArray(v.files))bad();
 noticeFields(v.form);if(v.form.id!==workspace.application.formId)bad();for(const l of v.files){if(!text(l.fieldCode,64))bad();parseEvidence(l.file);}return v;
}
export function parseManagedPage(v,page){if(!object(v)||!Array.isArray(v.items)||v.page!==page||!Number.isInteger(v.size)||v.size<1||v.size>50||!Number.isSafeInteger(v.totalElements)||v.totalElements<0||v.items.length>v.size)bad();const ids=new Set();for(const r of v.items){parseApplicationItem(r.application);if(ids.has(r.application.id)||!object(r.profile)||!text(r.profile.mssv,64))bad();ids.add(r.application.id);}return v;}
export function validateResult(workspace,p){
 parseWorkspace(workspace,p.targetId);
 if(workspace.application.etag===p.etag)bad();
 if(p.operation==='request'){if(!workspace.requests.some(r=>r.content===p.body.content&&Date.parse(r.deadline)===Date.parse(p.body.deadline)))bad();}
 else if(p.operation==='supplement'){
  if(workspace.submissions[0].requestId!==p.requestId||!workspace.requests.some(r=>r.id===p.requestId&&r.status==='DA_BO_SUNG')||workspace.application.formId!==p.body.formId||JSON.stringify(canonical(workspace.application.answers))!==JSON.stringify(canonical(p.body.answers)))bad();
  const actual=workspace.application.files.map(l=>({fieldCode:l.fieldCode,fileId:l.file.id,sha256:l.file.sha256})).sort((a,b)=>a.fileId.localeCompare(b.fileId));
  if(JSON.stringify(canonical(actual))!==JSON.stringify(canonical([...p.body.files].sort((a,b)=>a.fileId.localeCompare(b.fileId)))))bad();
 }return workspace;
}
const key=(owner,id)=>'ctsv.hocbong.supplements.pending.1:'+owner+':'+id;
export function parsePending(v,owner,id){
 if(!object(v)||v.owner!==owner||!owner||v.targetId!==id||!formId(id)||!text(v.key,36)||!v.key.match(/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/)||!['request','supplement','upload'].includes(v.operation)||!/^"hbttapp_[\w-]{11}"$/.test(v.etag)||!object(v.body))bad();
 if(v.operation==='request'&&(!text(v.body.content,2000)||!stamp(v.body.deadline)))bad();
 if(v.operation==='supplement'&&(!formId(v.requestId)||!formId(v.body.formId)||!object(v.body.answers)||!Array.isArray(v.body.files)))bad();
 if(v.operation==='upload'&&(!formId(v.requestId)||!object(v.draft)||!text(v.fieldCode,64)||!object(v.fileMeta)||!text(v.fileMeta.name,512)||!Number.isInteger(v.fileMeta.size)||v.fileMeta.size<1||v.fileMeta.size>10000000||typeof v.fileMeta.sha256!=='string'||!v.fileMeta.sha256.match(/^[0-9a-f]{64}$/)))bad();
 if(v.draft){if(!object(v.draft.values)||!Array.isArray(v.draft.uploaded))bad();for(const l of v.draft.uploaded){if(!text(l.fieldCode,64))bad();parseEvidence(l.file);}}return v;
}
export function readPending(storage,owner,id){const raw=storage.getItem(key(owner,id));return raw===null?null:parsePending(JSON.parse(raw),owner,id);}
export function storePending(storage,v){parsePending(v,v.owner,v.targetId);const raw=JSON.stringify(v),k=key(v.owner,v.targetId);storage.setItem(k,raw);if(storage.getItem(k)!==raw)throw new Error('Không lưu được thông tin phục hồi. Chưa gửi thao tác.');}
export function clearPending(storage,owner,id){const k=key(owner,id);storage.removeItem(k);if(storage.getItem(k)!==null)throw new Error('Chưa xóa được thông tin phục hồi.');}

export function parseScholarshipPage(v,page){
 if(!object(v)||!Array.isArray(v.items)||v.page!==page||!Number.isInteger(v.size)||v.size<1||v.size>50||!Number.isSafeInteger(v.totalElements)||v.totalElements<v.items.length||v.items.length>v.size)bad();
 const ids=new Set();for(const r of v.items){if(!object(r)||!formId(r.id)||ids.has(r.id)||!text(r.title,200)||typeof r.academicYear!=='string'||!/^\d{4}-\d{4}$/.test(r.academicYear))bad();ids.add(r.id);}return v;
}
