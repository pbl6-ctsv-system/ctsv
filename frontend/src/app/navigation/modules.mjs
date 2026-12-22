import { AUTH_ACCOUNTS_PATH, AUTH_CATALOG_PATH } from '../../shared/authz/adminPaths.mjs';

// Integrate an implemented feature here; empty module folders deliberately have no runtime menu.
export const navigationItems=Object.freeze([
 {id:'shcn-schedules',label:'Lịch sinh hoạt của tôi',feature:'shcn',view:'my-schedules',path:'/shcn/lich-hop',group:'shcn-schedules',allow:['shcnMyScheduleRead']},
 {id:'shcn-class-minutes',label:'Biên bản cấp lớp',feature:'shcn',view:'class-minutes',path:'/shcn/bien-ban-lop',group:'shcn-schedules',allow:['shcnClassMinutesRead']},
 {id:'shcn-faculty-reports',label:'Báo cáo tổng hợp Khoa',feature:'shcn',view:'faculty-reports',path:'/shcn/bao-cao-khoa',group:'shcn-reports',allow:['shcnFacultyReportRead']},
 {id:'shcn-recommendations',label:'Tiếp nhận & Phân loại kiến nghị',feature:'shcn',view:'recommendations',path:'/shcn/kien-nghi',group:'shcn-reports',allow:['shcnRecommendationsRead']},
 {id:'shcn-rounds',label:'Quản lý đợt SHCN',feature:'shcn',view:'rounds',path:'/shcn/dot-sinh-hoat',group:'shcn-rounds',allow:['shcnRoundRead']},
 {id:'shcn-assignments',label:'Phân công GVCN',feature:'shcn',view:'faculty-assignments',path:'/shcn/phan-cong-gvcn',group:'shcn-assignment',allow:['shcnFacultyRead']},
 {id:'shcn-consolidated-assignments',label:'Tổng hợp phân công GVCN',feature:'shcn',view:'consolidated-assignments',path:'/shcn/phan-cong-tong-hop',group:'shcn-assignment',allow:['shcnConsolidatedRead']},
 {id:'lookup',label:'Danh mục',feature:'foundation',view:'lookup',path:'/du-lieu-nen/danh-muc',group:'reference',allow:['mghpSpecialist']},
 {id:'students',label:'Sinh viên',feature:'foundation',view:'students',path:'/du-lieu-nen/sinh-vien',group:'reference',allow:['mghpSpecialist']},
 {id:'manage',label:'Xác minh dữ liệu',feature:'foundation',view:'manage',path:'/du-lieu-nen/xac-minh',group:'verification',allow:['mghpSpecialist']},
 {id:'roles',label:'Phân quyền MGHP',feature:'foundation',view:'roles',path:'/quan-tri/phan-quyen-mghp',group:'business-access',allow:['ctsvRoleAdmin']},
 {id:'auth',label:'Quản trị tài khoản',feature:'auth',view:'auth',path:AUTH_ACCOUNTS_PATH,group:'auth',allow:['auth.accounts.manage']},
 {id:'auth-rbac',label:'Danh mục quyền Auth',feature:'auth',view:'rbac',path:AUTH_CATALOG_PATH,group:'auth',allow:['auth.rbac.read']},
 {id:'signing-support',label:'Xử lý sự cố ký số',feature:'mghp',view:'signing-support',path:'/quan-tri/ky-so/su-co',group:'signing-admin',allow:['mghpSigningAdmin']},
 {id:'signing-certificates',label:'Quản lý chứng thư',feature:'mghp',view:'signing-certificates',path:'/quan-tri/ky-so/chung-thu',group:'signing-admin',allow:['mghpSigningAdmin']},
 {id:'mghp-policies',label:'Chính sách MGHP',feature:'mghp',view:'policies',path:'/mghp/chinh-sach',group:'policy',allow:['mghpSpecialist']},
 {id:'mghp-rounds',label:'Đợt xét MGHP',feature:'mghp',view:'rounds',studentView:'public-rounds',path:'/mghp/dot-xet',group:'intake',allow:['student','mghpSpecialist']},
 {id:'mghp-applications',label:'Hồ sơ của tôi',feature:'mghp',view:'applications',path:'/mghp/ho-so',group:'intake',allow:['student']},
 {id:'mghp-casework',label:'Tiếp nhận & bổ sung hồ sơ',feature:'mghp',view:'staff-applications',path:'/mghp/tiep-nhan-ho-so',group:'intake',allow:['mghpSpecialist']},
 {id:'mghp-evaluations',label:'Đối chiếu bản cứng',feature:'mghp',view:'evaluations',path:'/mghp/danh-gia',group:'review',allow:['mghpSpecialist']},
 {id:'mghp-benefits',label:'Rà soát quyền hưởng',studentLabel:'Quyền hưởng của tôi',feature:'mghp',view:'benefits',studentView:'own-benefits',preferSpecialist:true,path:'/mghp/quyen-huong',group:'review',allow:['student','mghpSpecialist']},
 {id:'mghp-evidence',label:'Quản lý minh chứng & bổ sung',studentLabel:'Yêu cầu cập nhật minh chứng',feature:'mghp',view:'evidence',studentView:'own-evidence',preferSpecialist:true,path:'/mghp/minh-chung',group:'review',allow:['student','mghpSpecialist']},
 {id:'mghp-decisions',label:'Hội đồng & quyết định',feature:'mghp',view:'decisions',path:'/mghp/hoi-dong-quyet-dinh',group:'decisions',allow:['mghpSpecialist']},
 {id:'mghp-signing',label:'Tài liệu ký số MGHP',feature:'mghp',view:'signing',path:'/mghp/ky-so',group:'decisions',allow:['mghpSigning']},
 {id:'mghp-publication',label:'Công bố quyết định',feature:'mghp',view:'publication',path:'/mghp/cong-bo',group:'decisions',allow:['mghpSpecialist']},
 {id:'mghp-backpay',label:'Truy lĩnh học phí',feature:'mghp',view:'backpay',path:'/mghp/truy-linh',group:'review',allow:['mghpSpecialist']},
 {id:'mghp-statistics',label:'Thống kê & theo dõi',feature:'mghp',view:'statistics',path:'/mghp/thong-ke',group:'reports',allow:['mghpSpecialist']},
 {id:'mghp-result-reports',label:'Báo cáo kết quả MGHP',feature:'mghp',view:'result-reports',path:'/mghp/bao-cao-ket-qua',group:'reports',allow:['mghpLeadershipReports']},
 {id:'mghp-own-results',label:'Kết quả MGHP của tôi',feature:'mghp',view:'own-results',path:'/mghp/ket-qua-cua-toi',group:'review',allow:['student']},
 {id:'mghp-inbox',label:'Thông báo',feature:'mghp',view:'inbox',path:'/thong-bao',group:'notifications',allow:['ctsvIdentity']},
 {id:'hocbong-rounds',label:'Đợt xét KKHT',feature:'hocbong',view:'rounds',path:'/hoc-bong/kkht/dot-xet',group:'scholarship-kkht',allow:['hocBongSpecialist']},
 {id:'hocbong-rules',label:'Quyết định và phiên quy tắc',feature:'hocbong',view:'rules',path:'/hoc-bong/kkht/quy-tac',group:'scholarship-kkht',allow:['hocBongSpecialist']},
].map(item=>Object.freeze(item)));

