import { useEffect, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import { createIdempotencyKey, validateReason } from '../../shared/api/ApiClient.ts';
import { Banner, Button, CheckboxRow, Input, Modal, ReasonField, Select } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { dateWindowError, localDate, useCommand, useResource, utcDate } from './api.ts';
import type { CeilingPermission, GrantInfo, RoleCode, RoleInfo, UserOption } from './types.ts';
import { ErrorNotice, MODULE_LABELS, PermissionChoices, ResourceState } from './common.tsx';
export function CreateGrantModal({api,contextPath,users,roles,onClose,onSaved}:{users:UserOption[];roles:RoleInfo[];onClose:()=>void;onSaved:()=>void}&AdminProps) {
  const [userId,setUserId]=useState(''),[roleCode,setRole]=useState<RoleCode>('cv_ctsv'),[moduleCode,setModule]=useState('DRL');
  const [from,setFrom]=useState(()=>localDate(new Date(Date.now()-60000).toISOString())),[to,setTo]=useState(''),[unlimited,setUnlimited]=useState(true);
  const [allowed,setAllowed]=useState<string[]>([]),[reason,setReason]=useState(''),[errors,setErrors]=useState<Record<string,string>>({});
  const selected=users.find(u=>u.userId===userId),role=roles.find(r=>r.roleCode===roleCode);
  const ceiling=useResource<CeilingPermission[]>({api,contextPath},`/vai-tro/${roleCode}/phan-he/${moduleCode}/quyen`);
  const command=useCommand({api,contextPath}),intent=useRef<{body:string;key:string}|null>(null);
  useEffect(()=>{if(ceiling.data)setAllowed(ceiling.data.filter(p=>(p.granted&&!p.defaultDenied)||p.locked).map(p=>p.permissionCode));},[ceiling.data]);
  async function submit(event:FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const rangeError=dateWindowError(from,to,unlimited),invalidFrom=!from||!Number.isFinite(Date.parse(from));
    const next={userId:userId?'':'Vui lòng chọn tài khoản.',effectiveFrom:invalidFrom?rangeError:'',effectiveTo:invalidFrom?'':rangeError,reason:validateReason(reason)};setErrors(next);
    const first=Object.entries(next).find(([,message])=>Boolean(message));
    if(first){(event.currentTarget.elements.namedItem(first[0]) as HTMLElement|null)?.focus();return;}
    if(!ceiling.data)return;
    const body={userId,roleCode,moduleCode,effectiveFrom:utcDate(from),effectiveTo:unlimited?null:utcDate(to),deniedPermissionCodes:ceiling.data.filter(p=>!allowed.includes(p.permissionCode)).map(p=>p.permissionCode),reason:reason.trim()};
    const fingerprint=JSON.stringify(body);if(intent.current?.body!==fingerprint)intent.current={body:fingerprint,key:createIdempotencyKey()};
    const result=await command.run<GrantInfo>({method:'POST',path:'/cap-quyen',body,headers:{'Idempotency-Key':intent.current.key}});
    if(result)onSaved();
  }
  return <Modal open size="lg" title="Cấp quyền mới" onClose={()=>{if(!command.busy)onClose();}} footer={<><Button disabled={command.busy} onClick={onClose}>Hủy</Button><Button form="create-grant" type="submit" variant="primary" loading={command.busy} disabled={ceiling.loading||Boolean(ceiling.error)}>Xác nhận cấp quyền</Button></>}>
    <form id="create-grant" className="az-form-stack" noValidate onSubmit={submit}>
      <Banner title="Cấp quyền và ghi nhận các mục bỏ tích trong cùng một thao tác">Quyền có hiệu lực theo thời gian được chọn. Các thay đổi được lưu vào nhật ký.</Banner>
      <ErrorNotice error={command.error}/>
      <fieldset disabled={command.busy} className="az-fieldset"><legend className="sr-only">Tài khoản và phạm vi cấp quyền</legend><div className="az-form-grid">
        <Select name="userId" label="Tài khoản được cấp" value={userId} onChange={e=>setUserId(e.target.value)} error={errors.userId||command.fieldError('userId')} hint={selected?`Định danh cán bộ: ${selected.staffId ?? 'Chưa có'}${!selected.active?' · Tài khoản đã khóa':''}`:'Chọn tài khoản để xem định danh cán bộ.'}>
          <option value="">Chọn tài khoản</option>{users.map(u=><option key={u.userId} value={u.userId}>{u.username} · {u.displayName}</option>)}</Select>
        <Select label="Vai trò" value={roleCode} onChange={e=>{const next=e.target.value as RoleCode;setRole(next);setModule(next==='admin_ctsv'?'CTSV':moduleCode==='CTSV'?'DRL':moduleCode);}} error={command.fieldError('roleCode')}>
          {roles.filter(r=>r.assignmentType==='GAN_TRUC_TIEP').map(r=><option key={r.roleCode} value={r.roleCode}>{r.name}</option>)}</Select>
        <Select label="Phân hệ áp dụng" value={moduleCode} disabled={roleCode==='admin_ctsv'} onChange={e=>setModule(e.target.value)} hint={roleCode==='admin_ctsv'?'Quản trị CTSV không yêu cầu định danh cán bộ.':'Vai trò nghiệp vụ yêu cầu định danh cán bộ.'}>
          {(role?.supportedModuleCodes ?? ['DRL']).map(m=><option key={m} value={m}>{MODULE_LABELS[m]}</option>)}</Select>
        <Input name="effectiveFrom" label="Bắt đầu hiệu lực" type="datetime-local" value={from} onChange={e=>setFrom(e.target.value)} error={errors.effectiveFrom||command.fieldError('effectiveFrom')} />
        <Input name="effectiveTo" label="Kết thúc hiệu lực" type="datetime-local" value={to} disabled={unlimited} onChange={e=>setTo(e.target.value)} error={errors.effectiveTo||command.fieldError('effectiveTo')} />
        <div className="az-check-align"><CheckboxRow label="Không giới hạn thời gian" checked={unlimited} onChange={v=>{setUnlimited(v);if(v)setTo('');}} /></div>
      </div></fieldset>
      <section className="az-section"><div className="az-section-heading"><h3>Quyền được giao</h3><span>{allowed.length}/{ceiling.data?.length ?? 0} quyền được chọn</span></div><p className="az-help">Bỏ tích để chặn riêng tài khoản này. Quyền đối soát C9 được bỏ tích mặc định và chỉ mở khi được giao tường minh.</p>
        {ceiling.data?<PermissionChoices permissions={ceiling.data} allowed={allowed} onChange={setAllowed} disabled={command.busy} defaultHints/>:<ResourceState {...ceiling}/>}
      </section>
      <ReasonField value={reason} onChange={setReason} error={errors.reason||command.fieldError('reason')} disabled={command.busy}/>
    </form>
  </Modal>;
}
