import {formId,parseFields} from '../forms/form-model.mjs';
export const NOTICE_MEDIA='application/vnd.ctsv.hocbong.sponsored-notices-1+json';
export const NOTICE_STATUS={NHAP:'Nháp',DANG_HIEN:'Đang hiển thị',DA_AN:'Đã ẩn'};
const obj=v=>v!==null&&typeof v==='object'&&!Array.isArray(v);
const text=(v,max,empty=false)=>typeof v==='string'&&v.length<=max&&(empty||!!v.trim());
const tag=v=>typeof v==='string'&&/^"hbtt_[A-Za-z0-9_-]{11}"$/.test(v);
const stamp=v=>typeof v==='string'&&Number.isFinite(Date.parse(v));
const money=v=>typeof v==='string'&&/^(0|[1-9][0-9]{0,14})$/.test(v);
const bad=()=>{throw new Error('Phản hồi nhà tài trợ/thông báo không hợp lệ. Vui lòng tải lại.');};
export function parseSponsor(v,header){
 if(!obj(v)||!formId(v.id)||!text(v.name,200)||!text(v.contact,2000,true)||typeof v.active!=='boolean'||!stamp(v.updatedAt)||!tag(v.etag)||header!==undefined&&header!==v.etag)bad();return v;
}
function noticeItem(v){if(!obj(v)||!formId(v.id)||!text(v.title,200)||!text(v.sponsorName,200)||!Object.hasOwn(NOTICE_STATUS,v.status)||!money(v.awardAmount)||v.awardAmount==='0'||!/^20\d{2}-20\d{2}$/.test(v.academicYear)||!stamp(v.opensAt)||!stamp(v.closesAt)||typeof v.accepting!=='boolean'||!tag(v.etag))bad();return v;}
export function noticeFields(form){
 if(!obj(form)||!formId(form.id)||form.kind!=='TAI_TRO_HO_SO'||!text(form.name,200)||!Number.isInteger(form.version)||form.version<1)bad();
 let d,r;try{d=JSON.parse(form.definitionJson);r=JSON.parse(form.rulesJson);}catch{bad();}
 if(!obj(d)||d.schemaVersion!==1||!Array.isArray(d.fields)||!obj(r)||r.schemaVersion!==1||!obj(r.fields)||d.fields.length!==Object.keys(r.fields).length)bad();
 return parseFields(d.fields.map(f=>({...f,rules:r.fields[f.code]})));
}
export function parseNotice(v,header){
 noticeItem(v);if(!text(v.content,20000)||!text(v.conditions,10000)||!formId(v.sponsorId)||!formId(v.formId)||!money(v.annualThreshold)||!stamp(v.updatedAt)||v.usedAt!==null&&!stamp(v.usedAt)||v.publishedAt!==null&&!stamp(v.publishedAt)||header!==undefined&&header!==v.etag)bad();
 noticeFields(v.form);if(v.form.id!==v.formId)bad();return v;
}
export function parseNoticePage(v,resource,page){
 if(!obj(v)||!Array.isArray(v.items)||v.page!==page||!Number.isSafeInteger(v.size)||v.size<1||v.size>50||!Number.isSafeInteger(v.totalElements)||v.totalElements<0||v.items.length>v.size)bad();
 const ids=new Set();for(const row of v.items){if(resource==='sponsor')parseSponsor(row);else{noticeItem(row);if(typeof row.locked!=='boolean')bad();}if(ids.has(row.id))bad();ids.add(row.id);}return v;
}
export function parseReceipt(v,expected,header){
 if(!obj(v)||!['sponsor','notice'].includes(v.resource)||!['create','update','publish','hide'].includes(v.operation)||v.operation==='create'&&v.targetId!==null||v.operation!=='create'&&!formId(v.targetId))bad();
 if(expected&&(v.resource!==expected.resource||v.operation!==expected.operation||v.targetId!==expected.targetId))bad();
 if(v.resource==='sponsor'){if(!['create','update'].includes(v.operation)||v.notice!==null)bad();parseSponsor(v.sponsor,header);}else{if(v.sponsor!==null)bad();parseNotice(v.notice,header);}
 if(v.operation!=='create'&&(v.sponsor??v.notice).id!==v.targetId)bad();return v;
}
export function toLocalInput(value){const d=new Date(value);return new Date(d.getTime()-d.getTimezoneOffset()*60000).toISOString().slice(0,16);}
export function noticeBody(v){
 for(const key of ['title','content','conditions','sponsorId','formId','academicYear','awardAmount','annualThreshold','opensAt','closesAt'])if(typeof v[key]!=='string')throw new Error('Cần nhập đủ thông tin thông báo.');
 if(!v.title.trim()||v.title.trim().length>200||!v.content.trim()||v.content.length>20000||!v.conditions.trim()||v.conditions.length>10000||!formId(v.sponsorId)||!formId(v.formId))throw new Error('Nhập tên, nội dung, điều kiện; chọn nhà tài trợ và phiên biểu mẫu đã phát hành.');
 if(!/^20\d{2}-20\d{2}$/.test(v.academicYear)||Number(v.academicYear.slice(5))!==Number(v.academicYear.slice(0,4))+1)throw new Error('Năm học có dạng 2025-2026, gồm hai năm liên tiếp.');
 if(!money(v.awardAmount)||v.awardAmount==='0'||!money(v.annualThreshold))throw new Error('Nhập tiền VND nguyên: giá trị học bổng lớn hơn 0, ngưỡng từ 0, tối đa 15 chữ số.');
 const open=new Date(v.opensAt),close=new Date(v.closesAt);if(!Number.isFinite(+open)||!Number.isFinite(+close)||+open>=+close||open.getFullYear()<2000||close.getFullYear()>2199)throw new Error('Mốc mở nhận phải trước hạn nộp.');
 return {title:v.title.trim(),content:v.content.trim(),conditions:v.conditions.trim(),sponsorId:v.sponsorId,formId:v.formId,academicYear:v.academicYear,awardAmount:v.awardAmount,annualThreshold:v.annualThreshold,opensAt:open.toISOString(),closesAt:close.toISOString()};
}
const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
function checkPending(v,owner){
 if(!obj(v)||v.owner!==owner||typeof owner!=='string'||!owner||!UUID.test(v.key)||!['sponsor','notice'].includes(v.resource)||!['create','update','publish','hide'].includes(v.operation)||!obj(v.body)||v.operation==='create'&&(v.targetId!==null||v.etag!==null)||v.operation!=='create'&&(!formId(v.targetId)||!tag(v.etag)))bad();
 if(v.resource==='sponsor'){
  if(!['create','update'].includes(v.operation)||Object.keys(v.body).sort().join()!=='active,contact,name'||!text(v.body.name,200)||!text(v.body.contact,2000,true)||typeof v.body.active!=='boolean')bad();
 }else if(['publish','hide'].includes(v.operation)){if(Object.keys(v.body).length)bad();}
 else{if(Object.keys(v.body).sort().join()!=='academicYear,annualThreshold,awardAmount,closesAt,conditions,content,formId,opensAt,sponsorId,title')bad();noticeBody(v.body);}
 if(Object.keys(v).sort().join()!=='body,etag,key,operation,owner,resource,targetId')bad();return v;
}
export const noticePendingKey=owner=>'ctsv.hocbong.notices.pending.1:'+owner;
export function loadNoticePending(storage,owner){const value=storage.getItem(noticePendingKey(owner));return value===null?null:checkPending(JSON.parse(value),owner);}
export function saveNoticePending(storage,owner,value){try{checkPending(value,owner);const raw=JSON.stringify(value);storage.setItem(noticePendingKey(owner),raw);if(storage.getItem(noticePendingKey(owner))!==raw)throw new Error();}catch{throw new Error('Không lưu được thông tin phục hồi trong phiên. Chưa gửi thao tác.');}}
export function clearNoticePending(storage,owner){storage.removeItem(noticePendingKey(owner));if(storage.getItem(noticePendingKey(owner))!==null)throw new Error('Chưa xóa được thông tin phục hồi.');}
export function noticeError(e){return {NOTICE_IN_USE:'Thông báo đã nhận hồ sơ. Nội dung, mốc, giá trị và phiên biểu mẫu đã được khóa; vẫn có thể đăng hoặc ẩn.',NOTICE_STATE_CONFLICT:'Trạng thái thông báo đã thay đổi. Hãy đọc lại.',NOTICE_DEADLINE_PASSED:'Hạn nhận hồ sơ đã qua. Chưa thể đăng thông báo.',SPONSOR_INACTIVE:'Nhà tài trợ đã ngừng sử dụng. Chọn nhà tài trợ đang sử dụng.',FORM_NOT_PUBLISHED:'Cần chọn phiên biểu mẫu hồ sơ Tài trợ đã phát hành.',VERSION_CONFLICT:'Dữ liệu đã thay đổi. Đọc lại trước khi lưu tiếp.',PRECONDITION_REQUIRED:'Cần đọc lại dữ liệu trước khi lưu.',KEY_REUSED:'Mã thao tác không khớp. Cần đối chiếu kết quả đã gửi.',DEPENDENCY_UNAVAILABLE:'Chưa đọc được dữ liệu. Vui lòng thử lại sau.',VALIDATION_ERROR:'Thông tin chưa hợp lệ. Kiểm tra các trường vừa nhập.',NOTICE_INTEGRITY_FAILED:'Căn cứ thông báo không còn khớp. Hãy tải lại và kiểm tra.'}[e?.code]??e?.message??'Chưa hoàn tất thao tác.';}
