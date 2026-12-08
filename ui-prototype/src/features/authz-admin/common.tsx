import { useState } from 'react';
import type { ReactNode } from 'react';
import { ApiError, validateReason } from '../../shared/api/ApiClient.ts';
import type { ApiRequest } from '../../shared/api/ApiClient.ts';
import { Badge, Banner, Button, CheckboxRow, Modal, ReasonField, StateView } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { useCommand } from './api.ts';
import type { CeilingPermission, Collection, GrantStatus } from './types.ts';
export const ROLE_LABELS:Record<string,string>={admin_ctsv:'Quản trị CTSV',pho_hieu_truong:'Phó Hiệu trưởng',pho_truong_phong:'Phó Trưởng phòng',cv_ctsv:'Chuyên viên CTSV',khoa:'Đại diện Khoa',gvcn:'GVCN',lop_truong:'Lớp trưởng',sinh_vien:'Sinh viên'};
export const MODULE_LABELS:Record<string,string>={CTSV:'Nền tảng CTSV',DRL:'Điểm rèn luyện',MGHP:'Miễn giảm học phí',HOC_BONG:'Học bổng',SHCN:'Sinh hoạt công dân'};
export function permissionLabel(code:string) {
  const exact:Record<string,string>={'ctsv.roles.manage':'Quản trị phân quyền','ctsv.sync.manage':'Quản trị đồng bộ','ctsv.student.read':'Tra cứu sinh viên','ctsv.foundation.verify':'Xác minh dữ liệu nền','ctsv.files.uploadDocument':'Tải văn bản','ctsv.files.uploadEvidence':'Nộp minh chứng','drl.signing.reconcile':'Đối soát ký số C9','drl.approval.read':'Xem gói hồ sơ duyệt'};
  const suffix:Record<string,string>={'config.manage':'Quản lý cấu hình','round.manage':'Quản lý đợt','round.read':'Xem tiến độ đợt','record.review':'Xét duyệt hồ sơ','record.adjust':'Điều chỉnh điểm','decision.manage':'Quản lý quyết định','round.approve':'Duyệt và công bố','unit.read':'Xem phạm vi đơn vị','unit.manage':'Quản lý đơn vị','class.read':'Xem phạm vi lớp','class.manage':'Quản lý lớp','signing.sign':'Ký số','self.read':'Xem hồ sơ cá nhân','self.interact':'Tác nghiệp cá nhân'};
  return exact[code] ?? suffix[code.split('.').slice(1).join('.')] ?? code;
}
export function GrantStatusBadge({status}:{status:GrantStatus}) {return <Badge tone={status==='ACTIVE'?'success':status==='SCHEDULED'?'warning':'history'}>{status==='ACTIVE'?'Đang hiệu lực':status==='SCHEDULED'?'Chưa tới thời gian hiệu lực':'Đã kết thúc'}</Badge>;}
export function ErrorNotice({error,onReload}:{error:Error|null;onReload?:()=>void}) {
  if(!error)return null;
  const conflict=error instanceof ApiError && error.problem.status===412;
  return <Banner tone="danger" title={error.message} action={conflict&&onReload?<Button size="sm" onClick={onReload}>Tải lại bản mới nhất</Button>:undefined} />;
}
export function ResourceState({loading,error,reload}:{loading:boolean;error:Error|null;reload:()=>void}) {
  const status=error instanceof ApiError?error.problem.status:0;
  return <StateView state={loading?'loading':status===403?'forbidden':status===404?'not_found':'error'} detail={error?.message} onRetry={!loading && status!==403 && status!==404?reload:undefined} />;
}
export function PermissionChoices({permissions,allowed,onChange,disabled=false,defaultHints=false}:{permissions:CeilingPermission[];allowed:string[];onChange:(codes:string[])=>void;disabled?:boolean;defaultHints?:boolean}) {
  return <div className="az-permission-list">{permissions.map(p=><CheckboxRow key={p.permissionCode} label={permissionLabel(p.permissionCode)}
    description={<><code>{p.permissionCode}</code>{!p.granted && <span> · Chưa có trong template hiện tại</span>}</>}
    checked={allowed.includes(p.permissionCode)} disabled={disabled||p.locked} onChange={checked=>onChange(checked?[...new Set([...allowed,p.permissionCode])]:allowed.filter(code=>code!==p.permissionCode))}
    adornment={p.locked?<Badge icon="lock-keyhole">Bắt buộc</Badge>:!p.permissionActive?<Badge tone="danger">Tắt khẩn cấp</Badge>:defaultHints&&p.defaultDenied?<Badge tone="warning">Chặn mặc định</Badge>:undefined} />)}</div>;
}
export function PermissionList({codes,empty='Không có quyền trong nhóm này'}:{codes:string[];empty?:string}) {
  return codes.length?<ul className="az-code-list">{codes.map(code=><li key={code}><strong>{permissionLabel(code)}</strong><code>{code}</code></li>)}</ul>:<p className="az-empty-note">{empty}</p>;
}
export function Pager<T>({page,onPage}:{page:Collection<T>['page'];onPage:(page:number)=>void}) {
  return <div className="az-pager"><span>{page.totalElements} bản ghi · Trang {page.number+1}/{Math.max(1,page.totalPages)}</span><div><Button size="sm" icon="chevron-left" disabled={page.number===0} onClick={()=>onPage(page.number-1)}>Trước</Button><Button size="sm" icon="chevron-right" disabled={page.number+1>=page.totalPages} onClick={()=>onPage(page.number+1)}>Sau</Button></div></div>;
}
export interface Confirmation { title:string;description:ReactNode;request:Omit<ApiRequest,'body'|'contextPath'>;body:Record<string,unknown> }
export function ConfirmMutation({api,contextPath,confirmation,onClose,onSaved,onReload}:{confirmation:Confirmation;onClose:()=>void;onSaved:()=>void;onReload?:()=>void}&AdminProps) {
  const [reason,setReason]=useState(''),[reasonError,setReasonError]=useState('');
  const command=useCommand({api,contextPath});
  async function submit(event:React.SubmitEvent<HTMLFormElement>) {
    event.preventDefault();const error=validateReason(reason);setReasonError(error);
    if(error){event.currentTarget.querySelector('textarea')?.focus();return;}
    const response=await command.run({...confirmation.request,body:{...confirmation.body,reason:reason.trim()}});
    if(response)onSaved();
  }
  return <Modal open title={confirmation.title} onClose={()=>{if(!command.busy)onClose();}} footer={<><Button disabled={command.busy} onClick={onClose}>Hủy</Button><Button type="submit" form="authz-confirm" variant="primary" loading={command.busy}>Xác nhận thay đổi</Button></>}>
    <form id="authz-confirm" className="az-form-stack" onSubmit={submit} noValidate><div className="az-confirm-description">{confirmation.description}</div><ErrorNotice error={command.error} onReload={onReload}/><ReasonField value={reason} onChange={setReason} error={reasonError||command.fieldError('reason')} disabled={command.busy}/></form>
  </Modal>;
}
