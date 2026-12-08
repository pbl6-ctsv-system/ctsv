import { useState } from 'react';
import { Badge, Banner, Button, Modal, Select } from '../../shared/ui/index.tsx';
import { scopeLabel } from './Groups.tsx';
import type { SyncOverview, Scope } from './types.ts';
export function LaunchDialog({overview,busy,error,onClose,onPreview}:{overview:SyncOverview;busy:boolean;error:string;onClose:()=>void;onPreview:(scope:Scope,resourceCode?:string,retryId?:string)=>void}) {
  const retryable=overview.groups.filter(g=>g.allowedActions.includes('retry'));
  const [choice,setChoice]=useState<'ALL'|'DRL'|'RETRY'>(overview.allowedActions.includes('runAll')?'ALL':overview.allowedActions.includes('runDrl')?'DRL':'RETRY');
  const [retryId,setRetryId]=useState(retryable[0]?.groupId??'');
  const options=[{id:'ALL',title:'Toàn bộ CTSV',description:'26 tài nguyên · Tất cả các phân hệ',allowed:overview.allowedActions.includes('runAll'),count:'26'},{id:'DRL',title:'Gói ĐRL',description:'10 cốt lõi + 5 cha bắt buộc',allowed:overview.allowedActions.includes('runDrl'),count:'15'},{id:'RETRY',title:'Chạy lại phần chưa đạt',description:'Tạo gói mới theo phần còn lỗi hoặc bị bỏ qua',allowed:retryable.length>0,count:null}] as const;
  const selected=retryable.find(g=>g.groupId===retryId),allowed=options.find(o=>o.id===choice)?.allowed&&(choice!=='RETRY'||!!selected);
  return <Modal open title="Kích hoạt đồng bộ" onClose={()=>{if(!busy)onClose();}} footer={<><Button disabled={busy} onClick={onClose}>Hủy</Button><Button variant="primary" disabled={!allowed} loading={busy} onClick={()=>choice==='RETRY'?selected&&onPreview(selected.scope,undefined,selected.groupId):onPreview(choice)}>Xem kế hoạch</Button></>}>
    <div className="sy-launch-dialog">{error&&<Banner tone="danger" title={error}/>}<p className="sy-note">Chọn phạm vi. Bước tiếp theo hiển thị DAG, chế độ dự kiến và tác động trước khi chạy. Mã lần chạy được hệ thống tự tạo sau khi bạn xác nhận.</p><fieldset className="sy-scope-options"><legend>Phạm vi đồng bộ</legend>{options.map(o=><label key={o.id} className="sy-scope-option"><input type="radio" name="syncScope" value={o.id} checked={choice===o.id} disabled={!o.allowed||busy} onChange={()=>setChoice(o.id)}/><span><strong>{o.title}</strong><small>{o.allowed?o.description:'Chưa thể kích hoạt: phạm vi đang được giữ hoặc không còn phần cần phục hồi.'}</small></span>{o.count&&<span className="sy-scope-count">{o.count}</span>}</label>)}</fieldset>
    {choice==='RETRY'&&retryable.length>0&&<Select label="Gói cần phục hồi" value={retryId} disabled={busy} onChange={e=>setRetryId(e.target.value)}>{retryable.map(g=><option key={g.groupId} value={g.groupId}>{scopeLabel(g.scope)} · {g.groupId}</option>)}</Select>}
    <Badge icon="info">Chế độ auto · Chỉ chạy khi bạn xác nhận</Badge></div>
  </Modal>;
}

