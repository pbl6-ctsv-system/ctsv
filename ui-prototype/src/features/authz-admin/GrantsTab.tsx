import { useState } from 'react';
import { Banner, Button, Card, FilterBar, Input, Modal, Select, StateView, Table } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { query, useResource } from './api.ts';
import type { Collection, EffectiveAccount, GrantInfo, RoleInfo, UserOption } from './types.ts';
import { GrantStatusBadge, MODULE_LABELS, Pager, PermissionList, ResourceState, ROLE_LABELS } from './common.tsx';
import { CreateGrantModal } from './CreateGrantModal.tsx';
import { GrantDetailModal } from './GrantDetailModal.tsx';
const emptyFilter={userId:'',roleCode:'',moduleCode:'',status:'',keyword:''};
export function GrantsTab(props:AdminProps) {
  const [draft,setDraft]=useState(emptyFilter),[filter,setFilter]=useState(emptyFilter),[page,setPage]=useState(0),[creating,setCreating]=useState(false),[selected,setSelected]=useState(''),[lookup,setLookup]=useState(false),[notice,setNotice]=useState('');
  const list=useResource<Collection<GrantInfo>>(props,'/cap-quyen?'+query({...filter,page,size:8}));
  const users=useResource<Collection<UserOption>>(props,'/nguoi-dung?size=100'),roles=useResource<RoleInfo[]>(props,'/vai-tro');
  const field=(name:keyof typeof draft,value:string)=>setDraft(prev=>({...prev,[name]:value}));
  const saved=()=>{list.reload();setNotice('Đã lưu thay đổi quyền. Danh sách được tải lại theo dữ liệu hiện hành.');};
  return <div className="az-tab-stack">
    {notice&&<Banner title={notice} tone="success" action={<Button variant="ghost" size="sm" onClick={()=>setNotice('')}>Đóng</Button>}/>}
    <Card title="Lượt cấp quyền" description="Quản lý thời hạn và các quyền bị bỏ tích riêng cho từng tài khoản." action={<div className="az-actions"><Button size="sm" icon="scan-search" disabled={!users.data} onClick={()=>setLookup(true)}>Đối soát hiệu lực</Button>{list.data?.allowedActions.includes('create')&&<Button variant="primary" size="sm" icon="plus" disabled={!users.data||!roles.data} onClick={()=>setCreating(true)}>Cấp quyền mới</Button>}</div>}>
      <FilterBar onSubmit={event=>{event.preventDefault();setFilter(draft);setPage(0);}}>
        <Select label="Tài khoản" value={draft.userId} onChange={e=>field('userId',e.target.value)}><option value="">Tất cả tài khoản</option>{users.data?.items.map(u=><option key={u.userId} value={u.userId}>{u.username}</option>)}</Select>
        <Select label="Vai trò" value={draft.roleCode} onChange={e=>field('roleCode',e.target.value)}><option value="">Tất cả vai trò</option>{roles.data?.filter(r=>r.assignmentType==='GAN_TRUC_TIEP').map(r=><option key={r.roleCode} value={r.roleCode}>{r.name}</option>)}</Select>
        <Select label="Phân hệ" value={draft.moduleCode} onChange={e=>field('moduleCode',e.target.value)}><option value="">Tất cả phân hệ</option>{Object.entries(MODULE_LABELS).map(([code,name])=><option key={code} value={code}>{name}</option>)}</Select>
        <Select label="Trạng thái" value={draft.status} onChange={e=>field('status',e.target.value)}><option value="">Tất cả trạng thái</option><option value="ACTIVE">Đang hiệu lực</option><option value="SCHEDULED">Hẹn giờ</option><option value="ENDED">Đã kết thúc</option></Select>
        <Input label="Từ khóa" type="search" placeholder="Tên hoặc mã tài khoản" value={draft.keyword} onChange={e=>field('keyword',e.target.value)}/>
        <Button type="submit" size="sm" icon="filter">Lọc</Button><Button size="sm" variant="ghost" onClick={()=>{setDraft(emptyFilter);setFilter(emptyFilter);setPage(0);}}>Xóa lọc</Button>
      </FilterBar>
      {list.data?list.data.items.length?<><Table caption="Danh sách lượt cấp quyền" rows={list.data.items} rowKey={g=>g.grantId} columns={[
        {key:'account',label:'Tài khoản',render:g=><div className="az-cell-stack"><strong>{g.displayName}</strong><span>{g.username} · #{g.grantId}</span></div>},
        {key:'role',label:'Vai trò / Phân hệ',render:g=><div className="az-cell-stack"><strong>{ROLE_LABELS[g.roleCode]}</strong><span>{MODULE_LABELS[g.moduleCode]}</span></div>},
        {key:'period',label:'Thời hạn',render:g=><div className="az-cell-stack"><span>Từ {new Date(g.effectiveFrom).toLocaleDateString('vi-VN')}</span><span>{g.effectiveTo?'Đến '+new Date(g.effectiveTo).toLocaleDateString('vi-VN'):'Không giới hạn'}</span></div>},
        {key:'state',label:'Hiệu lực',render:g=><GrantStatusBadge status={g.effectiveBreakdown.grantStatus}/>},
        {key:'open',label:'Thao tác',render:g=><Button size="sm" variant="ghost" aria-label={`Chi tiết lượt cấp ${g.grantId} của ${g.username}`} onClick={()=>setSelected(g.grantId)}>Chi tiết</Button>},
      ]}/><Pager page={list.data.page} onPage={setPage}/></>:<StateView state="empty" title="Chưa có lượt cấp phù hợp" detail="Thử điều chỉnh bộ lọc hoặc cấp quyền mới cho tài khoản."/>:<ResourceState {...list}/>}
    </Card>
    {(users.error||roles.error)&&<Banner tone="danger" title="Không tải được danh mục hỗ trợ" action={<Button size="sm" onClick={()=>{users.reload();roles.reload();}}>Thử lại</Button>}/>}
    {creating&&users.data&&roles.data&&<CreateGrantModal {...props} users={users.data.items} roles={roles.data} onClose={()=>setCreating(false)} onSaved={()=>{setCreating(false);saved();}}/>}
    {selected&&<GrantDetailModal {...props} grantId={selected} onClose={()=>setSelected('')} onSaved={saved}/>}
    {lookup&&users.data&&<EffectiveModal {...props} users={users.data.items} initialUser={filter.userId||'100'} onClose={()=>setLookup(false)}/>}
  </div>;
}
function EffectiveModal({users,initialUser,onClose,...props}:{users:UserOption[];initialUser:string;onClose:()=>void}&AdminProps) {
  const [userId,setUserId]=useState(initialUser);const result=useResource<EffectiveAccount>(props,`/nguoi-dung/${userId}/hieu-luc`);
  return <Modal open size="lg" title="Đối soát quyền hiệu lực tài khoản" onClose={onClose} footer={<Button onClick={onClose}>Đóng</Button>}>
    <div className="az-form-stack"><Select label="Tài khoản đối soát" value={userId} onChange={e=>setUserId(e.target.value)}>{users.map(u=><option key={u.userId} value={u.userId}>{u.username} · {u.displayName}</option>)}</Select>
      {result.data?<><Card title="Quyền nền tảng"><PermissionList codes={result.data.platformPermissions}/></Card><section className="az-section"><h3>Quyền quản lý theo phân hệ</h3>{Object.entries(result.data.managementPermissions).length?<div className="az-breakdown-grid">{Object.entries(result.data.managementPermissions).map(([module,codes])=><Card key={module} title={MODULE_LABELS[module]}><PermissionList codes={codes!}/></Card>)}</div>:<p className="az-empty-note">Không có quyền quản lý phân hệ từ lượt cấp trực tiếp.</p>}</section></>:<ResourceState {...result}/>}
    </div>
  </Modal>;
}
