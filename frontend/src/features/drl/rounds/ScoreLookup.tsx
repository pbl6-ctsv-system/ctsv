import { fmt } from '../shared/display';
import { BackArrow } from '../shared/BackArrow';
import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { NoticeBanner, PaginationBar, SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { lookupScores, type LookupClass, type ScoreRow } from '../api/adjustments';
import { RosterFilters } from '../roster/CandidateTables';
import { emptyFilters } from '../roster/selection';
import { useDrlRead } from '../shared/useDrlRead';
import { ReviewDialog } from './ReviewDialog';
import { classOptions, useScoreSearch } from '../results/scoreSearch';
import { BallotDialog } from '../results/BallotDialog';
import { displayScore, difference } from './adjustmentView';
import { AdjustmentDialog, type Proposal } from './AdjustmentDialog';
import type { ReloadRound } from './AdjustmentTab';
import css from './AdjustmentTab.module.css';

type Props = {
  client: AuthClient; roundId: string; active: boolean; reloadRound: ReloadRound;
  target?: { id:string }; readOnly: boolean; initialQuery: string; semesterId?: string; published: boolean; progress?: () => void;
};
type Selection = { row: ScoreRow; group: LookupClass; mode: 'adjust' | 'history' | 'ballot' | 'pdf' };

export function ScoreLookup({target, readOnly, initialQuery, semesterId, published, client, roundId, active, reloadRound, progress}: Props) {
  const [filters,setFilters] = useState(emptyFilters);
  const [status,setStatus] = useState('');
  const [size,setSize] = useState(20);
  const [page,setPage] = useState(0);
  const {input,term,keyword,searchPage,setSearchPage,query,submit} = useScoreSearch(initialQuery,active);
  const [selection,select] = useState<Selection>();
  const [lastFile,setLastFile] = useState<Proposal>();
  const [notice,setNotice] = useState('');
  const root = useRef<HTMLElement>(null);
  const restore = useRef<number | undefined>(undefined);
  const facultyRoundId = [...filters[1]][0];
  const classRoundId = [...filters[4]][0];
  const index = term ? searchPage : page;
  const changePage = term ? setSearchPage : setPage;
  useEffect(() => {
    if (!active) { select(undefined); setNotice(''); setLastFile(undefined); }
  },[active]);
  const read = useCallback((signal:AbortSignal) => lookupScores(client,roundId,{
    page:index, size, keyword, facultyRoundId, classRoundId, adjusted:status ? status === 'yes' : undefined,
  },signal),[client,roundId,index,size,keyword,facultyRoundId,classRoundId,status]);
  const {data,loading,error,retry} = useDrlRead(read,active && term === keyword);
  useEffect(() => {
    if (!(error instanceof ApiError)) return;
    if (error.status === 403 || error.status === 404) setLastFile(undefined);
    if (error.status === 404) void reloadRound();
  },[error,reloadRound]);
  const meta = data?.meta;
  useEffect(() => {
    if (!target) return;
    const next = emptyFilters();
    next[4] = new Set([target.id]);
    setFilters(next);
    setStatus('');
    setPage(0);
    setSearchPage(0);
    query('');
  }, [target]);
  const wasPublished = useRef(published);
  useEffect(() => {
    if (!wasPublished.current && published) {
      if (readOnly) setStatus('');
      if (!meta?.published) retry();
    }
    wasPublished.current = published;
  }, [published,meta,retry,readOnly]);
  useEffect(() => {
    if (!published && meta?.published) void reloadRound();
    if (published || meta?.published) {
      setLastFile(undefined);
      setNotice('');
      select(prev => prev?.row.published ? prev : undefined);
    }
  }, [published,meta,reloadRound]);
  const options = useMemo(()=>classOptions(meta?.classes ?? [],facultyRoundId),[meta,facultyRoundId]);
  const filtered = !!(status || facultyRoundId || classRoundId);
  const scroll = () => root.current?.closest<HTMLElement>('[role=tabpanel]')?.parentElement;
  useLayoutEffect(() => {
    if (!data) return;
    if (index && index >= data.page.totalPages) {
      changePage(Math.max(0,data.page.totalPages-1));
      return;
    }
    const container = scroll();
    if (restore.current !== undefined && container) {
      container.scrollTop = restore.current;
      restore.current = undefined;
    }
  },[data,index,changePage]);
  const beforeSearch = useRef(0);
  function search(value:string) {
    const next = value.trim();
    if (!term && next) beforeSearch.current = scroll()?.scrollTop ?? 0;
    query(value);
    if (next === term) return;
    if (!next) restore.current = beforeSearch.current;
    setNotice('');
  }
  function clear() {
    setStatus(''); setFilters(emptyFilters()); setPage(0); setNotice('');
  }
  function refresh() {
    restore.current = scroll()?.scrollTop ?? 0;
    select(undefined);
    retry();
  }
  if (!active) return null;
  if (published && meta && !meta.published)
    return <StatePanel error={new Error('Cần tải lại kết quả đã công bố.')} onRetry={retry}/>;
  const official = published || meta?.published;
  const row = selection?.row;
  const group = selection?.group;
  return <section ref={root} aria-label={official ? 'Kết quả đợt' : readOnly ? 'Rà soát điểm' : 'Điều chỉnh điểm'} className={css.stack} data-published={!!official}>
    {target && progress && <button className={css.link} onClick={progress}><BackArrow /> Quay lại Tiến độ</button>}
    {notice && <NoticeBanner tone="ok">{notice}</NoticeBanner>}
    {meta && <div className={css.summary}>
      <strong>{fmt(meta.eligibleCount)} {official ? 'sinh viên' : readOnly ? 'SV thuộc lớp đã được Khoa ký' : 'SV đủ điều kiện'}</strong>
      <span>{fmt(meta.adjustedCount)} SV đã điều chỉnh</span>
      {!official && <span>Chưa chính thức</span>}
    </div>}
    {!official && meta?.eligibleCount === 0 && !term && !filtered ? <div className={css.empty}>
      {readOnly ? <strong>Chưa có lớp được Khoa ký</strong> :
        <><strong>Chưa có lớp đủ điều kiện điều chỉnh</strong>Có thể điều chỉnh điểm sau khi Khoa ký hồ sơ lớp.</>}
      <div className={css.row}>
        {progress && <button className={css.link} onClick={progress}>Xem tiến độ</button>}
        <button className={kit.btn} onClick={retry}>Làm mới</button>
      </div>
    </div> : <>
      <div className={css.toolbar}>
        <form className={css.find} onSubmit={event => { event.preventDefault(); submit(); }}>
          <SearchBox label="Tìm MSSV, họ tên" placeholder="Tìm MSSV, họ tên..." value={input} onChange={search} maxLength={200}/>
        </form>
        {!term && <>
          <RosterFilters columns={[1,4]} className={css.filters} single filters={filters}
            options={options}
            onSelect={(i,value) => {
              const next = filters.slice();
              next[i] = new Set(value ? [value] : []);
              if (i === 1) next[4] = new Set();
              setFilters(next); setPage(0); setNotice('');
            }}/>
          <select aria-label="Tình trạng điều chỉnh" value={status} onChange={event => {
            setStatus(event.target.value); setPage(0); setNotice('');
          }}>
            <option value="">Tất cả tình trạng</option>
            <option value="yes">Đã điều chỉnh</option>
            <option value="no">Chưa điều chỉnh</option>
          </select>
        </>}
        {!official && <button className={kit.btn} onClick={() => { setNotice(''); refresh(); }} disabled={loading || term !== keyword}>Làm mới</button>}
      </div>
      {term ? <div className={css.row}>
        <span role="status">{data ? 'Tìm thấy ' + fmt(data.page.totalElements) + ' sinh viên trong toàn đợt'
          : term.length < 2 && !keyword ? 'Nhập thêm ký tự hoặc nhấn Enter.' : 'Tìm trong toàn đợt'}</span>
        <button className={css.link} onClick={() => search('')}>{filtered ? 'Quay lại bộ lọc' : 'Xóa tìm kiếm'}</button>
      </div> : filtered && <button className={css.link} onClick={clear}>Xóa bộ lọc</button>}
      {!data ? <StatePanel loading={loading} error={error} onRetry={retry}/> :
        !data.items.length ? <p>{official || readOnly ? 'Không tìm thấy sinh viên phù hợp trong đợt này.' : 'Không tìm thấy sinh viên phù hợp trong phạm vi điều chỉnh.'}
          {term && official && semesterId && <a className={css.link} target="_blank" rel="noopener noreferrer"
            href={'/quan-ly/drl/ket-qua?semesterId='+semesterId}> Xem thống kê học kỳ ↗</a>}</p> :
        <table className={css.table} aria-label="Điểm sinh viên">
          <thead><tr><th>Sinh viên</th><th>Lớp đánh giá</th><th>Lớp chốt</th><th className={css.office}>CTSV</th><th>{official ? 'Điểm cuối' : 'Điểm hiện tại'}</th><th>Thao tác</th></tr></thead>
          <tbody>{data.items.map(item => {
            const scope = data.classes.get(item.classRoundId)!;
            const changed = item.officeTotal !== null;
            const delta = difference(item.lockedClassTotal,item.finalScore);
            function open(mode:Selection['mode']) { setNotice(''); select({mode,row:item,group:scope}); }
            return <tr key={item.ballotId} className={row?.ballotId === item.ballotId ? css.changed : undefined}>
              <th scope="row">{item.studentName}<small>{item.studentCode}</small></th>
              <td>{scope.className}{term && <small>{scope.facultyName}</small>}</td>
              <td data-label="Lớp chốt">{displayScore(item.lockedClassTotal)}</td>
              <td className={css.office}>{item.officeTotal === null ? '—' : displayScore(item.officeTotal)}</td>
              <td data-label={official ? 'Điểm cuối' : 'Hiện tại'}><strong>{displayScore(item.finalScore)} · {item.finalRating}</strong>
                {changed && <small className={delta ? css.compactDelta : undefined}>{delta ? 'CTSV ' + delta : 'Đã điều chỉnh'}</small>}</td>
              <td><div className={css.row}>
                {(readOnly || !changed || !item.allowedActions.includes('adjust')) &&
                  <button className={css.link} onClick={() => open('ballot')}>Xem phiếu</button>}
                {changed && <button className={css.link} onClick={() => open('history')}>Lịch sử</button>}
                {!readOnly && item.allowedActions.includes('adjust') && <button className={css.link} onClick={() => open('adjust')}>Điều chỉnh</button>}
              </div></td>
            </tr>;
          })}</tbody>
        </table>}
      {data && data.page.totalElements > 0 && <PaginationBar page={data.page} pageSizeOptions={[20,50,100]}
        onPageSizeChange={n=>{setSize(n);setPage(0);setSearchPage(0);}}
        onPageChange={n=>{changePage(n);restore.current=0;}}/>}
    </>}
    {selection && row && group && (selection.mode === 'pdf' ?
      <ReviewDialog client={client} roundId={roundId} classRoundId={row.classRoundId} onClose={()=>select(undefined)}/> :
      selection.mode === 'ballot' ?
      <BallotDialog client={client} round={roundId} root={row.classRoundId} id={row.ballotId}
        actions={official && <>
          <button className={css.link} onClick={()=>select({...selection,mode:'pdf'})}>Hồ sơ đã ký</button>
          {row.officeTotal !== null && <button className={css.link} onClick={()=>select({...selection,mode:'history'})}>Lịch sử điều chỉnh</button>}
        </>} close={()=>select(undefined)} onLost={refresh}/>:
      <AdjustmentDialog client={client} roundId={roundId} row={row} initial={selection.mode}
        className={group.className} faculty={group.facultyName} maximum={meta?.maxScore} lastFile={lastFile}
        onClose={()=>select(undefined)} onLost={refresh} reloadRound={reloadRound}
        onSaved={(entry,proposal)=>{
          setLastFile(proposal);
          const verb = entry.previousScore === entry.finalScore ? 'đính chính' : 'điều chỉnh điểm';
          const removed = !term && status === 'no' ? ' Sinh viên không còn thuộc bộ lọc Chưa điều chỉnh.' : '';
          setNotice('Đã ' + verb + ' cho ' + row.studentName + ' · ' + row.studentCode + ' · ' +
            displayScore(entry.previousScore) + ' → ' + displayScore(entry.finalScore) + '.' + removed);
          refresh();
        }}/>)}
  </section>;
}
