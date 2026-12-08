import { useState } from 'react';
import { Badge, Banner, Button, Card, FilterBar, Input, StateView, Table } from '../../shared/ui/index.tsx';
import { LoadState, Pager, ReadError, points, useDrlResource, vnTime } from './api.tsx';
import type { DrlProps } from './api.tsx';
import type { Collection, FormSummary, FormVersion } from './types.ts';
import { FormTree } from './FormTree.tsx';
import { FormEditor } from './FormEditor.tsx';
import './drl.css';
export function FormsPage(props:DrlProps) {
  const [selected,setSelected]=useState(''),[search,setSearch]=useState(''),[query,setQuery]=useState(''),[page,setPage]=useState(0),[size,setSize]=useState(10),[creating,setCreating]=useState(false);
  const list=useDrlResource<Collection<FormSummary>>(props,`/bieu-mau?search=${encodeURIComponent(query)}&page=${page}&size=${size}`);
  return <div className="drl-admin page-stack"><header className="page-heading"><div><p className="eyebrow">QUẢN LÝ ĐRL</p><h1>Biểu mẫu đánh giá</h1><p>Niêm phong từng phiên bản, giữ nguyên cây tiêu chí và ngưỡng đã sử dụng.</p></div><Badge icon="lock-keyhole">Phiên bản bất biến</Badge></header>
    {selected?<FormDetail key={selected} props={props} id={selected} onBack={()=>setSelected('')} onSaved={form=>{setSelected(form.formVersionId);list.reload();}}/>:!list.data?<LoadState {...list}/>:<Card title="Phiên bản biểu mẫu" description="Tạo mới mã mẫu hoặc điều chỉnh thành phiên bản kế thừa." action={list.data.allowedActions.includes('create')?<Button variant="primary" icon="plus" disabled={list.loading||!!list.error} onClick={()=>setCreating(true)}>Tạo mới từ đầu</Button>:undefined}><ReadError error={list.error} onRetry={list.reload}/><FilterBar onSubmit={e=>{e.preventDefault();setPage(0);setQuery(search);}}><Input label="Tìm biểu mẫu" type="search" value={search} placeholder="Mã, tên hoặc số phiên bản…" onChange={e=>setSearch(e.target.value)}/><Button type="submit" icon="search">Tìm kiếm</Button></FilterBar>
      {list.data.items.length?<Table caption="Danh sách phiên bản biểu mẫu" rows={list.data.items} rowKey={f=>f.formVersionId} columns={[
        {key:'name',label:'Biểu mẫu',render:f=><div className="dr-cell"><strong>{f.formCode} · v{f.formVersion}</strong><span>{f.title}</span></div>},
        {key:'tree',label:'Cấu trúc',render:f=><div className="dr-cell"><strong>{f.groupCount} nhóm · {f.scoreCriterionCount} tiêu chí chấm</strong><span>{f.guidanceCount} hướng dẫn · Trần {points(f.maxScore)}</span></div>},
        {key:'status',label:'Phiên bản',render:f=><div className="dr-cell"><Badge icon="lock-keyhole">Đã niêm phong</Badge><span>{f.baseFormVersionId?`Kế thừa #${f.baseFormVersionId}`:'Tạo từ đầu'} · ID #{f.formVersionId}</span></div>},
        {key:'date',label:'Niêm phong (VN)',render:f=>vnTime(f.sealedAt)},
        {key:'actions',label:'Thao tác',render:f=><Button size="sm" onClick={()=>setSelected(f.formVersionId)}>Xem biểu mẫu</Button>},
      ]}/>:<StateView state="empty" title="Không có biểu mẫu khớp tìm kiếm"/>}<Pager label="biểu mẫu" page={list.data.page} onChange={(p,s)=>{setPage(p);setSize(s);}}/></Card>}
    {creating&&<FormEditor props={props} source={null} onClose={()=>setCreating(false)} onSaved={form=>{setCreating(false);setSelected(form.formVersionId);list.reload();}}/>}
  </div>;
}
function FormDetail({props,id,onBack,onSaved}:{props:DrlProps;id:string;onBack:()=>void;onSaved:(form:FormVersion)=>void}) {
  const detail=useDrlResource<FormVersion>(props,'/bieu-mau/'+id),[editing,setEditing]=useState(false);
  if(!detail.data)return <LoadState {...detail}/>;
  const form=detail.data;
  return <div className="dr-form-detail dr-stack"><div className="dr-section-heading"><Button variant="ghost" icon="arrow-left" onClick={onBack}>Danh sách biểu mẫu</Button>{form.allowedActions.includes('adjust')&&<Button variant="primary" icon="notebook-pen" disabled={detail.loading||!!detail.error} onClick={()=>setEditing(true)}>Điều chỉnh</Button>}</div><ReadError error={detail.error} onRetry={detail.reload}/><Card title={form.title} description={`${form.formCode} · Phiên bản ${form.formVersion} · ID #${form.formVersionId}`} action={<Badge icon="lock-keyhole">Đã niêm phong</Badge>}><div className="dr-form-summary"><span>{form.groupCount} nhóm</span><span>{form.scoreCriterionCount} tiêu chí chấm</span><span>{form.guidanceCount} hướng dẫn</span><strong>Trần {points(form.maxScore)} điểm</strong>{form.baseFormVersionId&&<span>Kế thừa #{form.baseFormVersionId}</span>}</div>{form.instructions&&<div className="dr-padded"><Banner title={form.instructions}>{form.formCode==='RL2120'?'Tư cách và minh chứng nhóm V được lớp đối chiếu bên ngoài hệ thống.':undefined}</Banner></div>}<FormTree key={form.formVersionId} form={form}/></Card>{editing&&<FormEditor props={props} source={form} etag={detail.etag} onClose={()=>setEditing(false)} onSaved={next=>{setEditing(false);onSaved(next);}}/>}</div>;
}


