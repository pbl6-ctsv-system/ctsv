import { useEffect, useState } from 'react';
import { Banner, Button, FilterBar, Modal, Select, StateView, Table } from '../../shared/ui/index.tsx';
import { message, Status, syncRequest, time } from './api.tsx';
import { Pagination } from './Pagination.tsx';
import type { SyncAdminProps } from './api.tsx';
import type { HistoryEntry, HistoryPage, SyncIssue, SyncOverview } from './types.ts';
const kinds={EXPORT_RUN:'Lượt export',PRE_RUN:'Chặn trước lượt',SKIPPED:'Bỏ qua theo DAG',NOT_STARTED:'Chưa mở export'};
export function History({props,overview,active,onIssue}:{props:SyncAdminProps;overview:SyncOverview;active:boolean;onIssue:(issue:SyncIssue)=>void}) {
  const [filters,setFilters]=useState({resourceCode:'',groupId:'',status:''}),[query,setQuery]=useState(''),[page,setPage]=useState(0),[size,setSize]=useState(10),[retry,setRetry]=useState(0);
  const [result,setResult]=useState<{data:HistoryPage;key:string}|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(false);
  const [selected,setSelected]=useState<HistoryEntry|null>(null);
  const key=`size=${size}&page=${page}&${query}`;
  const data=result?.key===key?result.data:null;
  useEffect(()=>{
    if(!active)return;
    const controller=new AbortController();let timer:ReturnType<typeof setTimeout>;
    async function read(){
      setLoading(true);setError('');
      try{
        const response=await syncRequest<HistoryPage>(props,'/lich-su?'+key,{signal:controller.signal});
        if(controller.signal.aborted)return;
        const lastPage=Math.max(0,response.data.page.totalPages-1);
        if(page>lastPage){setPage(lastPage);return;}
        setResult({data:response.data,key});setLoading(false);
        // Sequential polling: a slow GET must finish before scheduling another.
        timer=setTimeout(()=>void read(),2000);
      }catch(failure){if(!controller.signal.aborted){setError(message(failure));setLoading(false);}}
    }
    void read();return()=>{controller.abort();clearTimeout(timer);};
  },[props.api,props.contextPath,key,retry,active,page]);
  const selectedEntry=selected?(data?.items.find(row=>row.id===selected.id)??selected):null;
  const resourceLabel=(code:string)=>overview.resources.find(row=>row.resourceCode===code)?.label??code;
  return <div className="sy-history ds-card">
    <div className="sy-panel-heading"><div><h2>Lịch sử lượt đồng bộ</h2><p>Lượt export và sự kiện trước lượt · Giờ Việt Nam (UTC+7).</p></div><span className="sy-total">{data?`${data.page.totalElements} lượt và sự kiện`:'Đang đọc lịch sử'}</span></div>
    <FilterBar className="sy-history-filters" onSubmit={event=>{event.preventDefault();setPage(0);setQuery(new URLSearchParams(Object.entries(filters).filter(([,value])=>value)).toString());setRetry(value=>value+1);}}>
      <Select label="Tài nguyên lịch sử" value={filters.resourceCode} onChange={event=>setFilters({...filters,resourceCode:event.target.value})}><option value="">Tất cả tài nguyên</option>{overview.resources.map(row=><option key={row.resourceCode} value={row.resourceCode}>{row.label}</option>)}</Select>
      <Select label="Gói lịch sử" value={filters.groupId} onChange={event=>setFilters({...filters,groupId:event.target.value})}><option value="">Tất cả lần chạy</option>{overview.groups.map(group=><option key={group.groupId} value={group.groupId}>{group.groupId}</option>)}</Select>
      <Select label="Trạng thái lượt" value={filters.status} onChange={event=>setFilters({...filters,status:event.target.value})}><option value="">Tất cả trạng thái</option>{[['RUNNING','Đang chạy'],['SUCCESS','Thành công'],['FAILED','Thất bại'],['INTERRUPTED','Gián đoạn']].map(([value,label])=><option key={value} value={value}>{label}</option>)}</Select>
      <div className="sy-filter-actions"><Button type="submit" disabled={loading} icon="filter">Lọc lịch sử</Button><Button variant="ghost" icon="filter-x" disabled={loading||!query&&!filters.resourceCode&&!filters.groupId&&!filters.status} onClick={()=>{setFilters({resourceCode:'',groupId:'',status:''});setQuery('');setPage(0);setRetry(value=>value+1);}}>Bỏ lọc</Button></div>
    </FilterBar>
    {error&&<Banner tone="danger" title={error} action={<Button onClick={()=>setRetry(value=>value+1)}>Thử đọc lại</Button>}/>}
    {!error&&!data?<StateView state="loading"/>:!error&&data?.items.length?<div aria-busy={loading}><Table<HistoryEntry> caption="Lịch sử lượt đồng bộ và sự kiện trước lượt" rows={data.items} rowKey={row=>row.id} columns={[
      {key:'resource',label:'Tài nguyên',render:row=><div className="sy-cell"><strong>{resourceLabel(row.resourceCode)}</strong><code>{row.resourceCode}</code><code className="sy-short-id" title={row.groupId}>{row.groupId}</code></div>},
      {key:'status',label:'Kết quả / sự kiện',render:row=><div className="sy-cell"><Status value={row.status}/><span>{kinds[row.kind]}</span>{row.issue&&<button className="sy-issue-link" onClick={()=>onIssue(row.issue!)}><strong>{row.issue.code}</strong></button>}</div>},
      {key:'mode',label:'Chế độ / bản ghi',render:row=><div className="sy-cell"><strong className="sy-mode">{row.mode}</strong><span>{row.kind==='EXPORT_RUN'?row.recordCount.toLocaleString('vi-VN')+' bản ghi':'Không tạo lượt export'}</span></div>},
      {key:'time',label:'Thời gian (VN)',render:row=><div className="sy-cell"><span>{time(row.startedAt)}</span><small>{row.endedAt?time(row.endedAt):'Đang chạy…'}</small></div>},
      {key:'detail',label:'Chi tiết',render:row=><Button size="sm" variant="ghost" icon="arrow-right" aria-label={`Xem chi tiết lượt ${row.id}`} onClick={()=>setSelected(row)}>Xem</Button>},
    ]}/></div>:!error&&data?<StateView state="empty" title="Không có lượt khớp bộ lọc" detail="Đổi tài nguyên, lần chạy hoặc trạng thái để tra cứu lượt khác."/>:null}
    <Pagination label="lịch sử" total={data?.page.totalElements??0} page={page} size={size} loading={loading||!data} onChange={next=>{setPage(next.page);setSize(next.size);}}/>
    <Modal open={active&&!!selectedEntry} title="Chi tiết bản ghi đồng bộ" size="lg" onClose={()=>setSelected(null)} footer={<Button onClick={()=>setSelected(null)}>Đóng</Button>}>
      {selectedEntry&&<div className="sy-history-detail">
        <div className="sy-detail-heading"><strong>{resourceLabel(selectedEntry.resourceCode)}</strong><Status value={selectedEntry.status}/></div>
        <p className="sy-note">{kinds[selectedEntry.kind]} · {selectedEntry.kind==='EXPORT_RUN'?'Đã mở lượt export':'Không tạo lượt export'}</p>
        <dl className="sy-record-meta"><div><dt>Tài nguyên</dt><dd><code>{selectedEntry.resourceCode}</code></dd></div><div><dt>Chế độ</dt><dd>{selectedEntry.mode}</dd></div><div><dt>Mã lần chạy (groupId)</dt><dd><code>{selectedEntry.groupId}</code></dd></div><div><dt>Mã lượt export</dt><dd><code>{selectedEntry.runId??'Chưa mở lượt export'}</code></dd></div><div><dt>Bắt đầu</dt><dd>{time(selectedEntry.startedAt)}</dd></div><div><dt>Kết thúc</dt><dd>{selectedEntry.endedAt?time(selectedEntry.endedAt):'Chưa ghi nhận kết thúc'}</dd></div><div><dt>Số bản ghi</dt><dd>{selectedEntry.kind==='EXPORT_RUN'?selectedEntry.recordCount.toLocaleString('vi-VN'):'Không tạo lượt export'}</dd></div></dl>
        {selectedEntry.issue&&<Banner tone="danger" title={selectedEntry.issue.code}><p>{selectedEntry.issue.message}</p><p>{selectedEntry.issue.remedy}</p></Banner>}
        <p className="sy-note">Thông tin hiển thị đã lọc dữ liệu nhạy cảm.</p>
      </div>}
    </Modal>
  </div>;
}
