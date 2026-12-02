import { useState } from 'react';
import { Badge, Banner, Button, Card, Select, Table } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { query, useResource } from './api.ts';
import type { PermissionInfo, RoleInfo } from './types.ts';
import { ConfirmMutation, MODULE_LABELS, ResourceState } from './common.tsx';
export function KillSwitchTab(props:AdminProps) {
  const [namespace,setNamespace]=useState('CTSV'),[active,setActive]=useState(''),[notice,setNotice]=useState('');
  const roles=useResource<RoleInfo[]>(props,'/vai-tro'),permissions=useResource<PermissionInfo[]>(props,'/quyen?'+query({moduleCode:namespace,active}));
  const [target,setTarget]=useState<{kind:'role'|'permission';id:string;name:string;active:boolean;etag:string}|null>(null);
  return <div className="az-tab-stack">
    <Banner tone="warning" title="Thay đổi có hiệu lực ngay từ yêu cầu kế tiếp">Tắt khẩn cấp không xóa phân công hay các dấu bỏ tích, và không yêu cầu tài khoản đăng xuất.</Banner>
    {notice&&<Banner title={notice} tone="success" action={<Button size="sm" variant="ghost" onClick={()=>setNotice('')}>Đóng</Button>}/>}
    <div className="az-killswitch-layout">
      <Card title="Vai trò hệ thống" description="8 vai trò cố định và theo phân công.">
        {roles.data?<Table caption="Công tắc 8 vai trò" rows={roles.data} rowKey={r=>r.roleCode} columns={[
          {key:'role',label:'Vai trò',render:r=><div className="az-cell-stack"><strong>{r.name}</strong><code>{r.roleCode}</code>{r.protected&&<Badge icon="lock-keyhole">Bảo vệ</Badge>}</div>},
          {key:'status',label:'Trạng thái',render:r=><Badge tone={r.active?'success':'danger'}>{r.active?'Đang bật':'Đang tắt'}</Badge>},
          {key:'toggle',label:'Thao tác',render:r=><Button size="sm" disabled={r.protected} aria-label={`${r.active?'Tắt':'Bật'} vai trò ${r.name}`} onClick={()=>setTarget({kind:'role',id:r.roleCode,name:r.name,active:r.active,etag:r.etag})}>{r.protected?'Bảo vệ':r.active?'Tắt':'Bật'}</Button>},
        ]}/>:<ResourceState {...roles}/>}
      </Card>
      <Card title="Danh mục mã quyền" description="Chọn namespace để xem nhóm quyền cần vận hành." action={<div className="az-catalogue-filters"><Select label="Nhóm mã quyền" value={namespace} onChange={e=>setNamespace(e.target.value)}><option value="">Tất cả</option>{Object.entries(MODULE_LABELS).map(([code])=><option key={code} value={code}>{code}</option>)}</Select><Select label="Trạng thái mã quyền" value={active} onChange={e=>setActive(e.target.value)}><option value="">Tất cả</option><option value="true">Đang bật</option><option value="false">Đang tắt</option></Select></div>}>
        {permissions.data?<Table caption="Công tắc mã quyền" rows={permissions.data} rowKey={p=>p.permissionCode} columns={[
          {key:'permission',label:'Mã quyền',render:p=><div className="az-cell-stack"><strong>{p.name}</strong><code>{p.permissionCode}</code>{p.protected&&<Badge icon="lock-keyhole">Bảo vệ</Badge>}</div>},
          {key:'status',label:'Trạng thái',render:p=><Badge tone={p.active?'success':'danger'}>{p.active?'Đang bật':'Đang tắt'}</Badge>},
          {key:'toggle',label:'Thao tác',render:p=><Button size="sm" disabled={p.protected} aria-label={`${p.active?'Tắt':'Bật'} quyền ${p.permissionCode}`} onClick={()=>setTarget({kind:'permission',id:p.permissionCode,name:p.name,active:p.active,etag:p.etag})}>{p.protected?'Bảo vệ':p.active?'Tắt':'Bật'}</Button>},
        ]}/>:<ResourceState {...permissions}/>}
        {permissions.data?.length===0&&<p className="az-empty-note">Không có mã quyền phù hợp bộ lọc.</p>}
      </Card>
    </div>
    {target&&<ConfirmMutation {...props} confirmation={{title:`Xác nhận ${target.active?'tắt':'bật'} ${target.kind==='role'?'vai trò':'mã quyền'}`,description:<><p><strong>{target.name}</strong><br/><code>{target.id}</code></p><p>Thay đổi áp dụng ngay toàn hệ thống từ yêu cầu kế tiếp. Phân công và các dấu bỏ tích được giữ nguyên; người dùng không bị đăng xuất.</p></>,request:{method:'PATCH',path:`/${target.kind==='role'?'vai-tro':'quyen'}/${target.id}/trang-thai`,headers:{'If-Match':target.etag}},body:{active:!target.active}}} onClose={()=>setTarget(null)} onSaved={()=>{setNotice(`Đã ${target.active?'tắt':'bật'} ${target.name}.`);setTarget(null);roles.reload();permissions.reload();}} onReload={()=>{setTarget(null);roles.reload();permissions.reload();}}/>}
  </div>;
}
