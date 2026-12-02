import {Button, Icon} from '../../shared/ui/index.tsx';
import {time} from './api.tsx';
import {groupProgress} from './Groups.tsx';
import type {ResourceView, SyncGroup} from './types.ts';

const titles:Record<SyncGroup['status'],string>={RUNNING:'Đang đồng bộ…',SUCCESS:'Đồng bộ thành công',PARTIAL:'Đồng bộ chưa hoàn tất',FAILED:'Đồng bộ thất bại',INTERRUPTED:'Đồng bộ bị gián đoạn'};
interface ToolbarProps {
  group?:SyncGroup; resources:ResourceView[]; running:boolean; busy:boolean; canLaunch:boolean; stale:boolean;
  onRun:()=>void; onScenario:()=>void; onDetails:()=>void;
}
export function SyncToolbar({group,resources,running,busy,canLaunch,stale,onRun,onScenario,onDetails}:ToolbarProps) {
  const counts=group?groupProgress(group):null;
  const current=group?.items.find(item=>item.status==='RUNNING');
  const resource=current?resources.find(row=>row.resourceCode===current.resourceCode):undefined;
  const shortTitles:Record<SyncGroup['status'],string>={RUNNING:'Đang chạy',SUCCESS:'Thành công',PARTIAL:'Chưa hoàn tất',FAILED:'Thất bại',INTERRUPTED:'Gián đoạn'};
  return <header className="sy-toolbar">
    <div className="sy-toolbar-title"><h1>Quản trị đồng bộ</h1><p>Dữ liệu nền tảng dùng chung toàn CTSV</p></div>
    <div className="sy-header-actions">
      <Button variant="ghost" icon="sliders-horizontal" onClick={onScenario}>Kịch bản giả lập</Button>
      {group&&counts&&<section className="sy-run-indicator" aria-label="Tiến trình đồng bộ" data-state={group.status} data-stale={stale} data-group-id={group.groupId}>
        <h2 className="sr-only" aria-live="polite" aria-atomic="true">{titles[group.status]}</h2>
        <Button size="sm" variant="ghost" className="sy-status-trigger" aria-label="Xem chi tiết lần chạy" onClick={onDetails}><Icon name={running?'loader-circle':group.status==='SUCCESS'?'circle-check':'triangle-alert'}/>{`${shortTitles[group.status]} · ${counts.SUCCESS}/${group.items.length}`}<Icon name="chevron-right"/></Button>
        <span className="sr-only">{counts.SUCCESS}/{group.items.length} tài nguyên thành công{group.endedAt&&`. ${group.status==='SUCCESS'?'Hoàn thành':'Kết thúc'} ${time(group.endedAt)} (VN)`}</span>
        {running&&<><div className="sy-run-step" aria-live="polite" aria-atomic="true"><span title={current?`${resource?.label??current.resourceCode} · ${current.resourceCode}`:undefined}>{current?<>{stale?'Gần nhất:':'Đang xử lý'} {resource?.label??current.resourceCode} <code className="sr-only">{current.resourceCode}</code></>:'Chuẩn bị bước tiếp theo…'}</span><span>{counts.processed}/{group.items.length}</span></div><progress value={counts.processed} max={group.items.length} aria-label="Tiến độ đồng bộ hiện tại"/></>}
        {stale&&<p className="sy-run-stale" role="status">Chưa cập nhật được tiến độ. Đọc lại trạng thái để biết kết quả hiện tại.</p>}
      </section>}
      <Button variant="primary" icon="refresh-cw" loading={running} disabled={busy||!canLaunch} onClick={onRun}>{running?'Đang đồng bộ…':'Chạy đồng bộ'}</Button>
    </div>
  </header>;
}
