import {useEffect,useRef,useState} from 'react';
import {Badge,Button,CheckboxRow,Input,Select,StateView,Table} from '../../shared/ui/index.tsx';
import {createIdempotencyKey} from '../../shared/api/ApiClient.ts';
import {Pager,useDrlCommand,useDrlResource} from './api.tsx';
import type {DrlProps} from './api.tsx';
import type {Round} from './types.ts';
import {emptyRosterFilters} from './organizationTypes.ts';
import type {CandidateCollection,NewClassScope,NewFacultyScope,RosterFilters,RosterPlan,RosterReceipt,RosterSelection as Selection} from './organizationTypes.ts';
import {OrganizationError} from './OrganizationCommon.tsx';
import {DataRegion} from './DataRegion.tsx';
import {RosterReview} from './RosterReview.tsx';

export function RosterSelection({props,round,onClose,onSaved}:{props:DrlProps;round:Round;onClose:()=>void;onSaved:(receipt:RosterReceipt)=>void}) {
  const [filters,setFilters]=useState(emptyRosterFilters),[query,setQuery]=useState(emptyRosterFilters);
  const [mode,setMode]=useState<Selection['mode']>('ALL'),[classIds,setClassIds]=useState<string[]>([]),[studentIds,setStudentIds]=useState<string[]>([]);
  const [page,setPage]=useState(0),[size,setSize]=useState(10),[plan,setPlan]=useState<RosterPlan|null>(null);
  const [classes,setClasses]=useState<NewClassScope[]>([]),[faculties,setFaculties]=useState<NewFacultyScope[]>([]),[key]=useState(createIdempotencyKey);
  const candidates=useDrlResource<CandidateCollection>(props,plan?null:`/dot/${round.roundId}/ung-vien?${new URLSearchParams({...query,page:String(page),size:String(size)})}`);
  const metadata=useRef<CandidateCollection['meta']|null>(null);if(candidates.data)metadata.current=candidates.data.meta;
  const preview=useDrlCommand(props),commit=useDrlCommand(props,key),heading=useRef<HTMLHeadingElement>(null);
  useEffect(()=>{heading.current?.focus();heading.current?.scrollIntoView?.({block:'start'});},[]);
  const feedback=useRef<HTMLDivElement>(null);
  const [filtersExpanded,setFiltersExpanded]=useState(false);
  useEffect(()=>{if(preview.error||commit.error)feedback.current?.focus();},[preview.error,commit.error]);
  const busy=preview.busy||commit.busy;
  const options=metadata.current?.filters;
  const filteredClasses=options?.classes.filter(c=>!filters.unitId||c.unitId===filters.unitId)??[];
  const choice:Selection={mode,filters:query,classIds,studentIds};
  function changeFilter(field:keyof RosterFilters,value:string){setFilters(current=>({...current,[field]:value,...(field==='unitId'?{classId:'',mergedClassId:''}:{})}));}
  function applyFilters(){setPage(0);setQuery({...filters});setClassIds([]);setStudentIds([]);preview.clearError();}
  async function readPlan(){
    const result=await preview.run<RosterPlan>(`/dot/${round.roundId}/danh-sach/xem-truoc`,'POST',plan?.selection??choice);
    if(!result?.response)return;
    const next=result.response.data;setPlan(next);commit.clearError();
    setClasses(next.newClasses.map(c=>{const old=classes.find(x=>x.classId===c.classId);return old?{...c,leaderId:old.leaderId,advisorId:old.advisorId,leader:old.leader,advisor:old.unitId===c.unitId?old.advisor:old.advisor?{...old.advisor,eligible:false,reason:'Khoa quản lý lớp đã đổi. Cần chọn lại GVCN.'}:null}:c;}));
    setFaculties(next.newFaculties.map(f=>{const old=faculties.find(x=>x.unitId===f.unitId);return old?{...f,representativeId:old.representativeId,representative:old.representative}:f;}));
    heading.current?.focus();
  }
  async function save(){
    if(!plan)return;
    const result=await commit.run<RosterReceipt>(`/dot/${round.roundId}/danh-sach/bo-sung`,'POST',{selection:plan.selection,sourceToken:plan.sourceToken,assignments:{classes:classes.map(({classId,leaderId,advisorId})=>({classId,leaderId,advisorId})),faculties:faculties.map(({unitId,representativeId})=>({unitId,representativeId}))}});
    if(result?.response)onSaved(result.response.data);
  }
  const dirty=JSON.stringify(filters)!==JSON.stringify(query);
  return <section className="dr-roster-workspace" aria-label="Chọn và bổ sung sinh viên">
    <header className="dr-workspace-heading"><div><p className="eyebrow">DANH SÁCH XÉT · {round.roundCode}</p><h2 ref={heading} tabIndex={-1}>{plan?'Rà soát & bổ sung danh sách':'Chọn / Bổ sung sinh viên'}</h2></div><Button variant="ghost" disabled={busy} onClick={onClose}>Về danh sách đã chọn</Button></header>
    <ol className="dr-step-indicator" aria-label="Các bước chọn sinh viên"><li aria-current={!plan?'step':undefined}><span>1</span>Lọc & chọn sinh viên</li><li aria-current={plan?'step':undefined}><span>2</span>Rà soát theo Khoa</li></ol>
    <div className="dr-workspace-feedback" ref={feedback} tabIndex={-1} aria-label="Thông báo chọn sinh viên"><OrganizationError error={preview.error} onRetry={()=>void readPlan()}/><OrganizationError error={commit.error} onRetry={()=>void readPlan()}/>{plan&&commit.error&&<Button size="sm" disabled={busy} onClick={()=>void readPlan()}>Đọc lại phạm vi</Button>}</div>
    {plan?<>
      <div className="dr-selection-summary" role="status"><strong>{plan.toAddCount} SV thêm mới</strong><span>{plan.duplicateCount} bỏ qua trùng</span><span>{plan.ineligibleCount} không đạt</span><span>{plan.insufficientCount} chưa đủ dữ liệu</span></div>
      <RosterReview props={props} plan={plan} classes={classes} faculties={faculties} busy={busy} onClassChange={(id,role,person)=>setClasses(items=>items.map(c=>c.classId===id?{...c,[role==='LEADER'?'leaderId':'advisorId']:person.personId,[role==='LEADER'?'leader':'advisor']:person}:c))} onFacultyChange={(id,person)=>setFaculties(items=>items.map(f=>f.unitId===id?{...f,representativeId:person.personId,representative:person}:f))}/>
    </>:<div className="dr-candidate-layout">
      <button className="dr-filter-toggle" type="button" aria-expanded={filtersExpanded} onClick={()=>setFiltersExpanded(v=>!v)}>Bộ lọc sinh viên <span>{filtersExpanded?'Thu gọn':'Khoa · Lớp · Khóa · Hệ'}</span></button>
      <form className="dr-candidate-filters" data-expanded={filtersExpanded} onSubmit={e=>{e.preventDefault();applyFilters();}}>
        <h3>Phạm vi sinh viên</h3><div className="dr-filter-fields">
        <Select label="Khoa quản lý lớp" name="unitId" value={filters.unitId} disabled={!options||busy} onChange={e=>changeFilter('unitId',e.target.value)}><option value="">Tất cả Khoa</option>{options?.units.map(o=><option key={o.id} value={o.id}>{o.label}</option>)}</Select>
        <Select label="Lớp đánh giá" name="classId" value={filters.classId} disabled={!options||busy} onChange={e=>changeFilter('classId',e.target.value)}><option value="">Tất cả lớp</option>{filteredClasses.map(o=><option key={o.id} value={o.id}>{o.label}</option>)}</Select>
        <div className="dr-filter-pair"><Select label="Khóa tuyển sinh SV" value={filters.cohortId} disabled={!options||busy} onChange={e=>changeFilter('cohortId',e.target.value)}><option value="">Tất cả khóa</option>{options?.cohorts.map(o=><option key={o.id} value={o.id}>{o.label}</option>)}</Select>
        <Select label="Hệ đào tạo từ ngành" value={filters.trainingSystem} disabled={!options||busy} onChange={e=>changeFilter('trainingSystem',e.target.value)}><option value="">Tất cả hệ</option><option value="CN">CN</option><option value="KS">KS</option></Select></div>
        <Select label="Lớp ghép" value={filters.mergedClassId} disabled={!options||busy} onChange={e=>changeFilter('mergedClassId',e.target.value)}><option value="">Tất cả</option>{options?.mergedClasses.filter(c=>!filters.unitId||filteredClasses.some(cl=>cl.id===c.id)).map(o=><option key={o.id} value={o.id}>{o.label}</option>)}</Select>
        </div><div className="dr-filter-pair dr-filter-actions"><Button type="submit" variant="primary" disabled={!options||busy}>Lọc ứng viên</Button>
        <Button variant="ghost" disabled={busy} onClick={()=>{setFilters(emptyRosterFilters);setQuery(emptyRosterFilters);setPage(0);setClassIds([]);setStudentIds([]);}}>Bỏ bộ lọc</Button></div>
        <p className="dr-note">Khoa theo lớp; khóa và hệ theo từng SV.</p>
      </form>
      <div className="dr-candidates">
        <form className="dr-candidate-toolbar" onSubmit={e=>{e.preventDefault();applyFilters();}}><Input label="Tìm ứng viên SV" type="search" placeholder="MSSV hoặc họ tên…" value={filters.search} disabled={busy} onChange={e=>changeFilter('search',e.target.value)}/><Select label="Chế độ chọn" value={mode} disabled={busy} onChange={e=>setMode(e.target.value as Selection['mode'])}><option value="ALL">Toàn bộ kết quả lọc</option><option value="CLASSES">Theo lớp · Giữ bộ lọc</option><option value="STUDENTS">Chọn từng SV</option></Select><Button type="submit" disabled={busy||!options}>Tìm</Button></form>
        {dirty&&<p className="dr-filter-notice" role="status">Bộ lọc đã đổi. Nhấn Lọc ứng viên để cập nhật kết quả.</p>}
        {candidates.data&&<div className="dr-selection-summary"><strong>{candidates.data.page.totalElements} ứng viên</strong><span>{candidates.data.meta.summary.eligible} đạt</span><span>{candidates.data.meta.summary.ineligible} không đạt</span><span>{candidates.data.meta.summary.insufficient} chưa đủ dữ liệu</span></div>}
        {mode==='CLASSES'&&candidates.data&&<fieldset className="dr-class-checks"><legend>Chọn lớp trong kết quả lọc</legend>{candidates.data.meta.filters.classes.filter(c=>c.count).map(c=><CheckboxRow key={c.id} label={`${c.label} · ${c.count} SV`} checked={classIds.includes(c.id)} disabled={busy||candidates.loading||dirty} onChange={checked=>setClassIds(ids=>checked?[...ids,c.id]:ids.filter(x=>x!==c.id))}/>)}</fieldset>}
        <DataRegion {...candidates} hasData={!!candidates.data} onRetry={candidates.reload} source>
          {candidates.data&&(candidates.data.items.length?<Table caption="Ứng viên và điều kiện chọn" rows={candidates.data.items} rowKey={r=>r.studentId} columns={[
            ...(mode==='STUDENTS'?[{key:'choose',label:'Chọn',render:(r:CandidateCollection['items'][number])=><input type="checkbox" aria-label={`Chọn SV ${r.studentId}`} checked={studentIds.includes(r.studentId)} disabled={busy||candidates.loading||!r.allowedActions.includes('create')} onChange={e=>setStudentIds(ids=>e.target.checked?[...ids,r.studentId]:ids.filter(id=>id!==r.studentId))}/>}]:[]),
            {key:'student',label:'Sinh viên',render:r=><div className="dr-cell"><strong>{r.studentName}</strong><code>{r.studentCode}</code><span>{r.cohortLabel??'Chưa có khóa'} · {r.trainingSystem??'Chưa có hệ'}</span></div>},
            {key:'class',label:'Lớp / Khoa',render:r=><div className="dr-cell"><strong>{r.classLabel}</strong><span>{r.unitLabel}</span></div>},
            {key:'eligibility',label:'Điều kiện chọn',render:r=><div className="dr-cell"><Badge tone={r.eligibility==='ELIGIBLE'?'success':r.eligibility==='INSUFFICIENT'?'warning':'danger'}>{r.eligibility==='ELIGIBLE'?'Đạt':r.eligibility==='INSUFFICIENT'?'Chưa đủ dữ liệu':'Không đạt'}</Badge><span>{r.reason}</span>{r.alreadyInRound&&<Badge>Đã có · Bỏ qua trùng</Badge>}</div>},
          ]}/>:<StateView state="empty" title="Không có ứng viên khớp bộ lọc"/>)}
        </DataRegion>
        {candidates.data&&<Pager label="ứng viên SV" page={candidates.data.page} onChange={(p,s)=>{setPage(p);setSize(s);}}/>}
        <p className="dr-note dr-padded">Chỉ SV đạt được thêm. Trùng, không đạt và thiếu dữ liệu được báo riêng.</p>
      </div>
    </div>}
    <footer className="dr-workspace-footer"><p>{plan?(plan.requiresAssignments?'Đang mở · Phạm vi mới cần đủ người.':'Đã lập · Có thể hoàn thiện phân công sau.'):(mode==='ALL'?'Chọn toàn bộ kết quả lọc, bao gồm các trang tiếp theo.':mode==='CLASSES'?`Đã chọn ${classIds.length} lớp trong bộ lọc.`:`Đã chọn ${studentIds.length} sinh viên.`)}</p><div><Button disabled={busy} onClick={onClose}>Hủy</Button>{plan?<><Button disabled={busy} onClick={()=>{setPlan(null);commit.clearError();preview.clearError();}}>Đổi phạm vi chọn</Button><Button variant="primary" loading={commit.busy} disabled={preview.busy} onClick={()=>void save()}>Xác nhận bổ sung {plan.toAddCount} SV</Button></>:<Button variant="primary" icon="arrow-right" loading={preview.busy} disabled={!candidates.data||candidates.loading||!!candidates.error||dirty||mode==='CLASSES'&&!classIds.length||mode==='STUDENTS'&&!studentIds.length} onClick={()=>void readPlan()}>Xem trước phạm vi</Button>}</div></footer>
  </section>;
}
