import {useMemo} from 'react';
import type {SubsystemAreaPageProps,SubsystemModulePlugin} from '../../shared/authz/authzTypes';
import type {AuthClient} from '../../shared/types/api';
import {apiJson,downloadBlob} from '../../shared/api/http';
import {Alert} from '../../shared/ui/Alert';
import {Button} from '../../shared/ui/Button';
import {createMghpClient} from './api/authz-client.mjs';
import {mghpManagementMenus,mghpPersonalMenus} from './api/navigation.mjs';
import {MghpPermissions} from './api/MghpPermissions';
import {ConfigurationPage} from './ConfigurationPage';
import css from './MghpArea.module.css';

function MghpAreaPage(props:SubsystemAreaPageProps){
 const {client,scope,area,managementPermissions,activeSubMenu,subPath,degraded,onRetryDegraded,onNavigate}=props;
 const management=scope==='QUAN_LY',permissions=management?managementPermissions:area?.navPermissions??[];
 const menus=management?mghpManagementMenus:mghpPersonalMenus;
 const slug=management?activeSubMenu?.slug:subPath.split('/').filter(Boolean)[0];
 const selection=menus.find(m=>m.slug===slug)??(!slug?menus.find(m=>m.requiredPermissions.some((p:string)=>permissions.includes(p))):undefined);
 let view=selection?.view??'';
 if(view==='statistics'&&!permissions.includes('mghp.report.read'))view=permissions.includes('mghp.report.summary')?'result-reports':'export-applications';
 const transport=useMemo(()=>client?createMghpClient(client,{scope,permissions,view},{apiJson,downloadBlob}):null,[client,scope,permissions,view]);
 if(degraded)return <><Alert>Chưa tải được quyền MGHP.</Alert><Button onClick={onRetryDegraded}>Thử tải lại quyền</Button></>;
 if(!transport||!['QUAN_LY','CA_NHAN'].includes(scope)||!selection||!selection.requiredPermissions.some((p:string)=>permissions.includes(p)))return <Alert>Bạn chưa có quyền mở chức năng MGHP này.</Alert>;
 return <MghpPermissions.Provider value={permissions}>
  {!management&&<nav aria-label="Chức năng MGHP của tôi" className={css.personalNav}>{mghpPersonalMenus.map(m=><Button key={m.id} variant={selection.slug===m.slug?'primary':'secondary'} onClick={()=>onNavigate('/ca-nhan/mghp/'+m.slug)}>{m.label}</Button>)}</nav>}
  {!management&&area?.mode==='HISTORY_ONLY'&&<p role="status">Đang xem hồ sơ và kết quả đã có. Chưa có đợt tiếp nhận hoặc yêu cầu cập nhật đang xử lý.</p>}
  <ConfigurationPage key={view} client={transport as AuthClient} view={view}/>
 </MghpPermissions.Provider>;
}
/** Platform support reuses only the approved technical screens, outside any MGHP business area. */
export function MghpSigningSupportPage({client,view,permissions}:{client:AuthClient;view:'signing-support'|'signing-certificates';permissions:readonly string[]}){
 const transport=useMemo(()=>createMghpClient(client,{scope:'PLATFORM',permissions,view},{apiJson,downloadBlob}),[client,view,permissions]);
 if(!permissions.includes('ctsv.signing.support'))return <Alert>Bạn chưa có quyền hỗ trợ ký số.</Alert>;
 return <MghpPermissions.Provider value={permissions}><ConfigurationPage client={transport as AuthClient} view={view}/></MghpPermissions.Provider>;
}
export const mghpModule:SubsystemModulePlugin={code:'MGHP',slug:'mghp',label:'Miễn giảm học phí',description:'Hồ sơ, Hội đồng, ký số và kết quả MGHP',showManagementRoot:false,managementSubMenus:mghpManagementMenus,AreaPage:MghpAreaPage};