/**
 * @param {{code:string,active:boolean}[]} functions
 * @param {{student?:boolean,mghpSpecialist?:boolean,ctsvRoleAdmin?:boolean,mghpSigning?:boolean,mghpSigningAdmin?:boolean,mghpLeadershipReports?:boolean,shcnFacultyRead?:boolean,shcnRoundRead?:boolean,shcnConsolidatedRead?:boolean,shcnMyScheduleRead?:boolean,shcnClassMinutesRead?:boolean,shcnFacultyReportRead?:boolean,shcnRecommendationsRead?:boolean}|null} access
 * @param {{student:boolean,specialist:boolean}|null} [scholarship]
 */
export function visibleNavigation(functions,access,scholarship=null) {
 const capabilities=new Set(
  functions
   .filter(fn=>fn?.active===true&&typeof fn.code==='string'&&fn.code.startsWith('auth.'))
   .map(fn=>fn.code)
 );

 if(access?.student===true)capabilities.add('student');
 if(access?.mghpSpecialist===true)capabilities.add('mghpSpecialist');
 if(access?.ctsvRoleAdmin===true)capabilities.add('ctsvRoleAdmin');
 if(access?.mghpSigning===true)capabilities.add('mghpSigning');
 if(access?.mghpSigningAdmin===true)capabilities.add('mghpSigningAdmin');
 if(access?.mghpLeadershipReports===true)capabilities.add('mghpLeadershipReports');
 if(access?.shcnRoundRead===true)capabilities.add('shcnRoundRead');
 if(access?.shcnFacultyRead===true)capabilities.add('shcnFacultyRead');
 if(access?.shcnConsolidatedRead===true)capabilities.add('shcnConsolidatedRead');
 if(access?.shcnMyScheduleRead===true)capabilities.add('shcnMyScheduleRead');
 if(access?.shcnClassMinutesRead===true)capabilities.add('shcnClassMinutesRead');
 if(access?.shcnFacultyReportRead===true)capabilities.add('shcnFacultyReportRead');
 if(access?.shcnRecommendationsRead===true)capabilities.add('shcnRecommendationsRead');
 // Legacy compatibility only: an unrelated subsystem identity is not an MGHP inbox grant.
 // Scoped MGHP routes use the live AuthzStore plugin and are redirected before this adapter.
 if(access?.student||access?.mghpSpecialist||access?.ctsvRoleAdmin||access?.mghpSigning||access?.mghpSigningAdmin||access?.mghpLeadershipReports)capabilities.add('ctsvIdentity');
 if(scholarship?.specialist===true)capabilities.add('hocBongSpecialist');
 return navigationItems.filter(item=>item.allow.some(permission=>capabilities.has(permission)))
  .map(item=>access?.student===true&&item.studentView&&!(item.preferSpecialist&&access?.mghpSpecialist)?{...item,view:item.studentView,label:item.studentLabel??item.label}:item);
}

