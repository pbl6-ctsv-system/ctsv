import {useRef,useState} from 'react';
import {Badge,Banner,Button,Card,FilterBar,Input,Select,StateView,Table} from '../../shared/ui/index.tsx';
import {Pager,useDrlResource} from './api.tsx';
import type {DrlProps} from './api.tsx';
import type {Collection,Round} from './types.ts';
import type {FilterOption,RosterReceipt,RosterRow} from './organizationTypes.ts';
import {RosterSelection} from './RosterSelection.tsx';
import {FacultyNavigation} from './FacultyNavigation.tsx';
import {DataRegion} from './DataRegion.tsx';
interface RosterCollection extends Collection<RosterRow>{meta:Collection<RosterRow>['meta']&{units:FilterOption[];classes:FilterOption[]}}
export function RosterPanel({props,round,startSelection=false,viewRevision=0,onChanged,onContinue}:{props:DrlProps;round:Round;startSelection?:boolean;viewRevision?:number;onChanged:()=>void;onContinue?:()=>void}) {
  const [search,setSearch]=useState(''),[unit,setUnit]=useState(''),[classId,setClassId]=useState('');
  const [query,setQuery]=useState({search:'',unitId:'',classId:''}),[page,setPage]=useState(0),[size,setSize]=useState(10);
  const [choosing,setChoosing]=useState(startSelection),[receipt,setReceipt]=useState<RosterReceipt|null>(null);
  const result=useDrlResource<RosterCollection>(props,`/dot/${round.roundId}/danh-sach?page=${page}&size=${size}&${new URLSearchParams(query)}`,viewRevision);
  const cache=useRef<RosterCollection['meta']|null>(null);if(result.data)cache.current=result.data.meta;
  const meta=cache.current;
  function chooseFaculty(id:string){setUnit(id);setClassId('');setPage(0);setQuery(current=>({...current,unitId:id,classId:''}));}
  if(choosing)return <RosterSelection props={props} round={round} onClose={()=>setChoosing(false)} onSaved={data=>{setChoosing(false);setReceipt(data);result.reload();onChanged();}}/>;
  return <Card className="dr-roster" title="Danh sách xét" description="Chọn Khoa để xem sinh viên và lớp đã vào đợt." action={<div className="dr-actions">{result.data?.allowedActions.includes('create')&&<Button variant="primary" icon="plus" disabled={result.loading||!!result.error} onClick={()=>setChoosing(true)}>Chọn / Bổ sung sinh viên</Button>}{onContinue&&round.status==='CREATED'&&<Button disabled={!meta?.units.length} icon="arrow-right" onClick={onContinue}>Tiếp tục phân công</Button>}</div>}>
    {receipt&&<div className="dr-padded"><Banner tone="success" title={`Đã thêm ${receipt.addedCount} SV · Bỏ qua trùng ${receipt.duplicateCount}`} action={<Button size="sm" variant="ghost" onClick={()=>setReceipt(null)}>Đóng</Button>}>{receipt.ineligibleCount} không đạt · {receipt.insufficientCount} chưa đủ dữ liệu. {round.status==='CREATED'?'Tiếp tục phân công để rà soát và mở đợt.':'Phân công mới đã được ghi cùng danh sách.'}</Banner></div>}
    <div className="dr-faculty-layout">
      <FacultyNavigation all loading={result.loading} value={unit} onChange={chooseFaculty} items={meta?.units.map(f=>({id:f.id,label:f.label,count:f.count,description:`${meta.classes.filter(c=>c.unitId===f.id).length} lớp đã gắn`}))??[]}/>
      <div className="dr-faculty-content">
        <FilterBar onSubmit={e=>{e.preventDefault();setPage(0);setQuery({search,unitId:unit,classId});}}>
          <Input label="Tìm trong danh sách xét" type="search" value={search} placeholder="MSSV hoặc họ tên…" onChange={e=>setSearch(e.target.value)}/>
          <Select label="Lớp đã gắn" value={classId} onChange={e=>setClassId(e.target.value)}><option value="">Tất cả lớp</option>{meta?.classes.filter(c=>!unit||c.unitId===unit).map(c=><option key={c.id} value={c.id}>{c.label}</option>)}</Select><Button type="submit">Lọc danh sách</Button>
        </FilterBar>
        <DataRegion {...result} hasData={!!result.data} onRetry={result.reload}>
          {result.data&&(result.data.items.length?<Table caption="Sinh viên đã vào danh sách xét" rows={result.data.items} rowKey={r=>r.ballotId} columns={[
            {key:'student',label:'Sinh viên',render:r=><div className="dr-cell"><strong>{r.studentName}</strong><code>{r.studentCode}</code></div>},
            {key:'scope',label:'Lớp / Khoa',render:r=><div className="dr-cell"><strong>{r.classLabel}</strong><span>{r.unitLabel}</span></div>},
            {key:'state',label:'Trạng thái',render:r=><div className="dr-cell"><Badge tone={r.selfConfirmed?'success':'neutral'}>{r.selfConfirmed?'Đã xác nhận':'Chưa xác nhận'}</Badge><span>{r.classLockedAt?'Lớp đã chốt':'Lớp chưa chốt'}</span></div>},
          ]}/>:<StateView state="empty" title="Chưa có SV trong phạm vi này" detail="Chọn sinh viên phù hợp để tạo phạm vi lớp và Khoa của đợt."/>)}
        </DataRegion>
        {result.data&&<Pager label="danh sách xét" page={result.data.page} onChange={(p,s)=>{setPage(p);setSize(s);}}/>}
      </div>
    </div>
    {result.data&&!result.data.allowedActions.includes('create')&&<p className="dr-note dr-panel-note">{round.status==='PUBLISHED'?'Đợt đã công bố; danh sách chỉ đọc.':'Đã hết khung SV chung; không còn bổ sung trong đợt này.'} Không xóa SV đã chọn; trường hợp chọn nhầm được xử lý ngoài hệ thống.</p>}
  </Card>;
}
