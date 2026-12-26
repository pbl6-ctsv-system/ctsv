export const FORM_MEDIA='application/vnd.ctsv.hocbong.forms-1+json';
export const FORM_KINDS={TAI_TRO_HO_SO:'Hồ sơ Tài trợ',DU_HOC_THONG_BAO:'Thông báo Du học'};
export const FORM_PERMISSIONS={TAI_TRO_HO_SO:'hocbong.taitro.notice.manage',DU_HOC_THONG_BAO:'hocbong.duhoc.notice.manage'};
export const FIELD_TYPES={TEXT:'Văn bản ngắn',TEXTAREA:'Văn bản dài',NUMBER:'Số',DATE:'Ngày',URL:'Đường dẫn',SELECT:'Chọn một',MULTISELECT:'Chọn nhiều',CHECKBOX:'Ô xác nhận',FILE:'Tệp PDF'};
const object=v=>!!v&&typeof v==='object'&&!Array.isArray(v);
const bad=()=>{throw new Error('Dữ liệu biểu mẫu chưa hợp lệ. Kiểm tra tên, mã trường, lựa chọn và giới hạn.');};
const text=(v,max,empty=false)=>typeof v==='string'&&v.length<=max&&!v.includes('\0')&&(empty||!!v.trim());
export const formId=v=>typeof v==='string'&&/^[1-9][0-9]{0,18}$/.test(v)&&BigInt(v)<=9223372036854775807n;
const code=v=>typeof v==='string'&&/^[a-z][a-z0-9_]{0,63}$/.test(v);
const tag=v=>typeof v==='string'&&/^"hbform_[A-Za-z0-9_-]{11}"$/.test(v);
const integer=(v,min,max)=>Number.isSafeInteger(v)&&v>=min&&v<=max;
const exact=(v,keys)=>object(v)&&Object.keys(v).every(k=>keys.includes(k));
export function parseFields(input){
 if(!Array.isArray(input)||input.length<1||input.length>50)bad();
 const codes=new Set();
 return input.map(f=>{
  if(!exact(f,['code','label','type','required','help','options','rules'])||!code(f.code)||codes.has(f.code)||!text(f.label,120)||!Object.hasOwn(FIELD_TYPES,f.type)||typeof f.required!=='boolean'||!text(f.help??'',500,true))bad();
  codes.add(f.code);const options=f.options??[],seen=new Set(),choice=['SELECT','MULTISELECT'].includes(f.type);
  if(!Array.isArray(options)||options.length>100||choice&&!options.length||!choice&&options.length)bad();
  for(const o of options){if(!exact(o,['value','label'])||!text(o.value,64)||!text(o.label,200))bad();const value=o.value.trim().normalize('NFC');if(seen.has(value))bad();seen.add(value);}
  const rules={...(f.rules??{})};
  const allowed={TEXT:['maxLength'],TEXTAREA:['maxLength'],NUMBER:['min','max'],DATE:['minDate','maxDate'],FILE:['maxFiles']}[f.type]??[];
  if(!object(f.rules??{})||Object.keys(rules).some(k=>!allowed.includes(k)))bad();
  if(['TEXT','TEXTAREA'].includes(f.type)){rules.maxLength??=f.type==='TEXT'?500:4000;if(!integer(rules.maxLength,1,4000))bad();}
  if(f.type==='FILE'){rules.maxFiles??=1;if(!integer(rules.maxFiles,1,5))bad();}
  if(f.type==='NUMBER'){
   for(const key of ['min','max'])if(rules[key]!==undefined&&!decimal(rules[key]))bad();
   if(rules.min!==undefined&&rules.max!==undefined&&scaled(rules.min)>scaled(rules.max))bad();
  }
  if(f.type==='DATE'){
   for(const key of ['minDate','maxDate'])if(rules[key]!==undefined&&!date(rules[key]))bad();
   if(rules.minDate&&rules.maxDate&&rules.minDate>rules.maxDate)bad();
  }
  return {code:f.code,label:f.label.trim().normalize('NFC'),type:f.type,required:f.required,help:(f.help??'').trim().normalize('NFC'),options:options.map(o=>({value:o.value.trim().normalize('NFC'),label:o.label.trim().normalize('NFC')})),rules};
 });
}
function decimal(v){return typeof v==='string'&&v.length<=40&&/^-?(0|[1-9][0-9]*)(\.[0-9]{1,10})?$/.test(v)&&v.replace('-','').split('.')[0].length<=18&&v.replace(/[-.]/g,'').replace(/^0+/,'').length<=28;}
function scaled(v){const [whole,fraction='']=v.replace('-','').split('.');return BigInt(whole+fraction.padEnd(10,'0'))*(v.startsWith('-')?-1n:1n);}
function date(v){return typeof v==='string'&&/^[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(v)&&v>='0001-01-01'&&!Number.isNaN(Date.parse(v))&&new Date(v+'T00:00:00Z').toISOString().slice(0,10)===v;}
function item(v){
 if(!object(v)||!formId(v.id)||!code(v.code)||!Object.hasOwn(FORM_KINDS,v.kind)||!text(v.name,200)||!integer(v.version,1,2147483647)||!['NHAP','PHAT_HANH'].includes(v.status)||!tag(v.etag)||typeof v.updatedAt!=='string'||Number.isNaN(Date.parse(v.updatedAt)))bad();
 return v;
}
export function parseDetail(v,expectedId,etag){
 item(v);
 if(expectedId&&v.id!==expectedId||etag!==undefined&&etag!==v.etag||!text(v.createdAt,64)||Number.isNaN(Date.parse(v.createdAt))||v.version===1&&v.parentId!==null||v.version>1&&!formId(v.parentId)||v.status==='NHAP'&&v.releasedAt!==null||v.status==='PHAT_HANH'&&(typeof v.releasedAt!=='string'||Number.isNaN(Date.parse(v.releasedAt))))bad();
 return {...v,fields:parseFields(v.fields)};
}
export function parsePage(v,kind,page){
 if(!object(v)||!Array.isArray(v.items)||!integer(v.page,0,100000)||v.page!==page||!integer(v.size,1,50)||!integer(v.totalElements,0,Number.MAX_SAFE_INTEGER)||v.items.length>v.size)bad();
 const ids=new Set();for(const row of v.items){item(row);if(row.kind!==kind||ids.has(row.id))bad();ids.add(row.id);}return v;
}
export function parseValidation(v){
 if(!object(v)||typeof v.valid!=='boolean'||!Array.isArray(v.issues)||v.issues.length>100||v.valid!==!v.issues.length||v.issues.some(i=>!object(i)||!text(i.field,128)||!text(i.code,64)||!text(i.message,1000)))bad();return v;
}
/** @param {number} [index] @param {import('./types').FieldType} [type] @returns {import('./types').FormField} */
export function blankField(index=1,type='TEXT'){
 if(!Object.hasOwn(FIELD_TYPES,type))bad();
 return {code:`truong_${index}`,label:'',type,required:false,help:'',options:['SELECT','MULTISELECT'].includes(type)?[{value:'lua_chon_1',label:''}]:[],rules:type==='FILE'?{maxFiles:1}:type==='TEXT'?{maxLength:500}:type==='TEXTAREA'?{maxLength:4000}:{}};
}
/** @param {import('./types').FieldType} [type] @returns {import('./types').FormField} */
export function newDraftField(type='TEXT'){return {...blankField(1,type),code:'draft_'+crypto.randomUUID().replaceAll('-','')};}
/** @returns {import('./types').FormFieldInput[]} */
export function parseInputFields(input){
 if(!Array.isArray(input))bad();
 const projected=input.map(f=>{
  if(!object(f)||Object.hasOwn(f,'code')===Object.hasOwn(f,'clientId'))bad();
  const {clientId,...definition}=f;
  if(clientId!==undefined){if(typeof clientId!=='string'||!/^draft_[0-9a-f]{32}$/.test(clientId))bad();return {...definition,code:clientId};}
  return definition;
 });
 return parseFields(projected).map((field,index)=>{
  if(!Object.hasOwn(input[index],'clientId'))return field;
  const {code,...definition}=field;return {...definition,clientId:code};
 });
}
/** @param {import('./types').FormField[]} fields @param {import('./types').FormField[]} saved @returns {import('./types').FormFieldInput[]} */
export function formInputFields(fields,saved){
 const known=new Set(saved.map(f=>f.code));
 return parseInputFields(fields.map(field=>{
  if(known.has(field.code))return field;
  const {code,...definition}=field;return {...definition,clientId:code};
 }));
}
export function checkPreviewFiles(fields,files){
 const issues=[];
 for(const field of fields.filter(f=>f.type==='FILE')){
  const selected=Object.hasOwn(files,field.code)?files[field.code]:[];
  if(field.required&&!selected.length)issues.push({field:field.code,code:'REQUIRED',message:`Cần chọn ${field.label}.`});
  if(selected.length>(field.rules.maxFiles??1))issues.push({field:field.code,code:'LENGTH',message:`Chỉ chọn tối đa ${field.rules.maxFiles??1} tệp.`});
  if(selected.some(f=>f.type!=='application/pdf'||!f.name.toLowerCase().endsWith('.pdf')||f.size<=0||f.size>10485760))issues.push({field:field.code,code:'FILE',message:'Chọn PDF không rỗng, tối đa 10 MB mỗi tệp. Nội dung tệp sẽ được kiểm khi tải lên thật.'});
 }return issues;
}
export function formError(error){
 return {VALIDATION_ERROR:'Thông tin biểu mẫu chưa hợp lệ. Kiểm tra lại các trường và giới hạn đã nhập.',PRECONDITION_REQUIRED:'Cần đọc lại phiên biểu mẫu trước khi lưu.',DEPENDENCY_UNAVAILABLE:'Chưa đọc được dữ liệu biểu mẫu. Hãy thử lại sau.',FORM_CODE_EXISTS:'Mã biểu mẫu đã có. Chọn phiên hiện có để kế thừa.',FORM_DRAFT_EXISTS:'Biểu mẫu đã có một bản nháp. Mở bản nháp đó để tiếp tục.',FORM_IN_USE:'Biểu mẫu đang được tham chiếu nên chưa thể xóa. Hãy kiểm tra thông báo và các phiên liên quan.',FORM_IMMUTABLE:'Phiên đã phát hành được giữ nguyên. Hãy tạo phiên kế thừa.',FORM_NOT_PUBLISHED:'Chỉ dùng được phiên biểu mẫu đã phát hành.',VERSION_CONFLICT:'Biểu mẫu đã thay đổi. Đối chiếu lại trước khi lưu.',KEY_REUSED:'Mã thao tác đã được dùng cho nội dung khác. Cần đối chiếu kết quả trước khi tiếp tục.',FORM_INTEGRITY_FAILED:'Không đọc được định nghĩa biểu mẫu. Cần kiểm tra phiên đã lưu.'}[error?.code]??error?.message??'Chưa hoàn tất thao tác biểu mẫu.';
}
const UUID=/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
function pending(value,owner){
 if(!object(value)||value.owner!==owner||typeof owner!=='string'||!owner||!UUID.test(value.key)||!Object.hasOwn(FORM_KINDS,value.kind)||!['create','update','release','inherit','delete'].includes(value.operation)||value.operation!=='create'&&!formId(value.targetId)||value.operation==='create'&&(value.targetId!==null||value.etag!==null)||value.operation!=='create'&&!tag(value.etag)||!object(value.body))bad();
 if(!exact(value,['owner','key','kind','operation','targetId','etag','body']))bad();
 if(value.operation==='create'){
  if(!exact(value.body,['kind','code','name','fields'])||value.body.kind!==value.kind||Object.hasOwn(value.body,'code')&&!code(value.body.code)||!text(value.body.name,200))bad();
  if(Object.hasOwn(value.body,'code'))parseFields(value.body.fields);else parseInputFields(value.body.fields);
 }else if(value.operation==='update'){
  if(!exact(value.body,['name','fields'])||!text(value.body.name,200))bad();parseInputFields(value.body.fields);
 }else if(Object.keys(value.body).length)bad();
 return value;
}
export function pendingStorageKey(owner){return 'ctsv.hocbong.forms.pending.1:'+owner;}
export function loadFormPending(storage,owner){const raw=storage.getItem(pendingStorageKey(owner));return raw===null?null:pending(JSON.parse(raw),owner);}
export function saveFormPending(storage,owner,value){try{pending(value,owner);const raw=JSON.stringify(value);storage.setItem(pendingStorageKey(owner),raw);if(storage.getItem(pendingStorageKey(owner))!==raw)throw new Error();}catch{throw new Error('Không lưu được thông tin phục hồi trong phiên. Chưa gửi thao tác.');}}
export function clearFormPending(storage,owner){storage.removeItem(pendingStorageKey(owner));if(storage.getItem(pendingStorageKey(owner))!==null)throw new Error('Chưa xóa được thông tin thao tác đã đối chiếu.');}
