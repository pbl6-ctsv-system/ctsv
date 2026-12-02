import { useEffect, useRef, useState } from 'react';
import { readHeader } from '../../shared/api/ApiClient.ts';
import { Badge, Banner, Button, Card, CheckboxRow, Input, Modal } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { dateWindowError, localDate, useResource, utcDate } from './api.ts';
import type { CeilingPermission, GrantInfo } from './types.ts';
import { ConfirmMutation, GrantStatusBadge, MODULE_LABELS, PermissionChoices, PermissionList, ResourceState, ROLE_LABELS } from './common.tsx';
import type { Confirmation } from './common.tsx';
export function GrantDetailModal({api,contextPath,grantId,onClose,onSaved}:{grantId:string;onClose:()=>void;onSaved:()=>void}&AdminProps) {
  const detail=useResource<GrantInfo>({api,contextPath},`/cap-quyen/${grantId}`),grant=detail.data;
  const [from,setFrom]=useState(''),[to,setTo]=useState(''),[unlimited,setUnlimited]=useState(true),[allowed,setAllowed]=useState<string[]>([]),[dateError,setDateError]=useState('');
  const [confirmation,setConfirmation]=useState<Confirmation|null>(null);
  useEffect(()=>{if(grant){setFrom(localDate(grant.effectiveFrom));setTo(grant.effectiveTo?localDate(grant.effectiveTo):'');setUnlimited(grant.effectiveTo===null);setDateError('');}},[grant]);
  return <Modal open size="lg" title="Chi tiết lượt cấp quyền" onClose={()=>{if(!confirmation)onClose();}} footer={<Button disabled={Boolean(confirmation)} onClick={onClose}>Đóng</Button>}>
    {!grant?<ResourceState {...detail}/>:<GrantContent {...{api,contextPath,grant,from,to,unlimited,allowed,setFrom,setTo,setUnlimited,setAllowed,dateError,setDateError,confirmation,setConfirmation}} etag={readHeader(detail.headers,'etag')!} onReload={()=>{setConfirmation(null);detail.reload();}} onSaved={()=>{setConfirmation(null);detail.reload();onSaved();}}/>}
  </Modal>;
}
interface ContentProps extends AdminProps {
 grant:GrantInfo;from:string;to:string;unlimited:boolean;allowed:string[];setFrom:(v:string)=>void;setTo:(v:string)=>void;setUnlimited:(v:boolean)=>void;setAllowed:(v:string[])=>void;dateError:string;setDateError:(v:string)=>void;confirmation:Confirmation|null;setConfirmation:(v:Confirmation|null)=>void;etag:string;onReload:()=>void;onSaved:()=>void;
}
function GrantContent(p:ContentProps) {
  const {api,contextPath,grant,from,to,unlimited,setFrom,setTo,setUnlimited,allowed,setAllowed,confirmation,setConfirmation}=p;
  const editor=useRef<HTMLDivElement>(null);
  const matrix=useResource<CeilingPermission[]>({api,contextPath},`/vai-tro/${grant.roleCode}/phan-he/${grant.moduleCode}/quyen`);
  const breakdown=grant.effectiveBreakdown,ended=breakdown.grantStatus==='ENDED',scheduled=breakdown.grantStatus==='SCHEDULED';
  useEffect(()=>{if(matrix.data){const denied=[...breakdown.deniedPermissions,...breakdown.inactiveDeniedPermissions];setAllowed(matrix.data.filter(x=>!denied.includes(x.permissionCode)).map(x=>x.permissionCode));}},[matrix.data,breakdown,setAllowed]);
  function confirmDate() {
    const error=dateWindowError(from,to,unlimited);p.setDateError(error);if(error){editor.current?.querySelector<HTMLInputElement>(!from?'input[name=effectiveFrom]':'input[name=effectiveTo]')?.focus();return;}
    setConfirmation({title:'Xác nhận thay đổi thời hạn',description:<p>Thay đổi thời hạn của <strong>{grant.username}</strong> trên {MODULE_LABELS[grant.moduleCode]}. Ngày bắt đầu của lượt đang hiệu lực được giữ nguyên.</p>,request:{method:'PATCH',path:`/cap-quyen/${grant.grantId}`,headers:{'If-Match':p.etag}},body:{...(scheduled?{effectiveFrom:utcDate(from)}:{}),...(unlimited?{clearEffectiveTo:true}:{effectiveTo:utcDate(to)})}});
  }
  return <div ref={editor} className="az-form-stack">
    <div className="az-grant-identity"><div><h3>{grant.displayName}</h3><p>{grant.username} · {ROLE_LABELS[grant.roleCode]} · {MODULE_LABELS[grant.moduleCode]}</p></div><GrantStatusBadge status={breakdown.grantStatus}/></div>
    {ended?<Banner tone="history" title="Lượt cấp đã kết thúc · Chỉ đọc">Lượt cấp đã kết thúc không thể mở lại; hãy tạo lượt cấp mới.</Banner>:scheduled?<Banner tone="warning" title="Chưa tới thời gian hiệu lực">Quyền dự kiến được hiển thị để đối chiếu. Tài khoản chưa nhận quyền từ lượt cấp này.</Banner>:null}
    <section className="az-section"><div className="az-section-heading"><h3>Thời gian hiệu lực</h3>{!ended&&<Button size="sm" onClick={confirmDate}>Lưu thời hạn</Button>}</div>
      {ended?<dl className="az-definition"><div><dt>Bắt đầu</dt><dd>{new Date(grant.effectiveFrom).toLocaleString('vi-VN')}</dd></div><div><dt>Kết thúc</dt><dd>{grant.effectiveTo?new Date(grant.effectiveTo).toLocaleString('vi-VN'):'Không giới hạn'}</dd></div></dl>:<div className="az-form-grid">
        <Input name="effectiveFrom" error={!from?p.dateError:undefined} label="Bắt đầu hiệu lực" type="datetime-local" value={from} disabled={!scheduled} onChange={e=>setFrom(e.target.value)} hint={!scheduled?'Không thể sửa ngày bắt đầu của lượt đang hiệu lực.':undefined}/>
        <Input name="effectiveTo" label="Kết thúc hiệu lực" type="datetime-local" value={to} disabled={unlimited} onChange={e=>setTo(e.target.value)} error={from?p.dateError:undefined}/>
        <CheckboxRow label="Không giới hạn thời gian" checked={unlimited} onChange={v=>{setUnlimited(v);if(v)setTo('');}}/>
      </div>}
    </section>
    <div className="az-breakdown-grid">
      <Card title={scheduled?'Quyền dự kiến':'Quyền đang hiệu lực'} action={<Badge tone={scheduled?'warning':'success'}>{String((scheduled?breakdown.projectedPermissions:breakdown.effectivePermissions).length)}</Badge>}><PermissionList codes={scheduled?breakdown.projectedPermissions:breakdown.effectivePermissions}/></Card>
      <Card title="Bỏ tích riêng" action={<Badge tone="warning">{String(breakdown.deniedPermissions.length)}</Badge>}><PermissionList codes={breakdown.deniedPermissions}/></Card>
      <Card title="Đang tắt khẩn cấp" action={<Badge tone="danger">{String(breakdown.killSwitchedPermissions.length)}</Badge>}><PermissionList codes={breakdown.killSwitchedPermissions}/></Card>
      <Card title="Dấu bỏ tích ngoài template" action={<Badge tone="history">{String(breakdown.inactiveDeniedPermissions.length)}</Badge>}><p className="az-card-note">Giữ nguyên để quyền không tự mở lại khi template được khôi phục.</p><PermissionList codes={breakdown.inactiveDeniedPermissions}/></Card>
    </div>
    <details className="az-template-detail"><summary>Template hiện tại ({breakdown.templatePermissions.length} quyền)</summary><PermissionList codes={breakdown.templatePermissions}/></details>
    {!ended&&<section className="az-section"><div className="az-section-heading"><h3>Điều chỉnh các mục bỏ tích</h3><Button size="sm" disabled={!matrix.data} onClick={()=>setConfirmation({title:'Xác nhận thay đổi bỏ tích',description:<p>Thay đổi các quyền bị chặn riêng của <strong>{grant.username}</strong>. Các dấu bỏ tích ngoài template được giữ nếu bạn chưa chủ động đổi.</p>,request:{method:'PUT',path:`/cap-quyen/${grant.grantId}/ngoai-le-chan`,headers:{'If-Match':p.etag}},body:{deniedPermissionCodes:matrix.data!.filter(x=>!allowed.includes(x.permissionCode)).map(x=>x.permissionCode)}})}>Lưu bỏ tích</Button></div>
      <p className="az-help">Mục được tích là quyền không bị chặn riêng. Hiệu lực vẫn phụ thuộc template, công tắc quyền và thời hạn.</p>
      {matrix.data?<PermissionChoices permissions={matrix.data} allowed={allowed} onChange={setAllowed}/>:<ResourceState {...matrix}/>}
    </section>}
    {!ended&&<div className="az-danger-zone"><div><strong>{scheduled?'Hủy lịch cấp':'Thu hồi lượt cấp'}</strong><p>{scheduled?'Đóng khoảng hiệu lực tại ngày bắt đầu.':'Kết thúc quyền từ thời điểm thu hồi, không đăng xuất tài khoản.'}</p></div><Button variant="danger" size="sm" onClick={()=>setConfirmation({title:scheduled?'Xác nhận hủy lịch cấp':'Xác nhận thu hồi quyền',description:<p>{scheduled?'Hủy lịch cấp':'Thu hồi lượt cấp'} của <strong>{grant.username}</strong> trên {MODULE_LABELS[grant.moduleCode]}. Lịch sử vẫn được giữ nguyên.</p>,request:{method:'POST',path:`/cap-quyen/${grant.grantId}/thu-hoi`,headers:{'If-Match':p.etag}},body:{}})}>{scheduled?'Hủy lịch cấp':'Thu hồi quyền'}</Button></div>}
    {confirmation&&<ConfirmMutation api={api} contextPath={contextPath} confirmation={confirmation} onClose={()=>setConfirmation(null)} onSaved={p.onSaved} onReload={p.onReload}/>}
  </div>;
}
