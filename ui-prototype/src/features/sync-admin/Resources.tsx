import { displayResourceStatus } from './resourceState.ts';
import type {ReactNode} from 'react';
import { Button, Input, Select, StateView, Table } from '../../shared/ui/index.tsx';
import { Status, time } from './api.tsx';
import { Pagination } from './Pagination.tsx';
import type { ResourceView, SyncIssue } from './types.ts';
export interface ResourceFilters { search:string; group:string; status:string; page:number; size:number }
export const initialResourceFilters: ResourceFilters={search:'',group:'',status:'',page:0,size:10};
export const groupLabels={DRL_CORE:'Cốt lõi ĐRL',DRL_PARENT:'Cha bắt buộc',OTHER:'Còn lại'};
const normalize=(value:string)=>value.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{Diacritic}/gu,'').replaceAll('đ','d');
export function Resources({rows,filters,onFilter,onRun,onIssue,busy,summary}:{rows:ResourceView[];filters:ResourceFilters;onFilter:(next:ResourceFilters)=>void;onRun:(code:string)=>void;onIssue:(issue:SyncIssue)=>void;busy:boolean;summary:ReactNode}) {
  const search=normalize(filters.search.trim());
  const filtered=rows.filter(r=>(!search||normalize(r.label+' '+r.resourceCode).includes(search))&&(!filters.group||r.category===filters.group)&&(!filters.status||(filters.status==='ERROR'?['TEMPORARY_ERROR','ACTION_REQUIRED'].includes(displayResourceStatus(r)):displayResourceStatus(r)===filters.status)));
  const page=Math.min(filters.page,Math.max(0,Math.ceil(filtered.length/filters.size)-1));
  const update=(next:Partial<ResourceFilters>)=>onFilter({...filters,...next,page:0});
  return <div className="sy-resources ds-card">
    <div className="sy-panel-heading"><div><h2>Tài nguyên đồng bộ</h2><p>Theo dõi điều kiện đọc, dữ liệu nguồn và lỗi cần xử lý.</p></div><span className="sy-total">{filtered.length} / {rows.length} tài nguyên</span></div>
    {summary}
    <div className="sy-filters" role="search" aria-label="Lọc tài nguyên">
      <Input label="Tìm tài nguyên" type="search" placeholder="Tên hoặc mã tài nguyên…" value={filters.search} onChange={e=>update({search:e.target.value})}/>
      <Select label="Nhóm tài nguyên" value={filters.group} onChange={e=>update({group:e.target.value})}><option value="">Tất cả nhóm</option><option value="DRL_CORE">Cốt lõi ĐRL · 10</option><option value="DRL_PARENT">Cha bắt buộc · 5</option><option value="OTHER">Còn lại · 11</option></Select>
      <Select label="Trạng thái tài nguyên" value={filters.status} onChange={e=>update({status:e.target.value})}><option value="">Tất cả trạng thái</option><option value="ERROR">Có lỗi / cần xử lý</option><option value="READY">Sẵn sàng</option><option value="NOT_INITIALIZED">Chưa khởi tạo</option><option value="RUNNING">Đang đồng bộ</option></Select>
      <Button variant="ghost" icon="filter-x" onClick={()=>onFilter(initialResourceFilters)} disabled={!filters.search&&!filters.group&&!filters.status}>Bỏ lọc</Button>
    </div>
    {filtered.length?<Table caption="Danh sách tài nguyên đồng bộ" rows={filtered.slice(page*filters.size,(page+1)*filters.size)} rowKey={r=>r.resourceCode} columns={[
      {key:'name',label:'Tài nguyên / nhóm',render:r=><div className="sy-cell sy-name"><strong>{r.label}</strong><code>{r.resourceCode}</code><span className="sy-group-label">{groupLabels[r.category]}</span></div>},
      {key:'status',label:'Trạng thái / điều kiện đọc',render:r=><div className="sy-cell"><Status value={displayResourceStatus(r)}/><span className={r.ready?'sy-success':''}>{r.readCondition}</span></div>},
      {key:'checkpoint',label:'Chế độ / thành công gần nhất',render:r=><div className="sy-cell"><strong className="sy-mode">{r.mode??'Chưa có lượt'}</strong><span>{time(r.lastSuccessAt)}</span></div>},
      {key:'counts',label:'Hiện diện / vắng',numeric:true,render:r=><span className="sy-counts">{r.presentCount.toLocaleString('vi-VN')} <span>/ {r.absentCount.toLocaleString('vi-VN')}</span></span>},
      {key:'issue',label:'Lỗi chưa giải quyết',render:r=>r.issue?<button className="sy-issue-link" onClick={()=>onIssue(r.issue!)} aria-label={`Xem lỗi ${r.resourceCode}`}><strong>{r.issue.code}</strong><span>{r.issue.stage==='PRE_RUN'?'Trước lượt · Không mở export':'Trong lượt export'}</span></button>:<span className="sy-muted">—</span>},
      {key:'action',label:'Thao tác',render:r=><Button size="sm" disabled={busy||!r.allowedActions.includes('run')} aria-label={`Chạy lẻ ${r.resourceCode}`} title={r.allowedActions.includes('run')?'Xem kế hoạch trước khi chạy':'Cha chưa đạt hoặc phạm vi đang được giữ'} onClick={()=>onRun(r.resourceCode)}>Chạy lẻ</Button>},
    ]}/>:<StateView state="empty" title="Không có tài nguyên khớp bộ lọc" detail="Thử đổi từ khóa, nhóm hoặc trạng thái." action={<Button onClick={()=>onFilter(initialResourceFilters)}>Bỏ bộ lọc</Button>}/>}
    <Pagination label="tài nguyên" total={filtered.length} page={page} size={filters.size} onChange={next=>onFilter({...filters,...next})}/>
  </div>;
}

