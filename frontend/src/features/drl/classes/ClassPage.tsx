import { useRefreshOnReturn } from '../shared/useRefreshOnReturn';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ModalDialog, SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { closeClass, getClass, listClassBallots, type ClassStatus } from '../api/classes';
import { isId } from '../api/codec';

import { useDrlRead } from '../shared/useDrlRead';
import { useDocumentTitle } from '../shared/drlUi';
import { classSourceLabel, scoreText } from '../shared/display';
import { blockerLabel, classDate, classFailure } from './classModel';
import { ClassBallotPage } from './ClassBallotPage';
import { ClassDossierPage } from '../dossier/ClassDossierPage';
import drl from '../shared/DrlChrome.module.css';
import styles from '../scoring/Ballot.module.css';
import local from './Classes.module.css';

import { AssignedClassPage } from './AdvisorPage';
import { Paging } from '../shared/Paging';
import { location, classUrl, routeLink, type ClassProps as Props, type Location } from './ClassNavigation';

import { collectPages } from '../shared/collectPages';
import type { LeaderView } from './advisorModel';
import css from './Advisor.module.css';
import table from '../progress/RoundProgress.module.css';

export function ClassPage({ client, currentUrl, historyOnly, canRead, onNavigate }: Props) {
  const state = location(currentUrl, historyOnly);
  if (!canRead) return <StatePanel
    empty
    emptyTitle="Bạn không có quyền đọc lớp được giao"
    emptyMessage="Dữ liệu lớp đã được dọn khỏi màn hình." />;
  if (state.classId && !isId(state.classId) || state.ballotId && (!isId(state.ballotId) || !state.classId)) return <StatePanel empty emptyTitle="Mã lớp hoặc phiếu không hợp lệ" />;
  return <AssignedClassPage client={client} state={state} historyOnly={historyOnly} onNavigate={onNavigate}
    leader={view=><LeaderWorkspace {...view}/>}/>;
}

function LeaderWorkspace(view:LeaderView) {
  const {client,item,state,onNavigate,tabs,lost,updated}=view;
  const classId=item.classRoundId;
  const [visited,setVisited]=useState(false);
  useEffect(()=>{if (state.ballotId || state.section!=='assessment') setVisited(true);},[state.ballotId,state.section]);
  if (state.ballotId) return <LeaderBallots {...view}/>;
  if (state.section!=='assessment') return <ClassDossierPage {...view} classId={classId}
    section={state.section} sectionUrl={section=>classUrl(state,{section})}/>;
  return <>{tabs()}<ClassOverview client={client} state={state} onNavigate={onNavigate}
    onDenied={lost} updated={updated} initial={item} revisit={visited} panelId={view.panelId}/></>;
}

function LeaderBallots({client,item,state,onNavigate}:LeaderView) {
  const {classRoundId}=item;
  // A save removes a row from WAITING_CLASS. Keep this sequence until returning to the list.
  const load=useCallback((signal:AbortSignal)=>collectPages(page=>listClassBallots(client,classRoundId,
    state.status,state.keyword,page,100,signal)),[client,classRoundId,state.status,state.keyword]);
  const sequence=useDrlRead(load,item.scoreVisible);
  const rows=sequence.data?.filter(row=>row.selfConfirmed || row.lockedClassScoreSource) ?? [];
  const index=rows.findIndex(row=>row.ballotId===state.ballotId);
  const url=(i:number)=>{
    const row=rows[i];
    if (!row) return undefined;
    const position=sequence.data!.indexOf(row);
    return classUrl(state,{ballotId:row.ballotId,page:Math.floor(position/state.size)});
  };
  return <>{sequence.error && <button className={kit.btn} onClick={sequence.retry}>Đọc lại thứ tự sinh viên</button>}
    <ClassBallotPage key={state.ballotId} client={client} classId={classRoundId} ballotId={state.ballotId!}
      back={classUrl(state,{ballotId:undefined})} onNavigate={onNavigate}
      sequence={index<0?undefined:{index,total:rows.length,prev:url(index-1),next:url(index+1)}}/>
  </>;
}

