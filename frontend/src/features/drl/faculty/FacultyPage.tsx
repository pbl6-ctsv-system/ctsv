import { useCallback, useId, useLayoutEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { EditorialTabs, ModalDialog, SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import { facultyRounds, type FacultyRound } from '../api/faculty';
import { progress } from '../api/results';
import { isId } from '../api/codec';
import { RoundStatusBadge } from '../shared/roundStatus';
import { useDrlRead } from '../shared/useDrlRead';
import { foldVietnamese, useDocumentTitle } from '../shared/drlUi';
import { semesterLabel, mainSemester } from '../shared/semester';
import { formatShortVnDateTime as date } from '../shared/format';
import { progressClassLabel, fmt } from '../shared/display';
import { FacultyScores } from '../results/FacultyScores';
import { SigningPanel } from '../dossier/SigningPanel';
import { loadClasses } from './facultyView';
import { FacultyList } from './FacultyList';
import chrome from '../shared/DrlChrome.module.css';
import layout from '../rounds/RoundsPage.module.css';
import css from './FacultyPage.module.css';

type Props = { client: AuthClient; currentUrl: string; onNavigate: (url: string) => void };
const path = '/don-vi/drl';
const urlFor = (scope: FacultyRound) => path+'?roundId='+scope.roundId+'&facultyRoundId='+scope.facultyRoundId;

function RoundPicker({ scopes, current, choose }: {
  scopes: FacultyRound[]; current: FacultyRound; choose: (r:FacultyRound)=>void;
}) {
  const [show,setShow] = useState(false);
  const [query,setQuery] = useState('');
  const rounds = [...new Map(scopes.map(r=>[r.roundId,r])).values()];
  const groups = new Map<string, FacultyRound[]>();
  for (const r of rounds) {
    if (!foldVietnamese([r.title,r.roundCode,semesterLabel(r)].join(' ')).includes(foldVietnamese(query.trim()))) continue;
    const year = mainSemester(r.semesterCode)?.years;
    const name = r.roundStatus === 'OPEN' ? 'Đang mở' : year ? 'Năm học '+year : 'Đã công bố';
    if (!groups.has(name)) groups.set(name,[]);
    groups.get(name)!.push(r);
  }
  const units = scopes.filter(r=>r.roundId===current.roundId);
  function close() { setShow(false); setQuery(''); }
  return <div className={css.row}>
    {units.length>1 && <select aria-label="Khoa" value={current.facultyRoundId}
      onChange={event=>choose(units.find(r=>r.facultyRoundId===event.target.value)!)}>
      {units.map(r=><option key={r.facultyRoundId} value={r.facultyRoundId}>{r.facultyName}</option>)}
    </select>}
    {rounds.length>1 && <button className={kit.btn} onClick={()=>setShow(true)}>Đổi đợt <Icon name="chevron-down" size={15}/></button>}
    {show && <ModalDialog title="Đổi đợt" onClose={close}>
      <SearchBox label="Tìm đợt" placeholder="Tìm tên, mã đợt hoặc học kỳ..." value={query} onChange={setQuery}/>
      {!groups.size && <p>Không tìm thấy đợt phù hợp.</p>}
      {[...groups].map(([name,items])=><div key={name} className={css.group}>
        <strong>{name}</strong>
        {items.map(r=><button key={r.roundId} className={css.option} aria-current={current.roundId===r.roundId}
          onClick={()=>{close(); choose(scopes.find(x=>x.roundId===r.roundId)!);}}>
          {r.title}<small>{semesterLabel(r)} · {r.roundCode} · {r.roundStatus==='OPEN'?'Đang mở':'Đã công bố'}</small>
        </button>)}
      </div>)}
    </ModalDialog>}
  </div>;
}

export function FacultyPage(props: Props) {
  const { client,currentUrl,onNavigate } = props;
  const params = new URL(currentUrl,window.location.origin).searchParams;
  const round = params.get('roundId'), unit = params.get('facultyRoundId'), root = params.get('classRoundId');
  const legacy = !unit && !round ? root : null;
  useDocumentTitle('Điểm rèn luyện cấp Khoa');
  const load = useCallback(async (signal:AbortSignal)=>{
    const scopes = await facultyRounds(client,signal);
    const match = legacy && isId(legacy) ? (await progress(client,undefined,0,signal,'',legacy)).items[0] : undefined;
    return {scopes,matched:match?.facultyRoundId};
  },[client,legacy]);
  const catalog = useDrlRead(load);
  const scopes = catalog.data?.scopes;
  const scope = scopes?.find(r=>(!round || r.roundId===round) && (!unit || r.facultyRoundId===unit)
    && (!legacy || catalog.data?.matched===r.facultyRoundId));
  return <div className={layout.workspace} data-class-workspace>
    {!scopes ? <StatePanel loading={catalog.loading} error={catalog.error} onRetry={catalog.retry}/> :
      !scopes.length ? <StatePanel empty emptyTitle="Chưa có đợt đánh giá" emptyMessage="Bạn chưa được giao lớp trong đợt đang mở hoặc đã công bố."
        emptyAction={<button className={kit.btn} onClick={catalog.retry}>Làm mới</button>}/> :
      !scope ? <StatePanel empty emptyTitle="Không tìm thấy đợt trong phạm vi được giao"
        emptyAction={<button className={kit.btn} onClick={()=>onNavigate(path)}>Về danh sách</button>}/> :
      <Workspace key={scope.facultyRoundId} {...props} scopes={scopes} scope={scope} params={params} refresh={catalog.retry}/>}
  </div>;
}

function Workspace({client,scope,scopes,params,onNavigate,refresh}: Props & {
  scope:FacultyRound; scopes:FacultyRound[]; params:URLSearchParams; refresh:()=>void;
}) {
  const id = useId();
  const archived = scope.roundStatus==='PUBLISHED';
  const records = params.get('tab')==='ho-so' || !!params.get('classRoundId') && !params.has('tab');
  const tab = records ? 'ho-so' : 'tien-do';
  const base = urlFor(scope);
  const list = base+'&tab='+tab;
  const [busy,setBusy] = useState(false);
  const [pendingFilter,setPendingFilter] = useState(0);
  const load = useCallback((signal:AbortSignal)=>loadClasses(client,scope,signal),[client,scope]);
  const data = useDrlRead(load);
  const current = params.get('classRoundId');
  const row = data.data?.sent.find(r=>r.classRoundId===current);
  const scores = params.get('view')==='diem';
  const [selection,setSelection] = useState<Set<string>>();
  const queue = data.data?.sent.filter(r=>!r.facultySignedAt && (!selection || selection.has(r.classRoundId))) ?? [];
  const index = row ? queue.indexOf(row) : -1;
  const target = (root:string, points=false)=>list+'&classRoundId='+root+(points?'&view=diem':'');
  const scroll = useRef(new Map<string,number>());
  const header = useRef<HTMLDivElement>(null);
  useLayoutEffect(()=>{
    const el=header.current?.parentElement;
    if (!el || !data.data) return;
    const key=current ?? tab;
    el.scrollTop=scroll.current.get(key) ?? 0;
    return ()=>{scroll.current.set(key,el.scrollTop);};
  },[current,tab,data.data]);
  function leave(url:string) { if (!busy) { if (current) data.retry(); onNavigate(url); } }
  function lost() { onNavigate(path); refresh(); }
  const tabs = [{id:'tien-do',label:archived?'Kết quả đợt':'Tiến độ'},{id:'ho-so',label:'Hồ sơ lớp'}];
  return <>
    <div ref={header} className={layout.workspaceHeader} inert={busy}>
      <div className={layout.workspaceInfo}>
        <div className={layout.workspaceTitleRow}><h1 className={chrome.pageTitle}>{scope.title}</h1>
          <RoundStatusBadge status={scope.roundStatus}/></div>
        <div className={layout.scope}>
          <span className={layout.term}>{semesterLabel(scope)}</span><span className={layout.term}>{scope.facultyName}</span>
          <span>{fmt(data.data?.total ?? scope.studentCount)} sinh viên · {data.data?.rows.length ?? scope.classCount} lớp</span>
          {scope.publishedAt && <span>Công bố {date(scope.publishedAt)}</span>}
        </div>
      </div>
      <RoundPicker scopes={scopes} current={scope} choose={r=>leave(urlFor(r))}/>
    </div>
    <div className={layout.tabs} inert={busy}><EditorialTabs baseId={id} ariaLabel="Đánh giá cấp Khoa"
      activeTab={tab} tabs={tabs} onSelect={next=>leave(base+'&tab='+next)}/></div>
    <section role="tabpanel" id={id+'-panel-'+tab} aria-labelledby={id+'-tab-'+tab} className={css.body}>
      {!data.data && <StatePanel loading={data.loading} error={data.error} onRetry={refresh}/>}
      {(['tien-do','ho-so'] as const).map(key=><div key={key} hidden={!!current || tab!==key || !data.data}>
        <FacultyList data={data.data} records={key==='ho-so'} archived={archived} active={!current && tab===key}
          params={params} refresh={data.retry} pendingFilter={pendingFilter}
          showPending={()=>{setPendingFilter(x=>x+1);onNavigate(base+'&tab=ho-so');}}
          open={(root,points,ids)=>{setSelection(ids);onNavigate(target(root,points));}}/>
      </div>)}
      {data.data && current && (!row || params.has('minutesDocumentId') && params.get('minutesDocumentId')!==row.minutesDocumentId
        || params.has('summaryDocumentId') && params.get('summaryDocumentId')!==row.summaryDocumentId
        ? <StatePanel empty emptyTitle="Liên kết hồ sơ không hợp lệ" emptyAction={<button onClick={()=>leave(list)}>Quay lại</button>}/>
        : scores ? <FacultyScores client={client} root={current} label={progressClassLabel(row)} back={()=>leave(list)} onLost={lost}/>
        : <SigningPanel key={current} client={client} classRoundId={current} documentType="BANG_TONG_HOP"
          documentId={row.summaryDocumentId!} minutesDocumentId={row.minutesDocumentId!} onBack={()=>leave(list)}
          faculty={{row,archived,semester:semesterLabel(scope),busy:setBusy,lost,position:index+1,count:queue.length,
            move:i=>leave(target(queue[i].classRoundId)),backLabel:records?'Danh sách hồ sơ':'Quay lại Tiến độ'}}/>)}
    </section>
  </>;
}
