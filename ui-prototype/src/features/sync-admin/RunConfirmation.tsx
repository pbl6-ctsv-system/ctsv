import { useEffect, useRef, useState } from 'react';
import { createIdempotencyKey } from '../../shared/api/ApiClient.ts';
import { Banner, Button, Modal } from '../../shared/ui/index.tsx';
import { message, syncRequest } from './api.tsx';
import type { SyncAdminProps } from './api.tsx';
import type { SyncGroup, SyncPlan } from './types.ts';
export function RunConfirmation({plan,props,onClose,onAccepted,onRefresh}:{plan:SyncPlan;props:SyncAdminProps;onClose:()=>void;onAccepted:(group:SyncGroup)=>void;onRefresh:()=>void}) {
  const [key]=useState(createIdempotencyKey),[busy,setBusy]=useState(false),[error,setError]=useState('');
  const inFlight=useRef(false),controller=useRef<AbortController|null>(null);
  useEffect(()=>()=>controller.current?.abort(),[]);
  async function confirm(){
    if(inFlight.current)return;inFlight.current=true;setBusy(true);setError('');const current=new AbortController();controller.current=current;
    try { const result=await syncRequest<SyncGroup>(props,'/goi',{method:'POST',headers:{'Idempotency-Key':key},body:{scope:plan.scope,resourceCode:plan.resourceCode,retryOfGroupId:plan.retryOfGroupId,mode:'auto',planToken:plan.planToken},signal:current.signal});if(!current.signal.aborted)onAccepted(result.data); }
    catch(failure){if(!current.signal.aborted)setError(message(failure));}
    finally{inFlight.current=false;if(!current.signal.aborted)setBusy(false);}
  }
  return <Modal open title={`Xác nhận đồng bộ · ${plan.resources.length} tài nguyên`} size="lg" onClose={()=>{if(!busy)onClose();}} footer={<><Button onClick={onClose} disabled={busy}>Hủy</Button><Button variant="primary" loading={busy} disabled={!plan.allowedActions.includes('run')} onClick={()=>void confirm()}>{error?'Thử lại cùng yêu cầu':'Xác nhận chạy'}</Button></>}>
    <div className="sy-confirm-stack">
      {error&&<Banner tone="danger" title={error} action={<Button size="sm" onClick={onRefresh}>Đọc lại kế hoạch</Button>}>Không tự gửi lại lệnh. Thử lại cùng yêu cầu dùng nguyên khóa để tránh tạo gói trùng.</Banner>}
      {plan.blockingReasons.map(reason=><Banner key={reason} tone="warning" title={reason}/>)}
      <p className="sy-note">Chế độ <strong>auto</strong>: có checkpoint dùng incremental; chưa có dùng full. Giữ toàn bộ phạm vi đến cuối gói. Tài nguyên con được bỏ qua nếu cha lỗi; các nhánh độc lập tiếp tục.</p>
      {plan.retryOfGroupId&&<p className="sy-note">Gói phục hồi mới tham chiếu <code>{plan.retryOfGroupId}</code>. Lịch sử gói trước được giữ nguyên.</p>}
      <section className="sy-impacts"><h3 className="sy-subtitle">Tác động đến 4 phân hệ</h3><ul>
        <li><strong>MGHP</strong> · Dữ liệu nguồn đổi có thể làm mất hiệu lực kết quả đánh giá đã xác nhận.</li>
        <li><strong>HOC_BONG</strong> · Phạm vi nguồn đổi có thể trả SCOPE_SOURCE_CHANGED (409); thiếu ánh xạ trả SCOPE_SOURCE_UNAVAILABLE (503).</li>
        <li><strong>SHCN</strong> · Kiểm tra ánh xạ nguồn còn thiếu; đồng bộ không sửa cờ giảng viên của cán bộ.</li>
        <li><strong>DRL</strong> · Đường đọc 1 đóng trong gói, chỉ mở khi đủ 15 tài nguyên cùng epoch và không lỗi. Đường đọc 2 tiếp tục theo quyền hiện hành.</li>
      </ul></section>
      <section><h3 className="sy-subtitle">Thứ tự phụ thuộc FK (DAG)</h3><ol className="sy-dag">{plan.resources.map(row=><li key={row.resourceCode}><div><strong>{row.label}</strong><code>{row.resourceCode}</code><small>Cha: {row.dependsOn.length?row.dependsOn.join(', '):'Không có'}</small></div><span className="sy-mode">{row.mode}</span></li>)}</ol></section>

    </div>
  </Modal>;
}

