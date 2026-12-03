import { RosterPanel } from './RosterPanel.tsx';
import { AssignmentsPanel } from './AssignmentsPanel.tsx';
import { CreateRound } from './CreateRound.tsx';
import type { ApiResponse } from '../../shared/api/ApiClient.ts';
import { useState } from 'react';
import { Badge, Button, Card, FilterBar, Input, Select, StateView, Table, Tabs } from '../../shared/ui/index.tsx';
import { LoadState, Pager, ReadError, RoundBadge, useDrlResource } from './api.tsx';
import type { DrlProps } from './api.tsx';
import type { Collection, Round, Semester } from './types.ts';
import { DeadlinesPanel } from './DeadlinesPanel.tsx';
import { SchedulePanel } from './SchedulePanel.tsx';
import './drl.css';
export function RoundsPage(props:DrlProps) {
  const [createdId,setCreatedId]=useState(''),[selected,setSelected]=useState(''),[creating,setCreating]=useState(false),[search,setSearch]=useState(''),[status,setStatus]=useState(''),[semesterId,setSemesterId]=useState(''),[query,setQuery]=useState(''),[page,setPage]=useState(0),[size,setSize]=useState(10);
  const list=useDrlResource<Collection<Round>>(props,`/dot?page=${page}&size=${size}&${query}`),semesters=useDrlResource<Collection<Semester>>(props,'/danh-muc/hoc-ky?size=100');
  return <div className="drl-admin page-stack">{!selected&&<header className="page-heading"><div><p className="eyebrow">QUẢN LÝ ĐRL</p><h1>Quản lý đợt</h1><p>Ghim học kỳ và biểu mẫu, điều chỉnh lịch và xử lý hạn cho từng sinh viên.</p></div><Badge icon="calendar-range">Giờ Việt Nam · UTC+7</Badge></header>}
    {selected?<RoundDetail key={selected} props={props} id={selected} startSelection={createdId===selected} onBack={()=>{setSelected('');setCreatedId('');}} onChanged={list.reload}/>:!list.data?<LoadState {...list}/>:<Card title="Các đợt đánh giá" description="Đã lập → Đang mở → Đã công bố. Học kỳ còn đợt chưa công bố chưa thể lập thêm." action={list.data.allowedActions.includes('create')?<Button variant="primary" icon="plus" disabled={list.loading||!!list.error} onClick={()=>setCreating(true)}>Tạo đợt mới</Button>:undefined}><ReadError error={list.error} onRetry={list.reload}/><FilterBar onSubmit={e=>{e.preventDefault();setPage(0);setQuery(new URLSearchParams({search,...(status?{status}:{}),...(semesterId?{semesterId}:{})}).toString());}}><Input label="Tìm đợt" value={search} type="search" placeholder="Mã hoặc tên đợt…" onChange={e=>setSearch(e.target.value)}/><Select label="Học kỳ" value={semesterId} onChange={e=>setSemesterId(e.target.value)}><option value="">Tất cả học kỳ</option>{semesters.data?.items.map(s=><option key={s.semesterId} value={s.semesterId}>{s.label}</option>)}</Select><Select label="Trạng thái đợt" value={status} onChange={e=>setStatus(e.target.value)}><option value="">Tất cả trạng thái</option><option value="CREATED">Đã lập</option><option value="OPEN">Đang mở</option><option value="PUBLISHED">Đã công bố</option></Select><Button type="submit" icon="filter">Lọc đợt</Button></FilterBar>
    {list.data.items.length?<Table caption="Danh sách đợt đánh giá rèn luyện" rows={list.data.items} rowKey={r=>r.roundId} columns={[
      {key:'round',label:'Đợt đánh giá',render:r=><div className="dr-cell"><strong>{r.title}</strong><code>{r.roundCode} · #{r.roundId}</code></div>},
      {key:'term',label:'Học kỳ / biểu mẫu ghim',render:r=><div className="dr-cell"><strong>{r.semesterLabel}</strong><span>{r.formCode} · v{r.formVersion} · ID #{r.formVersionId}</span></div>},
      {key:'status',label:'Trạng thái',render:r=><RoundBadge status={r.status}/>},
      {key:'actions',label:'Thao tác',render:r=><Button size="sm" onClick={()=>setSelected(r.roundId)}>Xem đợt</Button>},
    ]}/>:<StateView state="empty" title="Không có đợt khớp bộ lọc"/>}<Pager label="đợt" page={list.data.page} onChange={(p,s)=>{setPage(p);setSize(s);}}/></Card>}
    {creating&&<CreateRound props={props} onClose={()=>setCreating(false)} onSaved={round=>{setCreating(false);setCreatedId(round.roundId);setSelected(round.roundId);list.reload();}}/>}
  </div>;
}
function RoundDetail({props,id,startSelection,onBack,onChanged}:{props:DrlProps;id:string;startSelection:boolean;onBack:()=>void;onChanged:()=>void}) {
  const detail=useDrlResource<Round>(props,'/dot/'+id);
  const [tab,setTab]=useState(startSelection?'roster':'schedule'),[selectionOnStart,setSelectionOnStart]=useState(startSelection),[rosterVisits,setRosterVisits]=useState(startSelection?1:0);
  if(!detail.data)return <LoadState {...detail}/>;
  const round=detail.data;
  const saved=(response?:ApiResponse<Round>)=>{if(response)detail.accept(response);detail.reload();onChanged();};
  return <div className="dr-round-detail dr-stack">
    <header className="dr-round-header">
      <Button className="dr-back" icon="arrow-left" variant="ghost" onClick={onBack}>Danh sách đợt</Button>
      <div className="dr-round-title"><div><p className="eyebrow">QUẢN LÝ ĐỢT · {round.roundCode}</p><h1>{round.title}</h1></div><RoundBadge status={round.status}/></div>
      <div className="dr-round-context"><span>{round.semesterLabel}</span><span>Biểu mẫu {round.formCode} · v{round.formVersion}</span><span>Giờ Việt Nam · UTC+7</span></div>
    </header>
    <ReadError error={detail.error} onRetry={detail.reload}/>
    {round.status==='CREATED'&&tab==='schedule'&&<div className="dr-next-step"><div><strong>Chuẩn bị danh sách và phân công trước khi mở đợt</strong><p>Học kỳ và biểu mẫu đã ghim. Tiếp theo, chọn sinh viên phù hợp rồi rà soát từng Khoa.</p></div><Button icon="arrow-right" onClick={()=>{setRosterVisits(v=>v+1);setTab('roster');}}>Chọn sinh viên</Button></div>}
    <Tabs label="Quy trình tổ chức đợt" value={tab} onChange={id=>{setSelectionOnStart(false);if(id==='roster'&&tab!=='roster')setRosterVisits(v=>v+1);setTab(id);}} items={[
      {id:'schedule',label:'Tổng quan & Lịch',content:tab==='schedule'?<SchedulePanel key={detail.etag} props={props} round={round} etag={detail.etag} serverTime={detail.serverTime} receivedAt={detail.receivedAt} blocked={detail.loading||!!detail.error} onSaved={saved}/>:null},
      {id:'roster',label:'Danh sách xét',content:rosterVisits>0?<RosterPanel props={props} round={round} startSelection={selectionOnStart} viewRevision={rosterVisits} onChanged={saved} onContinue={()=>{setSelectionOnStart(false);setTab('assignments');}}/>:null},
      {id:'assignments',label:'Phân công & Mở đợt',content:tab==='assignments'?<AssignmentsPanel props={props} round={round} etag={detail.etag} onChanged={saved}/>:null},
      {id:'deadlines',label:'Gia hạn',content:tab==='deadlines'?<DeadlinesPanel props={props} round={round} onRoundChanged={saved}/>:null},
    ]}/>
  </div>;
}
