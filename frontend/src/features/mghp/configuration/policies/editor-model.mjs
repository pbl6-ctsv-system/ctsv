import {emptyPolicy} from '../model.mjs';

// These are requirement labels, not automatic classifications of uploaded PDF content.
// A combined label remains one existing requirement type; staff verify its contents.
export const PAPER_CHOICES=Object.freeze([
  {key:'application',label:'Đơn đề nghị miễn, giảm học phí',type:'don_de_nghi',certified:false,subject:'sinh_vien'},
  {key:'merit',label:'Bản sao chứng thực giấy xác nhận người có công hoặc thân nhân người có công',type:'xac_nhan_nguoi_co_cong',certified:true,subject:'sinh_vien'},
  {key:'disability',label:'Bản sao chứng thực giấy xác nhận khuyết tật hoặc quyết định trợ cấp xã hội',type:'xac_nhan_khuyet_tat',certified:true,subject:'sinh_vien'},
  {key:'orphan',label:'Bản sao chứng thực quyết định trợ cấp xã hội hoặc giấy xác nhận mồ côi',type:'quyet_dinh_tro_cap_xa_hoi',certified:true,subject:'sinh_vien'},
  {key:'birth',label:'Bản sao chứng thực giấy khai sinh',type:'giay_khai_sinh',certified:true,subject:'sinh_vien'},
  {key:'household',label:'Bản sao chứng thực giấy xác nhận hộ nghèo hoặc hộ cận nghèo',type:'xac_nhan_ho_ngheo',certified:true,subject:'sinh_vien'},
  {key:'residence-student',label:'Giấy xác nhận thông tin về cư trú của sinh viên',type:'xac_nhan_cu_tru',certified:false,subject:'sinh_vien'},
  {key:'residence-parent',label:'Giấy xác nhận thông tin về cư trú của cha/mẹ',type:'xac_nhan_cu_tru',certified:false,subject:'cha_hoac_me'},
  {key:'area',label:'Giấy xác nhận địa bàn thuộc diện hưởng chính sách',type:'xac_nhan_vung',certified:false,subject:'sinh_vien'},
  {key:'accident',label:'Bản sao chứng thực quyết định hưởng trợ cấp tai nạn lao động hoặc bệnh nghề nghiệp hằng tháng của cha/mẹ',type:'quyet_dinh_tro_cap_tnld_bnn',certified:true,subject:'cha_hoac_me'},
  {key:'employment',label:'Đơn đề nghị giảm học phí có xác nhận cha/mẹ đang đương chức',type:'don_xac_nhan_duong_chuc',certified:false,subject:'cha_hoac_me'},
  {key:'retirement',label:'Đơn đề nghị giảm học phí có xác nhận cha/mẹ đã nghỉ hưu',type:'don_xac_nhan_huu_tri',certified:false,subject:'cha_hoac_me'},
]);

export function newVersionForm(root,previous={}) {
  const form=emptyPolicy();
  // Carry stable rule settings forward; a mutable display code is not a rule profile.
  for(const key of ['scopeCode','ruleVersion','benefitDuration','tiePriority','sourceUrl','evidenceUpdateMode','evidenceUpdateGuidance','minimumAge','maximumAge','ageReferenceRule','firstDegreeRequired']){
    if(previous[key]!==undefined&&previous[key]!==null)form[key]=previous[key];
  }
  form.name=root.name??'';
  form.rate=null;
  form.ruleVersion=form.ruleVersion||'CTSV-MGHP-EDITOR-V1';
  form.evidenceUpdateMode=form.evidenceUpdateMode||'mot_lan_cap_nhat_khi_thay_doi';
  return form;
}

export function createPaperGroup(choiceKey,groups,form) {
  let number=1;
  while(groups.some(group=>group.code==='G'+number))number++;
  const choice=PAPER_CHOICES.find(item=>item.key===choiceKey);
  const rules={initialRequired:true,eachSemester:choice?.key==='household'&&form.evidenceUpdateMode==='moi_hoc_ky',eachAcademicYear:false,trackActualExpiry:false,onConditionChange:false,allowManual:true,requireFullPeriod:true};
  return {
    code:'G'+number,name:choice?.label??'',minimumRequired:1,order:groups.length+1,
    documents:[{code:'D1',name:choice?.label??'',type:choice?.type??null,hardCopyRequired:true,maxAgeDays:null,order:1,certifiedCopyRequired:choice?.certified??false,stampRequired:false,confirmationContent:null,confirmingAuthority:null,reviewGuidance:null,evidenceSubject:choice?.subject??'sinh_vien',evidenceTypeId:null,evidenceRules:rules}],
  };
}

export function replacePaperGroup(group,choiceKey,form) {
  if(choiceKey==='retained')return group;
  const replacement=createPaperGroup(choiceKey,[],form);
  return {...replacement,code:group.code,order:group.order??replacement.order};
}

export function paperGroupLabel(group) {
  const documents=group.documents??[];
  if(documents.length===1)return documents[0].name||group.name||'Chưa chọn loại giấy';
  const joiner=group.minimumRequired===1?' hoặc ':' và ';
  return documents.map(document=>document.name||document.type||'Giấy tờ').join(joiner)||group.name||'Chưa chọn loại giấy';
}

export function paperChoiceValue(group) {
  const documents=group.documents??[];
  if(documents.length!==1)return 'retained';
  const document=documents[0];
  if(!document.type)return '';
  const choice=PAPER_CHOICES.find(item=>item.label===document.name&&item.type===document.type&&item.subject===document.evidenceSubject);
  return choice?.key??'retained';
}

export function editorIssues(form) {
  const issues=[];
  for(const [key,label] of [['name','tên phiên bản'],['effectiveFrom','ngày bắt đầu hiệu lực'],['legalBasis','căn cứ và nội dung áp dụng']]){
    if(!String(form[key]??'').trim())issues.push({tab:0,message:'Cần nhập '+label+'.'});
  }
  const rate=String(form.ratePercent??'').trim();
  if(!/^\d+(?:\.\d{1,7})?$/.test(rate)||Number(rate)>100)issues.push({tab:0,message:'Mức miễn giảm phải từ 0 đến 100%, tối đa 7 chữ số thập phân.'});
  if(form.effectiveFrom&&form.effectiveUntil&&form.effectiveFrom>form.effectiveUntil)issues.push({tab:0,message:'Ngày kết thúc hiệu lực phải bằng hoặc sau ngày bắt đầu.'});
  if(!form.criteria?.length)issues.push({tab:1,message:'Cần thêm ít nhất một điều kiện áp dụng.'});
  else if(form.criteria.some(item=>!String(item.name??'').trim()))issues.push({tab:1,message:'Cần nhập nội dung cho các điều kiện đã thêm.'});
  if(!form.documentGroups?.length)issues.push({tab:2,message:'Cần thêm giấy tờ cần nộp.'});
  else if(form.documentGroups.some(group=>!group.documents?.length||group.documents.some(document=>!document.type||!String(document.name??'').trim())))issues.push({tab:2,message:'Hãy chọn loại giấy cho từng dòng đã thêm.'});
  return issues;
}