function ClassOverview({ client, state, onNavigate, onDenied, updated, initial, revisit, panelId }: {
  client: AuthClient; state: Location; onNavigate: Props['onNavigate'];
  onDenied: () => void; updated:LeaderView['updated']; initial:LeaderView['item']; revisit:boolean; panelId:string;
}) {
  const classId = state.classId!;
  const [refresh, setRefresh] = useState(revisit ? 1 : 0),
    [lock, setLock] = useState(false),
    [blockerPage, setBlockerPage] = useState(0),
    [busy, setBusy] = useState(false);
  const [blockerSize, setBlockerSize] = useState(20);
  const [writeError, setWriteError] = useState<string>(),
    [notice, setNotice] = useState<string>(),
    [needsRead, setNeedsRead] = useState(false);
  const [keyword, setKeyword] = useState(state.keyword);
  const searchTimer = useRef<number>(undefined);
  const writing = useRef(false),
    active = useRef(true),
    feedback = useRef<HTMLDivElement>(null);
  const load = useCallback((signal: AbortSignal) => getClass(client, classId, signal), [client, classId]);
  const context = useDrlRead(load, refresh>0, refresh);
  const item = refresh ? context.data : initial;
  const selectedStatus = item?.classLockedAt && state.status==='BLOCKING' ? 'ALL' : item && !item.scoreVisible && !['ALL', 'WAITING_SELF'].includes(state.status) ? 'ALL' : state.status;
  const loadRows = useCallback((signal: AbortSignal) => listClassBallots(client, classId, selectedStatus, state.keyword, state.page, state.size, signal), [client, classId, selectedStatus, state.keyword, state.page, state.size]);
  const rows = useDrlRead(loadRows, !!item, refresh);
  const loadBlockers = useCallback((signal: AbortSignal) => listClassBallots(client, classId, 'BLOCKING', '', blockerPage, blockerSize, signal), [client, classId, blockerPage, blockerSize]);
  const blockers = useDrlRead(loadBlockers, lock && !!item?.scoreVisible, refresh);
  const denial = [context.error, rows.error, blockers.error].find(error => error instanceof ApiError && [401, 403, 404].includes(error.status));
  useEffect(() => {
    if (denial) onDenied();
    else if (item && refresh) updated(item);
  }, [denial, onDenied,item,updated,refresh]);
  const blockerCount = blockers.data?.page.totalElements;
  const countChanged = blockerCount !== undefined && blockerCount !== item?.blockerCount;
  const canLock = !busy && !needsRead && item?.blockerCount === 0 && blockerCount === 0
    && item.allowedActions.includes('lockClassScore');
  useDocumentTitle('Tổng quan lớp–đợt · Điểm rèn luyện');
  useEffect(() => {
    active.current = true;
    return () => {
      active.current = false;
    };
  }, []);
  useRefreshOnReturn(() => {
    if (!writing.current) setRefresh(value => value + 1);
  });
  useEffect(() => {
    setKeyword(state.keyword);
    return () => window.clearTimeout(searchTimer.current);
  }, [state.keyword, state.status, state.page, state.size]);
  function changeKeyword(next: string) {
    setKeyword(next);
    window.clearTimeout(searchTimer.current);
    if (next.trim() !== state.keyword) {
      searchTimer.current = window.setTimeout(() => {
        onNavigate(classUrl(state, { keyword: next.trim(), page: 0 }));
      }, next.trim() ? 300 : 0);
    }
  }
  function changeFilter(status: ClassStatus) {
    window.clearTimeout(searchTimer.current);
    onNavigate(classUrl(state, { keyword: keyword.trim(), status, page: 0 }));
  }
  function clearFilters() {
    window.clearTimeout(searchTimer.current);
    setKeyword('');
    onNavigate(classUrl(state, { keyword: '', status: 'ALL', page: 0 }));
  }
  useEffect(() => {
    if (!item || context.loading) return;
    setNeedsRead(false);
    if (needsRead && item.classLockedAt && writeError) {
      setLock(false);
      setWriteError(undefined);
      setNotice('Lớp đã chốt điểm. Kết quả đã được đối chiếu từ máy chủ.');
    }
  }, [item, context.loading, needsRead, writeError]);
  useEffect(() => {
    if (writeError || notice) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [writeError, notice]);
  async function submitLock() {
    if (writing.current || !canLock) return;
    writing.current = true;
    setBusy(true);
    setWriteError(undefined);
    setNotice(undefined);
    try {
      await closeClass(client, classId);
      if (!active.current) return;
      setNotice('Đã chốt điểm lớp.');
      setLock(false);
      setNeedsRead(true);
      setRefresh(value => value + 1);
    }
    catch (error) {
      if (!active.current) return;
      setWriteError(!(error instanceof ApiError) || error.status >= 500
        ? 'Chưa xác định được kết quả chốt. Hãy đọc lại lớp trước khi quyết định chốt tiếp.' : classFailure(error));
      setBlockerPage(0);
      setNeedsRead(true);
      setRefresh(value => value + 1);
    }
    finally {
      writing.current = false;
      if (active.current) setBusy(false);
    }
  }
  function readAgain() {
    setRefresh(value => value + 1);
  }
  if (denial) return null;
  return <section className={css.stack} role="tabpanel" id={panelId+'-panel-assessment'} aria-labelledby={panelId+'-tab-assessment'}>
    {context.loading && <StatePanel loading />}
    {context.error && <div role="alert" className={styles.message}>{notice ? 'Đã chốt thành công, nhưng chưa đọc lại được lớp. ' : ''}{classFailure(context.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={readAgain}>Thử đọc lại</button></div>}
    {item && <>
      <div className={css.bar}>
        <div>{item.classLockedAt ? <>
          <strong>Đã chốt điểm {classDate(item.classLockedAt)}</strong>
          <small>{item.classScoredCount} sinh viên được chấm · {item.expiredUnconfirmedCount} sinh viên không tự đánh giá</small>
        </> : <>
          <strong>Đã xác nhận {item.selfConfirmedCount}/{item.studentCount}
            {item.scoreVisible && <> · Đã chấm {item.classScoredCount}/{item.studentCount}</>}</strong>
          <small>{item.scoreVisible ? 'Hạn chấm điểm lớp '+classDate(item.classDeadline) : 'Bắt đầu đánh giá cấp lớp '+classDate(item.classStartAt)}</small>
        </>}</div>
        {item.lockOverviewAvailable &&
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={busy || needsRead}
          onClick={() => {
            setLock(true);
            setBlockerPage(0);
            setBlockerSize(20);
            setRefresh(value => value + 1);
          }}>Kiểm tra và chốt điểm</button>}
        {item.classLockedAt && !item.handover?.dossierCreatedAt && <button className={kit.btn}
          onClick={()=>onNavigate(classUrl(state,{section:'dossier'}))}>Hoàn thiện hồ sơ →</button>}
      </div>
      <div className={css.filters} role="search" aria-label="Lọc sinh viên trong lớp"
        onKeyDown={e=>{if(e.key==='Enter' && e.target instanceof HTMLInputElement) changeFilter(selectedStatus);}}>
        <SearchBox label="Tìm MSSV hoặc họ tên" placeholder="Tìm MSSV hoặc họ tên…" maxLength={200}
          value={keyword} onChange={changeKeyword} autoComplete="off" spellCheck={false} />
        <select aria-label="Trạng thái"
          className={kit.filterSelect + (selectedStatus !== 'ALL' ? ' ' + drl.selectActive : '')}
          value={selectedStatus}
          onChange={event => changeFilter(event.target.value as ClassStatus)}>
          <option value="ALL">Tất cả trạng thái</option>
          <option value="WAITING_SELF">Chờ SV xác nhận</option>
          {item.scoreVisible && <>
            <option value="WAITING_CLASS">Chờ chấm</option>
            <option value="CLASS_SAVED">Đã chấm</option>
            {!item.classLockedAt && <option value="BLOCKING">Cản trở chốt điểm</option>}
          </>}
        </select>
        {(state.keyword || selectedStatus !== 'ALL') && <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={clearFilters}>Xóa bộ lọc</button>}
      </div>
      {rows.loading && <StatePanel loading />}
      {rows.error && <div role="alert" className={styles.message}>{classFailure(rows.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={rows.retry}>Thử đọc lại danh sách</button></div>}
      {rows.data && (rows.data.items.length ? <>
        <div
          className={css.scroll}
          tabIndex={0}
          role="region"
          aria-label="Danh sách sinh viên, có thể cuộn ngang">
          <table className={table.table+' '+css.students} aria-label="Danh sách sinh viên">
            <thead>
              <tr>
                <th scope="col">MSSV</th>
                <th scope="col">Họ tên</th>
                {item.scoreVisible && <><th scope="col">Điểm SV</th><th scope="col">Điểm lớp</th></>}
                <th scope="col">{item.scoreVisible?'Trạng thái':'Tự đánh giá'}</th>
                {item.scoreVisible && <th scope="col">Thao tác</th>}
              </tr>
            </thead>
            <tbody>
              {rows.data.items.map(row => {
                const href = classUrl(state, { ballotId: row.ballotId });
                const editable=row.allowedActions.includes('update') && !item.classLockedAt;
                const expired=Date.parse(row.effectiveSelfDeadline)<=Date.parse(item.serverTime);
                return <tr key={row.ballotId}>
                  <td className={css.code} translate="no">{row.studentCode ?? '—'}</td>
                  <td>{row.studentName ?? '—'}</td>
                  {item.scoreVisible && <><td data-label="Điểm SV">{row.selfConfirmed?scoreText(row.selfTotal):'—'}</td>
                    <td data-label="Điểm lớp">{scoreText(row.lockedClassTotal??row.classTotal)}
                      {row.classRating && <small>{row.classRating}</small>}
                      {row.officeTotal!==null && <><small>CTSV {scoreText(row.officeTotal)}</small>
                        <small>Điểm cuối {scoreText(row.finalScore)} {row.finalRating}</small></>}</td></>}
                  <td data-label={item.scoreVisible?'Trạng thái':'Tự đánh giá'}>{row.lockedClassScoreSource ? classSourceLabel(row.lockedClassScoreSource)
                    : !row.selfConfirmed ? item.scoreVisible && expired?'Hết hạn tự đánh giá':'Chưa xác nhận'
                    : !item.scoreVisible?'Đã xác nhận':row.classScored?'Đã chấm':'Chờ chấm'}
                    {!row.selfConfirmed && row.extendedDeadline && <small>Gia hạn đến {classDate(row.effectiveSelfDeadline)}</small>}
                  </td>
                  {item.scoreVisible && <td className={css.open}>{row.selfConfirmed || row.lockedClassScoreSource
                    ? <a href={href} className={drl.tableLink} onClick={event=>routeLink(event,href,onNavigate)}>
                      {editable ? row.classScored?'Xem/Sửa':'Chấm điểm':'Xem phiếu'}</a> : '—'}</td>}
                </tr>;
              })}
            </tbody>
          </table>
        </div>
      </> : <StatePanel empty
        emptyTitle={state.page > 0 ? 'Trang sinh viên ngoài phạm vi' : state.keyword || selectedStatus !== 'ALL' ? 'Không có sinh viên khớp bộ lọc' : 'Chưa có sinh viên trong lớp–đợt'}
        emptyMessage={state.page > 0 ? 'Về trang đầu để xem danh sách sinh viên.' : state.keyword || selectedStatus !== 'ALL' ? 'Thử từ khóa khác hoặc xóa bộ lọc.' : 'Danh sách sinh viên chưa có dữ liệu để hiển thị.'} />)}
      {rows.data && <Paging
        page={state.page}
        size={state.size}
        total={rows.data.page.totalElements}
        pages={rows.data.page.totalPages}
        change={(page, size) => onNavigate(classUrl(state, { page, size }))} />}
    </>}
    <div ref={feedback} aria-live="polite">
      {notice && <p className={styles.message}>{notice}</p>}
      {writeError && <p role="alert" className={`${styles.message} ${styles.error}`}>{writeError}</p>}
      {needsRead && <button
        type="button"
        className={`${kit.btn} ${kit.btnSecondary}`}
        disabled={busy || context.loading}
        onClick={readAgain}>Thử đọc lại</button>}
    </div>
    {lock && item && <ModalDialog
      title="Chốt điểm lớp?"
      busy={busy}
      onClose={() => {
        if (!busy) setLock(false);
      }}
      footer={<>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnSecondary}`}
          disabled={busy}
          onClick={() => setLock(false)}>Quay lại</button>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={!canLock}
          onClick={() => void submitLock()}>Chốt điểm lớp</button>
      </>}>
      <div className={local.blockers}>
        <p>{item.className ?? 'Lớp đánh giá'} · {item.roundName}</p>
        <p>Sĩ số {item.studentCount} · Đã chấm {item.classScoredCount} · Không tự đánh giá, đã hết hạn {item.expiredUnconfirmedCount} (ghi nhận 0 điểm)</p>
        <p>Sau khi chốt, điểm, xác nhận và hạn của toàn lớp không thể sửa.</p>
        {blockers.loading && <StatePanel loading />}
        {blockers.error && <div role="alert">{classFailure(blockers.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={blockers.retry}>Thử đọc lại phiếu chặn</button></div>}
        {countChanged && <div role="alert">
          Số phiếu chặn đã thay đổi. Hãy đọc lại trước khi chốt. <button type="button" className={kit.btn} onClick={readAgain}>Thử đọc lại</button>
        </div>}
        {blockers.data && !countChanged && (blockers.data.items.length ? <>
          <p>Còn {item.blockerCount} phiếu chặn chốt.</p>
          <ul>
            {blockers.data.items.map(row => <li key={row.ballotId}>
              <strong>{row.studentName ?? 'Sinh viên'} · {row.studentCode ?? '—'}</strong>
              <p>{row.blockingReasons.map(blockerLabel).join('. ')}</p>
              {row.selfConfirmed && <a
                href={classUrl(state, { ballotId: row.ballotId })}
                onClick={event => routeLink(event, classUrl(state, { ballotId: row.ballotId }), onNavigate)}>{row.allowedActions.includes('update')?'Chấm điểm':'Xem phiếu'}</a>}
              {row.selfConfirmed && !row.allowedActions.includes('update') && <p>Liên hệ CTSV nếu cần gia hạn chấm điểm.</p>}
            </li>)}
          </ul>
        </> : blockers.data.page.totalElements > 0 ? <>
          <p>Còn {item.blockerCount} phiếu chặn chốt.</p>
          <p>Trang này không có phiếu chặn.</p>
        </> : <p>Đã đủ điều kiện chốt điểm lớp.</p>)}
        {blockers.data && !countChanged && <Paging
          page={blockerPage}
          size={blockerSize}
          total={blockers.data.page.totalElements}
          pages={blockers.data.page.totalPages}
          change={(page, size) => {
            setBlockerPage(page);
            setBlockerSize(size);
          }} />}
      </div>
    </ModalDialog>}
  </section>;
}
