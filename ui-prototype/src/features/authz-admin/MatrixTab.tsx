import { useEffect, useState } from 'react';
import { readHeader } from '../../shared/api/ApiClient.ts';
import { Badge, Banner, Button, Card, Select } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { useResource } from './api.ts';
import type { CeilingPermission, RoleCode, RoleInfo } from './types.ts';
import { ConfirmMutation, MODULE_LABELS, PermissionChoices, ResourceState } from './common.tsx';
export function MatrixTab(props:AdminProps) {
  const roles=useResource<RoleInfo[]>(props,'/vai-tro');
  const [roleCode,setRole]=useState<RoleCode>('admin_ctsv'),[moduleCode,setModule]=useState('CTSV'),[notice,setNotice]=useState('');
  if(!roles.data)return <ResourceState {...roles}/>;
  const selected=roles.data.find(r=>r.roleCode===roleCode)!;
  return <div className="az-tab-stack">
    {notice&&<Banner tone="success" title={notice} action={<Button size="sm" variant="ghost" onClick={()=>setNotice('')}>Đóng</Button>}/>}
    <div className="az-matrix-layout"><Card className="az-role-picker" title="Vai trò hệ thống" description="Chọn một vai trò để xem trần quyền.">
      {(['GAN_TRUC_TIEP','SUY_DIEN_DONG'] as const).map(type=><section key={type}><h3 className="az-picker-label">{type==='GAN_TRUC_TIEP'?'CẤP TRỰC TIẾP':'THEO PHÂN CÔNG'}</h3>{roles.data!.filter(r=>r.assignmentType===type).map(r=><button type="button" key={r.roleCode} className={`az-role-option${roleCode===r.roleCode?' is-selected':''}`} aria-pressed={roleCode===r.roleCode} onClick={()=>{setRole(r.roleCode);setModule(r.roleCode==='admin_ctsv'?'CTSV':'DRL');}}><span><strong>{r.name}</strong><small>{r.roleCode}</small></span>{r.protected?<Badge icon="lock-keyhole">Bảo vệ</Badge>:!r.active?<Badge tone="danger">Đang tắt</Badge>:null}</button>)}</section>)}
    </Card><Card title={selected.name} description="Chỉ chọn các mã trong trần quyền của đúng cặp vai trò và phân hệ." action={<Select label="Phân hệ áp dụng" value={moduleCode} disabled={roleCode==='admin_ctsv'} onChange={e=>setModule(e.target.value)}>{selected.supportedModuleCodes.map(m=><option key={m} value={m}>{MODULE_LABELS[m]}</option>)}</Select>}>
      <MatrixEditor key={`${roleCode}/${moduleCode}`} {...props} role={selected} moduleCode={moduleCode} onSaved={()=>{roles.reload();setNotice('Đã cập nhật template vai trò. Các mục bỏ tích cá nhân vẫn được giữ nguyên.');}}/>
    </Card></div>
  </div>;
}
function MatrixEditor({role,moduleCode,onSaved,...props}:{role:RoleInfo;moduleCode:string;onSaved:()=>void}&AdminProps) {
  const result=useResource<CeilingPermission[]>(props,`/vai-tro/${role.roleCode}/phan-he/${moduleCode}/quyen`);
  const [allowed,setAllowed]=useState<string[]>([]),[confirm,setConfirm]=useState(false);
  useEffect(()=>{if(result.data)setAllowed(result.data.filter(p=>p.granted).map(p=>p.permissionCode));},[result.data]);
  if(!result.data)return <ResourceState {...result}/>;
  const changed=allowed.length!==result.data.filter(p=>p.granted).length || result.data.some(p=>p.granted!==allowed.includes(p.permissionCode));
  return <div className="az-card-body az-form-stack">
    {!role.active&&<Banner title="Vai trò đang tắt khẩn cấp" tone="warning">Bạn có thể chuẩn bị template, nhưng quyền chưa có hiệu lực cho đến khi vai trò được bật lại.</Banner>}
    <div className="az-section-heading"><span className="az-help">{allowed.length}/{result.data.length} quyền trong template</span><Button size="sm" variant="primary" disabled={!changed} onClick={()=>setConfirm(true)}>Lưu ma trận</Button></div>
    {result.data.some(p=>p.defaultDenied)&&<p className="az-help">Chặn mặc định áp dụng khi tạo lượt cấp mới; quyền vẫn thuộc trần và template vai trò.</p>}
    {result.data.length?<PermissionChoices permissions={result.data} allowed={allowed} onChange={setAllowed} defaultHints/>:<p className="az-empty-note">Không có binding cho cặp vai trò và phân hệ này. Không thể cấp thêm ngoài trần.</p>}
    {confirm&&<ConfirmMutation {...props} confirmation={{title:'Xác nhận cập nhật ma trận quyền',description:<><p>Áp dụng tức thì cho mọi tài khoản giữ vai trò <strong>{role.name}</strong> trên <strong>{MODULE_LABELS[moduleCode]}</strong>.</p><p>Template phân hệ khác và các dấu bỏ tích riêng, kể cả dấu cũ ngoài template, được giữ nguyên.</p></>,request:{method:'PUT',path:`/vai-tro/${role.roleCode}/phan-he/${moduleCode}/quyen`,headers:{'If-Match':readHeader(result.headers,'etag')!}},body:{permissionCodes:allowed}}} onClose={()=>setConfirm(false)} onSaved={()=>{setConfirm(false);result.reload();onSaved();}} onReload={()=>{setConfirm(false);result.reload();}}/>}
  </div>;
}
