import { collectPages } from '../shared/collectPages';
import { useCallback, useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, StatePanel } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { semesters, statistics, type Semester, type SemesterClass } from '../api/results';
import { mainSemester, semesterLabel } from '../shared/semester';
import { useDrlRead } from '../shared/useDrlRead';
import { SemesterStatistics } from './SemesterStatistics';
import chrome from '../shared/DrlChrome.module.css';
import workspace from '../rounds/RoundsPage.module.css';
import table from '../progress/RoundProgress.module.css';
import css from './Semester.module.css';

type Props = { client:AuthClient; currentUrl:string; onNavigate:(path:string,replace?:boolean)=>void };
const yearOf = (term:Semester)=>mainSemester(term.semesterCode)?.years ?? 'Khác';
const base = '/quan-ly/drl/ket-qua';

export function ResultsPage({client,currentUrl,onNavigate}:Props) {
  const load = useCallback(async(signal:AbortSignal)=>{
    return collectPages(page => semesters(client, page, signal), { signal });
  },[client]);
  const {data:terms,error,loading,retry} = useDrlRead(load);
  const params = new URL(currentUrl,window.location.origin).searchParams;
  const selected = terms?.find(t=>t.semesterId===params.get('semesterId'));
  const term = selected ?? terms?.[0];
  const round = selected ? (params.get('roundId') ?? '') : '';
  const choose = (id:string,roundId='',replace=false)=>{
    const query = new URLSearchParams({semesterId:id});
    if(roundId) query.set('roundId',roundId);
    onNavigate(base+'?'+query,replace);
  };
  useEffect(()=>{
    if(term && !selected) choose(term.semesterId,'',true);
  },[term,selected]);
  return <section className={workspace.listPage+' '+css.page} key={term?.semesterId}>
    <div className={chrome.pageHeader}>
      <h1 className={chrome.pageTitle}>Thống kê</h1>
      <button className={table.link} onClick={retry}>Làm mới</button>
    </div>
    {!terms ? <StatePanel loading={loading} error={error} onRetry={retry}/> :
      !term ? <NoticeBanner tone="info">Chưa có học kỳ đã công bố.</NoticeBanner> :
        <StatisticsScope {...{client,term,terms,round,choose}}/>}
  </section>;
}

function StatisticsScope({client,term,terms,round,choose}:{
  client:AuthClient; term:Semester; terms:Semester[]; round:string; choose:(id:string,round?:string)=>void;
}) {
  const [catalog,remember] = useState<SemesterClass[]>([]);
  const [lost,setLost] = useState(false);
  const read = useCallback((signal:AbortSignal)=>statistics(client,term.semesterId,signal,round),
    [client,term.semesterId,round]);
  const {data,error,loading,retry} = useDrlRead(read,!lost);
  useEffect(()=>{if(data) remember(data.catalog);},[data]);
  const rounds = new Map((data?.catalog ?? catalog).map(c=>[c.roundId,c]));
  const year=yearOf(term);
  const years=[...new Set(terms.map(yearOf))];
  if(lost || error instanceof ApiError && error.status===403)
    return <NoticeBanner tone="err">Không còn quyền xem thống kê.</NoticeBanner>;
  const message=error instanceof ApiError && error.code==='DRL_ROUND_RATING_SCALE_INVALID'
    ? new Error('Xếp loại đã công bố nằm ngoài sáu mức quy định. Cần đối chiếu dữ liệu học kỳ.') : error;
  return <>
    <div className={css.scope}>
      <label>Năm học<select value={year} onChange={e=>choose(terms.find(t=>yearOf(t)===e.target.value)!.semesterId)}>
        {years.map(y=><option key={y}>{y}</option>)}
      </select></label>
      <label>Học kỳ<select value={term.semesterId} onChange={e=>choose(e.target.value)}>
        {terms.filter(t=>yearOf(t)===year).map(t=><option key={t.semesterId} value={t.semesterId}>
          {semesterLabel(t).split(' · ')[0]}
        </option>)}
      </select></label>
      <label>Đợt đánh giá<select value={round} onChange={e=>choose(term.semesterId,e.target.value)}>
        <option value="">Tất cả đợt đã công bố</option>
        {round && !rounds.has(round) && <option value={round}>{loading?'Đang tải…':'Đợt không khả dụng'}</option>}
        {[...rounds.values()].map(c=><option key={c.roundId} value={c.roundId}>
          {c.roundName.startsWith(c.roundCode)?c.roundName:c.roundCode+' · '+c.roundName}
        </option>)}
      </select></label>
    </div>
    {!data ? <StatePanel loading={loading} error={message} onRetry={retry}/> :
      <SemesterStatistics key={round} client={client} data={data} onLost={()=>setLost(true)}/>}
  </>;
}
