import { useState } from 'react';
import { Button, Card, FilterBar, Input, Modal, Select, StateView, Table } from '../../shared/ui/index.tsx';
import type { AdminProps } from './api.ts';
import { localDate, query, useResource, utcDate } from './api.ts';
import type { AuditEntry, Collection, UserOption } from './types.ts';
import { Pager, ResourceState } from './common.tsx';
export function AuditTab(props:AdminProps) {
  const [draft,setDraft]=useState(()=>({actorUserId:'',targetType:'',targetId:'',from:localDate(new Date(Date.now()-30*86400000).toISOString()),to:localDate(new Date(Date.now()+60000).toISOString())}));
  const [filter,setFilter]=useState(()=>({...draft,from:utcDate(draft.from),to:utcDate(draft.to)})),[page,setPage]=useState(0),[dateError,setDateError]=useState(''),[selected,setSelected]=useState<AuditEntry|null>(null);
  const logs=useResource<Collection<AuditEntry>>(props,'/nhat-ky?'+query({...filter,page,size:8})),users=useResource<Collection<UserOption>>(props,'/nguoi-dung?size=100');
  const field=(name:keyof typeof draft,value:string)=>setDraft(prev=>({...prev,[name]:value}));
  function apply(event:React.FormEvent<HTMLFormElement>) {
    event.preventDefault();const from=Date.parse(draft.from),to=Date.parse(draft.to);
    if(!Number.isFinite(from)||!Number.isFinite(to)||from>to||to-from>90*86400000){setDateError('Khoảng tra cứu phải đúng thứ tự và không quá 90 ngày.');return;}
    setDateError('');setFilter({...draft,from:utcDate(draft.from),to:utcDate(draft.to)});setPage(0);
  }
  return <Card title="Nhật ký phân quyền" description="Theo dõi thay đổi và lý do thực hiện. Dữ liệu chỉ đọc.">
    <FilterBar onSubmit={apply}>
      <Select label="Người thực hiện" value={draft.actorUserId} onChange={e=>field('actorUserId',e.target.value)}><option value="">Tất cả</option>{users.data?.items.map(u=><option key={u.userId} value={u.userId}>{u.username}</option>)}</Select>
      <Select label="Loại đối tượng" value={draft.targetType} onChange={e=>field('targetType',e.target.value)}><option value="">Tất cả</option><option value="GRANT">Lượt cấp quyền</option><option value="ROLE_TEMPLATE">Template vai trò</option><option value="ROLE">Vai trò</option><option value="PERMISSION">Mã quyền</option></Select>
      <Input label="Mã đối tượng" value={draft.targetId} onChange={e=>field('targetId',e.target.value)} placeholder="ID hoặc mã quyền"/>
      <Input label="Từ thời điểm" type="datetime-local" value={draft.from} onChange={e=>field('from',e.target.value)}/>
      <Input label="Đến thời điểm" type="datetime-local" value={draft.to} onChange={e=>field('to',e.target.value)} error={dateError}/>
      <Button type="submit" size="sm" icon="filter">Tra cứu</Button>
    </FilterBar>
    {logs.data?logs.data.items.length?<><Table caption="Nhật ký thay đổi phân quyền" rows={logs.data.items} rowKey={e=>e.id} columns={[
      {key:'time',label:'Thời điểm / Người thực hiện',render:e=><div className="az-cell-stack"><strong>{new Date(e.createdAt).toLocaleString('vi-VN')}</strong><span>{users.data?.items.find(u=>u.userId===e.actorUserId)?.username ?? e.actorUserId}</span></div>},
      {key:'target',label:'Đối tượng',render:e=><div className="az-cell-stack"><strong>{e.targetType}</strong><code>{e.targetId}</code></div>},
      {key:'action',label:'Hành động / Lý do',render:e=><div className="az-cell-stack"><strong>{e.action}</strong><span className="az-reason-cell">{e.reason}</span></div>},
      {key:'correlation',label:'Mã truy vết',render:e=><code className="az-correlation">{e.correlationId}</code>},
      {key:'open',label:'Đối chiếu',render:e=><Button size="sm" variant="ghost" onClick={()=>setSelected(e)}>Xem chi tiết</Button>},
    ]}/><Pager page={logs.data.page} onPage={setPage}/></>:<StateView state="empty" title="Chưa có nhật ký phù hợp" detail="Thử thay đổi đối tượng hoặc khoảng thời gian tra cứu."/>:<ResourceState {...logs}/>}
    {selected&&<Modal open size="lg" title="Đối chiếu thay đổi phân quyền" onClose={()=>setSelected(null)} footer={<Button onClick={()=>setSelected(null)}>Đóng</Button>}>
      <div className="az-form-stack"><dl className="az-definition"><div><dt>Người thực hiện</dt><dd>{users.data?.items.find(u=>u.userId===selected.actorUserId)?.username ?? selected.actorUserId}</dd></div><div><dt>Đối tượng</dt><dd>{selected.targetType} · {selected.targetId}</dd></div><div><dt>Lý do</dt><dd>{selected.reason}</dd></div><div><dt>Mã truy vết</dt><dd><code>{selected.correlationId}</code></dd></div></dl>
        <div className="az-snapshot-comparison"><section><h3>Trước thay đổi</h3><pre>{JSON.stringify(selected.beforeSnapshot,null,2)}</pre></section><section><h3>Sau thay đổi</h3><pre>{JSON.stringify(selected.afterSnapshot,null,2)}</pre></section></div>
      </div>
    </Modal>}
  </Card>;
}
