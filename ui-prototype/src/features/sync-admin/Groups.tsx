import {Button, Modal, StateView, Select, Input, Table} from '../../shared/ui/index.tsx';
import {Status,time} from './api.tsx';
import {Pagination} from './Pagination.tsx';
import type {GroupItem,SyncGroup,SyncIssue,SyncOverview} from './types.ts';
export interface GroupFilters { search:string; status:string; page:number; size:number }
export const initialGroupFilters: GroupFilters={search:'',status:'',page:0,size:5};
export const scopeLabel=(scope:SyncGroup['scope'])=>scope==='ALL'?'Toàn bộ CTSV':scope==='DRL'?'Gói ĐRL':'Tài nguyên lẻ';
export function groupProgress(group:SyncGroup) {
  const counts={SUCCESS:0,FAILED:0,SKIPPED:0,WAITING:0,RUNNING:0,INTERRUPTED:0};
  for(const item of group.items)counts[item.status]++;
  return {...counts,processed:group.items.length-counts.WAITING-counts.RUNNING};
}
export function Groups({overview,selectedId,onSelect,filters,onFilter,onRetry,onIssue,busy,active}:{overview:SyncOverview;selectedId:string;onSelect:(id:string)=>void;filters:GroupFilters;onFilter:(next:GroupFilters)=>void;onRetry:(group:SyncGroup)=>void;onIssue:(issue:SyncIssue)=>void;busy:boolean;active:boolean}) {
  const groups=overview.groups.filter(group=>(!filters.status||group.status===filters.status)&&(!filters.search||group.groupId.toLowerCase().includes(filters.search.trim().toLowerCase())));
  const page=Math.min(filters.page,Math.max(0,Math.ceil(groups.length/filters.size)-1));
  const group=overview.groups.find(row=>row.groupId===selectedId),progress=group?groupProgress(group):null;
  const update=(next:Partial<GroupFilters>)=>{onFilter({...filters,...next,page:0});onSelect('');};
  const retry=(row:SyncGroup)=>{onSelect('');onRetry(row);};
  return <div className="sy-groups ds-card">
    <div className="sy-panel-heading"><div><h2>Các lần chạy đồng bộ</h2><p>Theo dõi kết quả, mở chi tiết tiến độ khi cần.</p></div><span className="sy-total">{groups.length} lần chạy</span></div>
    <div className="sy-list-filters" role="search" aria-label="Lọc lần chạy">
      <Input label="Tìm groupId" type="search" value={filters.search} placeholder="Tìm mã lần chạy…" onChange={e=>update({search:e.target.value})}/>
      <Select label="Trạng thái gói" value={filters.status} onChange={e=>update({status:e.target.value})}><option value="">Tất cả trạng thái</option>{[['RUNNING','Đang chạy'],['SUCCESS','Thành công'],['PARTIAL','Chưa hoàn tất'],['FAILED','Thất bại'],['INTERRUPTED','Gián đoạn']].map(([value,label])=><option key={value} value={value}>{label}</option>)}</Select>
      <Button variant="ghost" icon="filter-x" disabled={!filters.search&&!filters.status} onClick={()=>{onFilter(initialGroupFilters);onSelect('');}}>Bỏ lọc</Button>
    </div>
    {groups.length?<Table<SyncGroup> caption="Danh sách các lần chạy đồng bộ" rows={groups.slice(page*filters.size,(page+1)*filters.size)} rowKey={row=>row.groupId} columns={[
      {key:'scope',label:'Phạm vi / mã lần chạy',render:row=><div className="sy-cell"><strong>{scopeLabel(row.scope)}</strong><code className="sy-short-id" title={row.groupId}>{row.groupId}</code>{row.retryOfGroupId&&<span>Chạy phục hồi</span>}</div>},
      {key:'status',label:'Trạng thái',render:row=><Status value={row.status}/>},
      {key:'progress',label:'Kết quả',render:row=>{const result=groupProgress(row);return <div className="sy-table-progress"><strong>{result.SUCCESS}/{row.items.length} thành công</strong><progress value={result.processed} max={row.items.length} aria-label={`Tiến độ ${row.groupId}`}/><span>{result.FAILED} lỗi · {result.SKIPPED} bỏ qua · {result.INTERRUPTED} gián đoạn</span></div>;}},
      {key:'time',label:'Thời gian (VN)',render:row=><div className="sy-cell"><span>{time(row.startedAt)}</span><small>{row.endedAt?time(row.endedAt):'Đang thực hiện'}</small></div>},
      {key:'actions',label:'Thao tác',render:row=><div className="sy-row-actions"><Button size="sm" aria-label={`Theo dõi gói ${row.groupId}`} onClick={()=>onSelect(row.groupId)}>Xem tiến độ</Button>{row.allowedActions.includes('retry')&&<Button size="sm" variant="ghost" disabled={busy} aria-label={`Chạy lại ${row.groupId}`} onClick={()=>retry(row)}>Chạy lại</Button>}</div>},
    ]}/>:<StateView state="empty" title={overview.groups.length?'Không có lần chạy khớp bộ lọc':'Chưa có gói đồng bộ'} detail="Chạy đồng bộ hoặc thay đổi bộ lọc để theo dõi kết quả."/>}
    <Pagination label="gói" total={groups.length} page={page} size={filters.size} sizes={[5,10,20]} onChange={next=>{onFilter({...filters,...next});onSelect('');}}/>
    <Modal open={active&&!!selectedId} title="Tiến độ lần chạy" size="lg" onClose={()=>onSelect('')} footer={<><Button onClick={()=>onSelect('')}>Đóng</Button>{group&&<Button variant="primary" icon="refresh-cw" disabled={busy||!group.allowedActions.includes('retry')} onClick={()=>retry(group)}>Chạy lại phần chưa đạt</Button>}</>}>
      {group&&progress?<div className="sy-group-detail">
        <div className="sy-detail-heading"><strong>{scopeLabel(group.scope)} · {group.items.length} tài nguyên</strong><Status value={group.status}/></div>
        <code className="sy-detail-id">{group.groupId}</code>
        <dl className="sy-record-meta"><div><dt>Bắt đầu</dt><dd>{time(group.startedAt)}</dd></div><div><dt>Kết thúc</dt><dd>{group.endedAt?time(group.endedAt):'Đang thực hiện'}</dd></div><div><dt>Người kích hoạt</dt><dd>#{group.startedByUserId}</dd></div><div><dt>Chế độ</dt><dd>auto</dd></div></dl>
        {group.retryOfGroupId&&<p className="sy-note">Phục hồi từ <code>{group.retryOfGroupId}</code></p>}
        <div className="sy-detail-progress"><strong>{progress.SUCCESS} thành công</strong><span>{progress.processed}/{group.items.length} đã xử lý · {progress.FAILED} lỗi · {progress.SKIPPED} bỏ qua · {progress.INTERRUPTED} gián đoạn</span></div>
        <progress value={progress.processed} max={group.items.length} aria-label="Tiến độ gói đang theo dõi"/>
        <p className="sy-note">{group.status==='RUNNING'?`Đang chạy: ${group.items.find(item=>item.status==='RUNNING')?.resourceCode??'Chuẩn bị bước tiếp theo'}. Giữ phạm vi đến cuối gói.`:'Kết quả lần chạy được giữ nguyên; phục hồi tạo lần chạy mới tham chiếu mã này.'}</p>
        <div className="sy-group-steps"><Table<GroupItem> caption="Các bước theo thứ tự DAG" rows={group.items} rowKey={item=>item.resourceCode} columns={[
          {key:'order',label:'Bước',render:item=>String(group.items.indexOf(item)+1).padStart(2,'0')},
          {key:'resource',label:'Tài nguyên / phụ thuộc',render:item=>{const resource=overview.resources.find(row=>row.resourceCode===item.resourceCode);return <div className="sy-cell"><strong>{resource?.label??item.resourceCode}</strong><code>{item.resourceCode}</code><small>Cha: {resource?.dependsOn.join(', ')||'Không có'}</small></div>;}},
          {key:'mode',label:'Chế độ / lượt',render:item=><div className="sy-cell"><strong className="sy-mode">{item.mode}</strong><small>{item.runId?'Đã mở export':'Chưa mở export'}</small></div>},
          {key:'status',label:'Kết quả',render:item=><div className="sy-cell"><Status value={item.status}/>{item.issue&&<button className="sy-issue-link" aria-label={`Lỗi bước ${item.resourceCode}`} onClick={()=>{onSelect('');onIssue(item.issue!);}}>{item.issue.code}</button>}</div>},
        ]}/></div>
        <p className="sy-note">{overview.persistence}</p>
      </div>:<StateView state="loading" title="Đang đọc tiến độ lần chạy…"/>}
    </Modal>
  </div>;
}
