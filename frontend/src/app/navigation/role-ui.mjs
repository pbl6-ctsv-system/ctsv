export function flattenNavigation(sections){
 const result=[];for(const section of sections){if(section.kind==='link'){if(section.id!=='home')result.push({id:section.id==='notifications'?'mghp-inbox':section.id,label:section.label,path:section.path,section:section.label,group:''});}
  else if(section.kind==='dropdown')for(const group of section.groups)for(const item of group.items)result.push({...item,section:section.label,group:group.label});}
 return result;
}
const fold=value=>value.normalize('NFD').replace(/[\u0300-\u036f]/g,'').replace(/đ/g,'d').replace(/Đ/g,'D').toLowerCase();
const searchAliases={'mghp-evidence':'bổ sung giấy tờ minh chứng','mghp-applications':'nộp đơn bổ sung hồ sơ','mghp-signing':'PDF biên bản quyết định ký số'};
export function searchNavigation(entries,query){const words=fold(query.trim()).split(/\s+/).filter(Boolean);return entries.filter(e=>words.every(w=>fold([e.label,e.section,e.group,searchAliases[e.id]??''].join(' ')).includes(w))).slice(0,30);}
export function workspacePresentation(entries){const ids=new Set(entries.map(e=>e.id));
 if(ids.has('mghp-casework'))return {kind:'staff',label:'Chuyên viên CTSV',space:'Quản lý nghiệp vụ'};
 if(['auth','auth-rbac','roles','signing-support','signing-certificates'].some(id=>ids.has(id)))return {kind:'admin',label:'Quản trị CTSV',space:'Quản trị hệ thống'};
 if(ids.has('mghp-applications'))return {kind:'student',label:'Sinh viên',space:'Dịch vụ sinh viên'};
 if(ids.has('mghp-signing')||ids.has('mghp-result-reports'))return {kind:'leader',label:'Duyệt và ký văn bản',space:'Văn bản & kết quả'};
 return {kind:'other',label:'Tài khoản CTSV',space:'Không gian làm việc'};
}
export function breadcrumbFor(entries,path){if(path==='/')return ['Tổng quan'];const item=entries.find(e=>e.path===path);return item?[item.section,item.label].filter((v,i,a)=>i===0||v!==a[i-1]):['Nội dung'];}
