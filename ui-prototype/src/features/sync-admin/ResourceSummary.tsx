import {Badge, Button} from '../../shared/ui/index.tsx';
import {displayResourceStatus} from './resourceState.ts';
import type {SyncOverview} from './types.ts';

export function ResourceSummary({data,status,onFilter,onGroups,onConditions}:{data:SyncOverview;status:string;onFilter:(status:string)=>void;onGroups:()=>void;onConditions:()=>void}) {
  const ready=data.resources.filter(row=>displayResourceStatus(row)==='READY').length;
  const errors=data.resources.filter(row=>['TEMPORARY_ERROR','ACTION_REQUIRED'].includes(displayResourceStatus(row))).length;
  const uninitialized=data.resources.filter(row=>displayResourceStatus(row)==='NOT_INITIALIZED').length;
  const active=data.groups.filter(group=>group.status==='RUNNING').length;
  return <div className="sy-resource-summary">
    <div className="sy-resource-metrics" aria-label="Lọc nhanh trạng thái">
      <button className="sy-resource-metric" aria-pressed={status==='READY'} onClick={()=>onFilter(status==='READY'?'':'READY')}>Sẵn sàng<strong>{ready}</strong></button>
      <button className="sy-resource-metric" aria-pressed={status==='ERROR'} onClick={()=>onFilter(status==='ERROR'?'':'ERROR')}>Đang lỗi<strong>{errors}</strong></button>
      <button className="sy-resource-metric" aria-pressed={status==='NOT_INITIALIZED'} onClick={()=>onFilter(status==='NOT_INITIALIZED'?'':'NOT_INITIALIZED')}>Chưa khởi tạo<strong>{uninitialized}</strong></button>
      <button className="sy-resource-metric" onClick={onGroups}>Đang chạy<strong>{active}</strong></button>
    </div>
    <div className="sy-coverage"><Button size="sm" variant="ghost" onClick={onConditions}>{`ĐRL ${data.readiness.completed}/15 · ${data.readiness.ready?'Nguồn sẵn sàng':'Chưa đủ nguồn'}`}</Button><Badge icon="database">Nguồn giả lập</Badge></div>
  </div>;
}