const sections=[
 {id:'home',label:'Trang chủ',kind:'link',path:'/'},
 {id:'drl',label:'Điểm rèn luyện',kind:'disabled'},
 {id:'mghp',label:'Miễn giảm học phí',kind:'dropdown',groups:[
  {id:'policy',label:'Cấu hình xét'},
  {id:'intake',label:'Đợt xét và hồ sơ'},
  {id:'review',label:'Đánh giá và quyền hưởng'},
  {id:'decisions',label:'Hội đồng và quyết định'},
  {id:'reports',label:'Thống kê & báo cáo'},
 ]},
 {id:'shcn',label:'Sinh hoạt chủ nhiệm',kind:'dropdown',groups:[
  {id:'shcn-schedules',label:'Lịch sinh hoạt'},
  {id:'shcn-reports',label:'Báo cáo Khoa'},
  {id:'shcn-rounds',label:'Đợt sinh hoạt'},
  {id:'shcn-assignment',label:'Phân công'}
 ]},
 {id:'notifications',label:'Thông báo',kind:'link',entryId:'mghp-inbox'},
 {id:'scholarships',label:'Học bổng',kind:'dropdown',groups:[
  {id:'scholarship-kkht',label:'Khuyến khích học tập'},
 ]},
 {id:'foundation',label:'Dữ liệu nền',kind:'dropdown',groups:[
  {id:'reference',label:'Tra cứu'},
  {id:'verification',label:'Quản lý dữ liệu'},
 ]},
 {id:'admin',label:'Quản trị',kind:'dropdown',groups:[
  {id:'auth',label:'Tài khoản và quyền hệ thống'},
  {id:'business-access',label:'Quyền nghiệp vụ'},
  {id:'signing-admin',label:'Ký số MGHP'},
 ]},
];

/** @typedef {Parameters<typeof visibleNavigation>} NavigationAccess */
/** @typedef {(typeof navigationItems)[number]} PageEntry */
/** @typedef {{id:string,label:string,items:PageEntry[]}} MenuGroup */
/** @typedef {{id:string,label:string,kind:'link',path:string}|{id:string,label:string,kind:'disabled'}|{id:string,label:string,kind:'dropdown',groups:MenuGroup[]}} NavSection */

/** @param {NavigationAccess} permissions @returns {NavSection[]} */
export function navigationSections(...permissions) {
 const entries=visibleNavigation(...permissions);
 /** @type {NavSection[]} */
 const result=[];

 for(const section of sections){
  const {id,label}=section;

  if(section.kind==='disabled'){
   if(permissions[1]?.student)result.push({id,label,kind:'disabled'});
  }else if(section.kind==='dropdown'){
   const groups=(section.groups??[]).map(group=>({...group,label:group.id==='review'&&permissions[1]?.student&&!permissions[1]?.mghpSpecialist?'Quyền lợi của tôi':group.label,items:entries.filter(item=>item.group===group.id)}))
    .filter(group=>group.items.length>0);

   if(groups.length)result.push({id,label,kind:'dropdown',groups});
   else if(id==='shcn'&&permissions[1]?.student){
    result.push({id,label,kind:'disabled'});
   }
  }else{
   const path=section.path??entries.find(entry=>entry.id===section.entryId)?.path;
   if(path)result.push({id,label,kind:'link',path});
  }
 }

 return result;
}

/** @param {string} path */
export function normalizePath(path) {
 return path.replace(/\/+$/,'')||'/';
}

/** @param {string} path @param {NavigationAccess} permissions
 * @returns {{kind:'home'|'denied'|'missing'}|{kind:'page',entry:PageEntry}}
 */
export function resolveRoute(path,...permissions) {
 const normalized=normalizePath(path);

 if(normalized==='/')return {kind:'home'};

 const configured=navigationItems.find(entry=>entry.path===normalized);
 if(!configured)return {kind:'missing'};

 const entry=visibleNavigation(...permissions)
  .find(entry=>entry.id===configured.id);

 return entry?{kind:'page',entry}:{kind:'denied'};
}
