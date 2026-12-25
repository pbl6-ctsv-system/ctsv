import {useMemo} from 'react';
import type {SubsystemAreaPageProps,SubsystemModulePlugin} from '../../shared/authz/authzTypes';
import {apiJson,downloadBlob} from '../../shared/api/http';
import {HocBongButton as Button} from './components/HocBongButton';
import {Alert} from '../../shared/ui/Alert';
import {createHocBongClient} from './api/authz-client.mjs';
import {HocBongWorkspace} from './HocBongWorkspace';
import {HocBongPermissions} from './access/HocBongPermissions';
import {StudentScholarshipsPage} from './sponsorship/student/StudentScholarshipsPage';

function HocBongAreaPage({client,scope,area,managementPermissions,activeSubMenu,degraded,onRetryDegraded}:SubsystemAreaPageProps){
 const transport=useMemo(()=>client?createHocBongClient(client,{apiJson,downloadBlob},{student:scope==='CA_NHAN'}):null,[client,scope]);
 if(!transport)return <Alert>Chưa có khu vực Học bổng phù hợp với quyền hiện tại.</Alert>;
 if(degraded)return <><Alert>Chưa tải được quyền Học bổng.</Alert><Button icon="reload" onClick={onRetryDegraded}>Thử tải lại quyền</Button></>;
 if(scope==='CA_NHAN'&&area?.navPermissions.some(p=>['hocbong.kkht.result.read','hocbong.taitro.self.read'].includes(p)))return <StudentScholarshipsPage key={area.navPermissions.join('|')} client={transport} permissions={area.navPermissions}/>;
 if(scope!=='QUAN_LY')return <Alert>Bạn chưa có quyền xem kết quả Học bổng đã công bố.</Alert>;
 if(activeSubMenu?.slug==='tai-tro-ho-so'||!activeSubMenu&&managementPermissions.includes('hocbong.taitro.record.manage')&&!managementPermissions.some(p=>p.startsWith('hocbong.kkht.')||p==='hocbong.taitro.notice.manage')){
  if(!managementPermissions.includes('hocbong.taitro.record.manage'))return <Alert>Bạn chưa có quyền quản lý hồ sơ HB Tài trợ.</Alert>;
  return <HocBongPermissions.Provider value={managementPermissions}><HocBongWorkspace key={managementPermissions.join('|')} client={transport} view="sponsored-applications"/></HocBongPermissions.Provider>;
 }
 if(activeSubMenu?.slug==='tai-tro-thong-bao'||!activeSubMenu&&managementPermissions.includes('hocbong.taitro.notice.manage')&&!managementPermissions.some(p=>p.startsWith('hocbong.kkht.'))){
  if(!managementPermissions.includes('hocbong.taitro.notice.manage'))return <Alert>Bạn chưa có quyền quản lý thông báo HB Tài trợ.</Alert>;
  return <HocBongPermissions.Provider value={managementPermissions}><HocBongWorkspace key={managementPermissions.join('|')} client={transport} view="notices"/></HocBongPermissions.Provider>;
 }
 const formsAllowed=managementPermissions.some(p=>['hocbong.taitro.notice.manage','hocbong.duhoc.notice.manage'].includes(p));
 if(activeSubMenu?.slug==='bieu-mau'||!activeSubMenu&&formsAllowed&&!managementPermissions.some(p=>p.startsWith('hocbong.kkht.'))){
  if(!formsAllowed)return <Alert>Bạn chưa có quyền cấu hình biểu mẫu Học bổng.</Alert>;
  return <HocBongPermissions.Provider value={managementPermissions}><HocBongWorkspace key={managementPermissions.join('|')} client={transport} view="forms"/></HocBongPermissions.Provider>;
 }
 if(activeSubMenu?.slug==='ket-qua-cong-bo'&&managementPermissions.includes('hocbong.kkht.result.read'))return <HocBongWorkspace client={transport} view="publications"/>;
 if(activeSubMenu?.slug==='ky-danh-sach'&&managementPermissions.includes('hocbong.kkht.signing.sign'))return <HocBongPermissions.Provider value={managementPermissions}><HocBongWorkspace client={transport} view="awards-signing"/></HocBongPermissions.Provider>;
 const signing=activeSubMenu?.slug==='ky-bien-ban'||!activeSubMenu&&managementPermissions.includes('hocbong.kkht.signing.sign')&&!managementPermissions.some(p=>['hocbong.kkht.round.read','hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm'].includes(p));
 if(signing)return <HocBongPermissions.Provider value={managementPermissions}><HocBongWorkspace client={transport} view="signing"/></HocBongPermissions.Provider>;
 const review=activeSubMenu?.slug==='kiem-tra'||!activeSubMenu&&managementPermissions.some(p=>['hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm'].includes(p))&&!managementPermissions.includes('hocbong.kkht.round.read');
 if(review?!managementPermissions.some(p=>['hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm'].includes(p)):!managementPermissions.includes('hocbong.kkht.round.read'))return <Alert>Bạn chưa có quyền xem dữ liệu Học bổng.</Alert>;
 return <HocBongPermissions.Provider value={managementPermissions}><HocBongWorkspace client={transport} view={review?'reviews':activeSubMenu?.slug==='thong-ke'?'statistics':activeSubMenu?.slug==='nhom-ctdt'?'groups':activeSubMenu?.slug==='quy-tac'?'rules':'rounds'}/></HocBongPermissions.Provider>;
}
export const hocBongModule:SubsystemModulePlugin={
 code:'HOC_BONG',slug:'hoc-bong',label:'Học bổng',description:'Quản lý học bổng Khuyến khích học tập, Tài trợ và Du học',
 showManagementRoot:false,
 managementSubMenus:[...[
  {id:'hocbong-rounds',slug:'dot-xet',label:'Đợt xét KKHT',description:'Phạm vi, quỹ, chạy xét và kết quả Hội đồng',requiredPermissions:['hocbong.kkht.round.read']},
  {id:'hocbong-statistics',slug:'thong-ke',label:'Thống kê KKHT',description:'So sánh kết quả và quỹ theo kỳ, đợt và nhóm CTĐT',requiredPermissions:['hocbong.kkht.round.read']},
  {id:'hocbong-groups',slug:'nhom-ctdt',label:'Cấu hình nhóm CTĐT',description:'Cấu hình thành viên nhóm và số dư đầu kỳ',requiredPermissions:['hocbong.kkht.round.read']},
  {id:'hocbong-review',slug:'kiem-tra',label:'Kiểm tra kết quả KKHT',description:'Hồ sơ đã gửi, yêu cầu sửa và xác nhận kết quả',requiredPermissions:['hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm']},
  {id:'hocbong-signing',slug:'ky-bien-ban',label:'Ký biên bản KKHT',description:'Ký PDF biên bản theo thứ tự Chuyên viên, Phó phòng, Phó Hiệu trưởng',requiredPermissions:['hocbong.kkht.signing.sign']},
  {id:'hocbong-awards-signing',slug:'ky-danh-sach',label:'Ký danh sách và công bố KKHT',description:'Tải PDF danh sách, PP và PHT ký, chuyên viên công bố',requiredPermissions:['hocbong.kkht.signing.sign']},
  {id:'hocbong-publications',slug:'ket-qua-cong-bo',label:'Kết quả KKHT đã công bố',description:'Xem và tải danh sách đã ký được công bố',requiredPermissions:['hocbong.kkht.result.read']},
  {id:'hocbong-rules',slug:'quy-tac',label:'Quyết định và phiên quy tắc',description:'Đối chiếu và cấu hình quy tắc học bổng',requiredPermissions:['hocbong.kkht.round.read']},
 ].map(menu=>({...menu,navigationGroup:{id:'kkht',label:'Khuyến khích học tập'}})),
  {id:'hocbong-taitro-notices',slug:'tai-tro-thong-bao',label:'Nhà tài trợ và thông báo',description:'Danh mục nhà tài trợ, soạn và đăng thông báo học bổng Tài trợ',requiredPermissions:['hocbong.taitro.notice.manage'],navigationGroup:{id:'taitro',label:'Tài trợ'}},
  {id:'hocbong-taitro-applications',slug:'tai-tro-ho-so',label:'Hồ sơ và xét duyệt',description:'Yêu cầu bổ sung và lịch sử hồ sơ học bổng Tài trợ',requiredPermissions:['hocbong.taitro.record.manage'],navigationGroup:{id:'taitro',label:'Tài trợ'}},
  {id:'hocbong-forms',slug:'bieu-mau',label:'Cấu hình biểu mẫu',description:'Biểu mẫu hồ sơ Tài trợ và thông báo Du học',requiredPermissions:['hocbong.taitro.notice.manage','hocbong.duhoc.notice.manage']},
 ],AreaPage:HocBongAreaPage,
};
