import { classLabel } from '../shared/display';
import { SemesterFilters } from '../shared/SemesterFilters';
import { useCallback, useId, useLayoutEffect, useRef, useState } from 'react';
import { EditorialTabs, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import { getClass, listClasses, type ClassItem } from '../api/classes';
import { useDrlRead } from '../shared/useDrlRead';
import { BackArrow } from '../shared/BackArrow';
import { RoundStatusBadge } from '../shared/roundStatus';
import { useDocumentTitle } from '../shared/drlUi';
import { collectPages } from '../shared/collectPages';
import { mainSemester } from '../shared/semester';
import { classDate } from './classModel';
import { Paging } from '../shared/Paging';
import { classUrl, routeLink, type Location } from './ClassNavigation';
import { AdvisorStudents, AdvisorMeeting } from './AdvisorLists';
import { AdvisorDossier } from '../dossier/AdvisorDossier';
import layout from '../rounds/RoundsPage.module.css';
import drl from '../shared/DrlChrome.module.css';
import css from './Advisor.module.css';
import table from '../progress/RoundProgress.module.css';

import { work, termOf, byName, isAdvisor, type Props } from './advisorModel';

export function AssignedClassPage(props:Props) {
  const {client,historyOnly,state} = props;
  const [year,setYear] = useState('');
  const [half,setHalf] = useState('');
  const [changes,record] = useState(new Map<string,ClassItem>());
  const changed=useCallback((row:ClassItem)=>record(old=>new Map(old).set(row.classRoundId,row)),[]);
  const loadActive = useCallback((signal: AbortSignal) =>
    collectPages(page => listClasses(client, 'ACTIVE', page, 100, signal), { signal, key: row => row.classRoundId }), [client]);
  const loadHistory = useCallback((signal: AbortSignal) =>
    collectPages(page => listClasses(client, 'HISTORY', page, 100, signal), { signal, key: row => row.classRoundId }), [client]);
  const current = useDrlRead(loadActive, !historyOnly);
  const previous = useDrlRead(loadHistory);
  useDocumentTitle('Lớp được phân công · Điểm rèn luyện');
  const active = current.data ?? [];
  const history = previous.data ?? [];
  const past = historyOnly || state.lifecycle === 'HISTORY' || (current.data?.length === 0 && history.length > 0);
  const required = past ? previous : current;
  if (!required.data) return <StatePanel loading={required.loading} error={required.error} onRetry={required.retry}/>;
  const id = state.classId ?? (!past && active.length === 1 ? active[0].classRoundId : undefined);
  function refresh() {
    record(new Map());
    current.retry();
    previous.retry();
  }
  return <>
    {!past && previous.error && <div role="status" className={css.bar}>
      <span>Không tải được lịch sử lớp.</span>
      <button className={kit.btn} onClick={previous.retry}>Tải lại lịch sử</button>
    </div>}
    {id ? <Current key={id} {...props} id={id} multiple={active.length > 1} hasHistory={!!history.length}
      hasActive={!!active.length} refreshCatalog={refresh} changed={changed}/> :
      <Catalog {...props} past={past} rows={past ? history : active.map(row => changes.get(row.classRoundId) ?? row)}
        year={year} half={half} setYear={setYear} setHalf={setHalf} hasActive={!!active.length} refresh={refresh}/>}
  </>;
}

function Catalog({state,onNavigate,rows,past,year,half,setYear,setHalf,historyOnly,hasActive,refresh}:Props & {
  past:boolean; rows:ClassItem[]; year:string; half:string; setYear:(v:string)=>void; setHalf:(v:string)=>void;
  hasActive:boolean; refresh:()=>void;
}) {
  const uid = useId();
  const life = past ? 'HISTORY' : 'ACTIVE';
  const group = (r:ClassItem)=>mainSemester(r.semesterCode)?.years;
  const years = [...new Set(rows.map(group).filter(Boolean))].sort().reverse();
  const filtered = past ? rows.filter(r=>(!year || year===group(r)) && (!half || mainSemester(r.semesterCode)?.half===half))
    .sort((a,b)=>(group(b)??'').localeCompare(group(a)??'') || (b.publishedAt??'').localeCompare(a.publishedAt??'')) :
    [...rows].sort((a,b)=>work(a).order-work(b).order || byName.compare(classLabel(a),classLabel(b)));
  const {page,size} = state;
  const visible = filtered.slice(page*size,(page+1)*size);
  const go = (change:Partial<Location>)=>onNavigate(classUrl(state,{lifecycle:life,page:0,...change}));
  function link(row:ClassItem,sign=false) {
    const href = classUrl(state,{lifecycle:life,classId:row.classRoundId,section:sign || !past && !isAdvisor(row) && row.classLockedAt?'dossier':'assessment',
      classPage:page,classSize:size,page:0,size:20});
    return <a className={drl.tableLink} href={href} onClick={ev=>routeLink(ev,href,onNavigate)}>
      {past ? classLabel(row) : <>{sign?'Kiểm tra và ký':'Mở lớp'} <Icon name="arrow" size={15}/></>}</a>;
  }
  return <section className={layout.workspace}>
    <div className={css.bar}><h1 className={drl.pageTitle}>Danh sách lớp được giao</h1>
      <button className={kit.btn} onClick={refresh}>Làm mới</button></div>
    <EditorialTabs baseId={uid} ariaLabel="Lớp được phân công" activeTab={life} tabs={[
      {id:'ACTIVE',label:'Hiện hành',disabled:historyOnly || !hasActive && past},{id:'HISTORY',label:'Lịch sử'}]}
      onSelect={lifecycle=>go({lifecycle:lifecycle as Location['lifecycle']})}/>
    <div role="tabpanel" id={uid+'-panel-'+life} aria-labelledby={uid+'-tab-'+life} className={css.stack}>
      {past && !hasActive && <p>Hiện không có lớp đang đánh giá.</p>}
      {past && rows.length>0 && <div className={css.filters}>
        <SemesterFilters years={years} year={year} half={half} setYear={setYear} setHalf={setHalf}
          resetPage={() => go({})}/>
      </div>}
      {!visible.length ? <StatePanel empty emptyTitle={page>0?'Trang lớp ngoài phạm vi':rows.length?'Không có lớp phù hợp':'Không có lớp được phân công'}/> :
        past ? <div className={css.scroll}><table className={table.table}><thead><tr>
          <th>Lớp</th><th>Đợt đánh giá</th><th>Học kỳ</th><th>Sinh viên</th><th>Ngày công bố</th>
        </tr></thead>{[...new Set(visible.map(group))].map(y=><tbody key={y??'other'}>
          <tr><th scope="rowgroup" colSpan={5}>{y?'Năm học '+y:'Học kỳ khác'}</th></tr>
          {visible.filter(r=>group(r)===y).map(r=><tr key={r.classRoundId}>
            <th scope="row">{link(r)}</th><td>{r.roundName}</td><td>{termOf(r)}</td>
            <td>{r.studentCount}</td><td>{r.publishedAt?classDate(r.publishedAt):'—'}</td></tr>)}
        </tbody>)}</table></div> : visible.map(row=>{
          const task = work(row);
          return <article key={row.classRoundId} className={css.card}>
            <div><h2>{classLabel(row)}</h2><p>{termOf(row)} · {row.facultyName} · {row.studentCount} sinh viên</p>
              <small>{row.roundName}</small></div>
            <div><p>{task.label}</p>{link(row,task.order<2)}</div>
          </article>;
        })}
      <Paging page={page} size={size} pages={Math.ceil(filtered.length/size)} total={filtered.length}
        change={(page,size)=>go({page,size})}/>
    </div>
  </section>;
}

function Current({id,changed,leader,state,client,onNavigate,multiple,hasHistory,hasActive,refreshCatalog}:Props & {
  id:string; changed:(row:ClassItem)=>void; multiple:boolean; hasHistory:boolean; hasActive:boolean; refreshCatalog:()=>void;
}) {
  const uid = useId();
  const [denied,deny] = useState(false);
  const lost=useCallback(()=>deny(true),[]);
  const [busy,setBusy] = useState(false);
  const [revision,update] = useState(0);
  const [meetingVisited,visit] = useState(state.section==='meeting');
  const [dossierVisited,readDossier] = useState(state.section==='dossier');
  const [latest,setLatest] = useState<ClassItem>();
  const accept=useCallback((row:ClassItem)=>{
    setLatest(row);
    changed(row);
  },[changed]);
  const container = useRef<HTMLDivElement>(null);
  const positions = useRef(new Map<string,number>());
  const load = useCallback((signal:AbortSignal)=>getClass(client,id,signal),[client,id]);
  const read = useDrlRead(load,true,revision);
  const {ballotId} = state;
  const section = !state.classId && read.data?.roundStatus==='OPEN' && !isAdvisor(read.data) && read.data.classLockedAt
    ? 'dossier' : state.section;
  useLayoutEffect(()=>{
    if(section==='dossier') readDossier(true);
    if(section==='meeting') visit(true);
  },[section]);
  useLayoutEffect(()=>{
    const el=container.current;
    if(!el || !read.data) return;
    const key=ballotId || section;
    el.scrollTop=positions.current.get(key)??0;
    return ()=>{positions.current.set(key,el.scrollTop);};
  },[section,ballotId,read.data]);
  useLayoutEffect(()=>{
    if (read.data && revision) changed(read.data);
  },[read.data,revision,changed]);
  const item=read.data && (latest??read.data);
  if (denied) return <StatePanel empty emptyTitle="Không còn quyền xem dữ liệu lớp"
    emptyAction={<><button className={kit.btn} onClick={()=>{deny(false);setLatest(undefined);update(n=>n+1);}}>Thử đọc lại</button>
      <button className={kit.btn} onClick={()=>{onNavigate('/lop/drl');refreshCatalog();}}>Về danh sách lớp</button></>}/>;
  if (!item) return <StatePanel loading={read.loading} error={read.error} onRetry={refreshCatalog}/>;
  if (!item.readRoles?.length) return <StatePanel empty emptyTitle="Chưa xác định được vai trò trên lớp"/>;
  const lead=!isAdvisor(item);
  const past=item.roundStatus==='PUBLISHED';
  const current:Location={...state,section,classId:id,lifecycle:past?'HISTORY':'ACTIVE'};
  const list=classUrl(current,{classId:undefined,keyword:'',status:'ALL',section:'assessment',ballotId:undefined,
    page:state.classPage??0,size:state.classSize??20,classPage:undefined,classSize:undefined});
  const change=(next:Location['section'])=>{
    if (!busy) onNavigate(classUrl(current,{section:next,ballotId:undefined}));
  };
  const view={client,item,state:current,onNavigate,lost,refresh:()=>{setLatest(undefined);update(n=>n+1);}};
  const tabs = (select=change)=><div inert={busy} className={layout.tabs}>
    <EditorialTabs baseId={uid} activeTab={section} ariaLabel="Công việc của lớp"
      tabs={[{id:'assessment',label:past?'Kết quả sinh viên':'Sinh viên'},{id:'meeting',label:'Họp lớp'},{id:'dossier',label:'Hồ sơ lớp'}]}
      onSelect={select}/>
  </div>;
  const panel = (content:React.ReactNode)=><section className={css.body} role="tabpanel"
    id={uid+'-panel-'+section} aria-labelledby={uid+'-tab-'+section}>{content}</section>;
  const task=work(item);
  return <div className={layout.workspace} ref={container} data-class-workspace>
    <div inert={busy} className={css.stack}>
      {(multiple || past) && <a href={list} className={css.back} onClick={e=>routeLink(e,list,onNavigate)}>
        <BackArrow/>{past?'Lịch sử đánh giá':'Về danh sách lớp'}</a>}
      <div className={layout.workspaceHeader}>
        <div className={layout.workspaceInfo}>
          <div className={layout.workspaceTitleRow}><h1 className={drl.pageTitle}>{classLabel(item)}</h1>
            {lead && !past ? <span className={css.stage}>{item.scoreVisible && !item.classLockedAt && Date.parse(item.serverTime)<Date.parse(item.classDeadline)
              ? 'Đang chấm điểm' : task.label}</span> : <RoundStatusBadge status={item.roundStatus}/>}</div>
          <div className={layout.scope}><span>{termOf(item)}</span><span>{item.facultyName}</span>
            <span>{item.studentCount} sinh viên</span></div>
          {(multiple || past) && <small>{item.roundName}</small>}
        </div>
        {(past?hasActive:multiple || hasHistory) && <button className={kit.btn}
          onClick={()=>onNavigate(!past && multiple ? list : '/lop/drl?roundLifecycle='+(past?'ACTIVE':'HISTORY'))}>
          Đổi lớp <Icon name="chevron-down" size={16}/></button>}
      </div>
    </div>
    {lead && !past && !(section==='meeting' && item.handover?.dossierCreatedAt)
      ? leader({...view,updated:accept,busy:setBusy,tabs,panelId:uid})
      : <>{tabs()}{panel(<>
      {(!lead || past) && <div hidden={section!=='assessment'}><AdvisorStudents {...view}/></div>}
      {!item.scoreVisible && section!=='assessment' ? <StatePanel empty emptyTitle="Chưa đến khung lớp"
        emptyMessage={'Thông tin họp và hồ sơ mở từ '+classDate(item.classStartAt)+'.'}/> :
        item.scoreVisible && <>
          {(meetingVisited || section==='meeting') && <div hidden={section!=='meeting'}><AdvisorMeeting {...view}/></div>}
          {(!lead || past) && (dossierVisited || section==='dossier') && <div hidden={section!=='dossier'}>
            <AdvisorDossier {...view} busy={setBusy} change={change} updated={accept}/>
          </div>}
        </>}
    </>)}</>}
  </div>;
}
