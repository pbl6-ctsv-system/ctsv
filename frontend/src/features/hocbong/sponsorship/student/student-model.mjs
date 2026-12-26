import {formId} from '../../forms/form-model.mjs';
import {noticeFields,NOTICE_MEDIA} from '../notice-model.mjs';
export {NOTICE_MEDIA,noticeFields};
export const APPLICATION_MEDIA='application/vnd.ctsv.hocbong.sponsored-applications-1+json';
export const APPLICATION_STATUS={DA_NOP:'Đã nộp',DA_RUT:'Đã rút'};
const object=v=>v!==null&&typeof v==='object'&&!Array.isArray(v),stamp=v=>typeof v==='string'&&Number.isFinite(Date.parse(v));
const text=(v,max,empty=false)=>typeof v==='string'&&v.length<=max&&(empty||!!v.trim());
const bad=()=>{throw new Error('Phản hồi hồ sơ Tài trợ không hợp lệ. Hãy đọc lại dữ liệu.');};
const etag=v=>typeof v==='string'&&/^"hbttapp_[A-Za-z0-9_-]{11}"$/.test(v);
const hash=v=>typeof v==='string'&&/^[a-f0-9]{64}$/.test(v);
export function parseEvidence(v){if(!object(v)||!formId(v.id)||!text(v.fileName,512)||v.contentType!=='application/pdf'||!/^\d+$/.test(v.size)||BigInt(v.size)<1n||BigInt(v.size)>10000000n||!hash(v.sha256)||v.state!=='ready')bad();return v;}
export function parsePublicNotice(v,detail=false){
 if(!object(v)||!formId(v.id)||!text(v.title,200)||!text(v.content,20000)||!text(v.conditions,10000)||!text(v.sponsorName,200)||!text(v.academicYear,9)||!formId(v.formId)||!stamp(v.opensAt)||!stamp(v.closesAt)||typeof v.accepting!=='boolean'||typeof v.awardAmount!=='string'||!v.awardAmount.match(/^[1-9][0-9]{0,14}$/))bad();
 if(detail){noticeFields(v.form);if(v.form.id!==v.formId)bad();}return v;
}
export function parseApplicationItem(v){if(!object(v)||!formId(v.id)||!formId(v.noticeId)||!text(v.title,200)||!Object.hasOwn(APPLICATION_STATUS,v.status)||!stamp(v.submittedAt)||v.withdrawnAt!==null&&!stamp(v.withdrawnAt)||!etag(v.etag))bad();if(v.status==='DA_RUT'&&v.withdrawnAt===null)bad();return v;}
export function parseApplication(v,header){
 parseApplicationItem(v);if(header!==undefined&&header!==v.etag||!formId(v.studentId)||!formId(v.formId)||!object(v.answers)||!object(v.profile)||v.profile.studentId!==v.studentId||!text(v.profile.mssv,64)||!object(v.basis)||!Array.isArray(v.files)||v.files.length>250||typeof v.canWithdraw!=='boolean'||v.reason!==null&&!text(v.reason,2000))bad();
 noticeFields(v.form);if(v.form.id!==v.formId)bad();const ids=new Set();for(const link of v.files){if(!text(link.fieldCode,64))bad();parseEvidence(link.file);if(ids.has(link.file.id))bad();ids.add(link.file.id);}return v;
}
const canonical=v=>Array.isArray(v)?v.map(canonical):object(v)?Object.fromEntries(Object.keys(v).sort().map(k=>[k,canonical(v[k])])):v;
export function validateCommandResult(detail,p){
 parseApplication(detail);
 if(p.operation==='submit'){
  const actual=detail.files.map(l=>({fieldCode:l.fieldCode,fileId:l.file.id,sha256:l.file.sha256})).sort((a,b)=>a.fileId.localeCompare(b.fileId));
  const expected=[...p.body.files].sort((a,b)=>a.fileId.localeCompare(b.fileId));
  if(detail.noticeId!==p.targetId||detail.formId!==p.body.formId||JSON.stringify(canonical(detail.answers))!==JSON.stringify(canonical(p.body.answers))||JSON.stringify(canonical(actual))!==JSON.stringify(canonical(expected)))bad();
 }else if(p.operation==='withdraw'&&(detail.id!==p.targetId||detail.status!=='DA_RUT'||detail.reason!==p.body.reason))bad();return detail;
}
export function parseStudentPage(v,section,page){if(!object(v)||!Array.isArray(v.items)||v.page!==page||!Number.isInteger(v.size)||v.size<1||v.size>50||!Number.isSafeInteger(v.totalElements)||v.totalElements<0||v.items.length>v.size)bad();const ids=new Set();for(const row of v.items){section==='notices'?parsePublicNotice(row):parseApplicationItem(row);if(ids.has(row.id))bad();ids.add(row.id);}return v;}
export async function fileHash(file){const buffer=await file.arrayBuffer();return Array.from(new Uint8Array(await crypto.subtle.digest('SHA-256',buffer)),b=>b.toString(16).padStart(2,'0')).join('');}
export function checkFile(file){if(!file||file.type!=='application/pdf'||!file.name.toLowerCase().endsWith('.pdf')||file.size<1||file.size>10000000)throw new Error('Chọn PDF không rỗng, tối đa 10.000.000 byte/tệp.');}
export function answersFor(fields,values,uploaded){
 const result={...values},issues=[];
 for(const f of fields){if(f.type==='FILE')result[f.code]=uploaded.filter(l=>l.fieldCode===f.code).map(l=>l.file.id);const v=result[f.code];if(f.required&&(v===undefined||v===null||typeof v==='string'&&!v.trim()||Array.isArray(v)&&!v.length||f.type==='CHECKBOX'&&v!==true))issues.push({field:f.code,code:'REQUIRED',message:`Cần nhập ${f.label}.`});if(f.type==='FILE'&&result[f.code].length>Number(f.rules.maxFiles??1))issues.push({field:f.code,code:'LENGTH',message:`Quá số tệp cho ${f.label}.`});}
 return {answers:result,issues};
}
const key=owner=>'ctsv.hocbong.applications.pending.1:'+owner;
const draftKey=owner=>'ctsv.hocbong.applications.draft.1:'+owner;
const uuid=/^[a-f0-9]{8}-[a-f0-9]{4}-4[a-f0-9]{3}-[89ab][a-f0-9]{3}-[a-f0-9]{12}$/;
function draft(v){if(!object(v)||!formId(v.noticeId)||!formId(v.formId)||!object(v.values)||!Array.isArray(v.uploaded)||v.uploaded.length>250)bad();for(const l of v.uploaded){if(!text(l.fieldCode,64))bad();parseEvidence(l.file);}return v;}
function pending(v,owner){if(!object(v)||!owner||v.owner!==owner||!uuid.test(v.key)||!formId(v.targetId)||!['submit','withdraw','upload'].includes(v.operation)||!object(v.body))bad();if(v.operation==='withdraw'){if(!etag(v.etag)||!text(v.body.reason,2000))bad();}else if(v.etag!==null)bad();if(v.operation==='submit'&&(!formId(v.body.formId)||!object(v.body.answers)||!Array.isArray(v.body.files)))bad();if(v.operation==='upload'){if(!text(v.fieldCode,64)||!object(v.fileMeta)||!hash(v.fileMeta.sha256)||!text(v.fileMeta.name,512)||!Number.isInteger(v.fileMeta.size)||v.fileMeta.size<1||v.fileMeta.size>10000000)bad();draft(v.draft);}return v;}
function write(storage,k,value){const raw=JSON.stringify(value);storage.setItem(k,raw);if(storage.getItem(k)!==raw)throw new Error('Không lưu được thông tin phục hồi. Chưa gửi thao tác.');}
export function readPending(storage,owner){const raw=storage.getItem(key(owner));return raw===null?null:pending(JSON.parse(raw),owner);}
export function storePending(storage,owner,v){try{write(storage,key(owner),pending(v,owner));}catch{throw new Error('Không lưu được thông tin phục hồi. Chưa gửi thao tác.');}}
export function clearPending(storage,owner){storage.removeItem(key(owner));if(storage.getItem(key(owner))!==null)throw new Error('Chưa xóa được thông tin phục hồi.');}
export function readDraft(storage,owner){const raw=storage.getItem(draftKey(owner));return raw===null?null:draft(JSON.parse(raw));}
export function storeDraft(storage,owner,v){write(storage,draftKey(owner),draft(v));}
export function clearDraft(storage,owner){storage.removeItem(draftKey(owner));if(storage.getItem(draftKey(owner))!==null)throw new Error('Chưa xóa được bản nhập.');}
export function studentError(e){return {SUPPLEMENT_PENDING:'Hồ sơ đang có yêu cầu chưa trả lời còn hạn. Chờ sinh viên bổ sung hoặc hết hạn để tạo yêu cầu mới.',SUPPLEMENT_EXPIRED:'Đã hết hạn bổ sung. Liên hệ Chuyên viên và đọc lại hồ sơ.',SUPPLEMENT_CLOSED:'Yêu cầu đã được trả lời hoặc thay thế. Đọc lại hồ sơ.',STORAGE_UNAVAILABLE:'Kho tệp chưa sẵn sàng. Hãy đối chiếu thao tác tải trước khi thử lại.',KEY_REUSED:'Mã thao tác đã gắn nội dung khác. Giữ thông tin phục hồi và đối chiếu biên nhận trước khi tiếp tục.',APPLICATION_EXISTS:'Bạn đã có hồ sơ của thông báo này. Mở Hồ sơ của tôi để xem.',APPLICATION_STATE_CONFLICT:'Hồ sơ đã chuyển trạng thái. Hãy đọc lại.',WITHDRAWAL_LOCKED:'Danh sách đã được Chuyên viên khóa trước Hội đồng. Không thể rút hồ sơ.',NOTICE_NOT_ACCEPTING:'Thông báo hiện không nhận hồ sơ. Kiểm tra mốc mở và hạn nộp.',FORM_CHANGED:'Phiên biểu mẫu đã thay đổi. Đọc lại thông báo trước khi nộp.',VERSION_CONFLICT:'Hồ sơ đã thay đổi. Đọc lại trước khi thao tác tiếp.',PRECONDITION_REQUIRED:'Cần đọc lại hồ sơ trước khi rút.',FILE_ALREADY_BOUND:'Tệp đã gắn hồ sơ khác. Chọn tệp mới.',FILE_UPLOAD_PENDING:'Chưa xác định được kết quả tải tệp. Đối chiếu trước khi gửi lại.',STUDENT_PROFILE_UNAVAILABLE:'Hồ sơ sinh viên nguồn chưa sẵn sàng. Cần kiểm tra thông tin tại nguồn.',VALIDATION_ERROR:'Câu trả lời hoặc tệp chưa hợp lệ. Kiểm tra các trường bắt buộc và giới hạn của biểu mẫu.',DEPENDENCY_UNAVAILABLE:'Dịch vụ tạm chưa sẵn sàng. Vui lòng thử lại sau.',NOT_FOUND:'Không tìm thấy dữ liệu được phép xem.',APPLICATION_INTEGRITY_FAILED:'Căn cứ hồ sơ không còn khớp. Hãy đọc lại dữ liệu.'}[e?.code]??e?.message??'Chưa hoàn tất thao tác.';}
