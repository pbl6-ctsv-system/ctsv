import { useCallback, useEffect, useRef, useState, type MouseEvent } from 'react';
import { EditorialTabs, ModalDialog, PaginationBar, SearchBox, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { closeClass, getClass, listClassBallots, listClasses, type ClassItem, type ClassStatus } from '../api/classes';
import { isId } from '../api/codec';
import type { Lifecycle } from '../api/personal';
import { useDrlRead } from '../shared/useDrlRead';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { blockerLabel, classDate, classFailure, classSourceLabel, scoreText } from './classModel';
import { ClassBallotPage } from './ClassBallotPage';
import { ClassContext } from './ClassContext';
import { ClassDossierPage, CLASS_TABS, type ClassSection } from '../dossier/ClassDossierPage';
import drl from '../shared/DrlChrome.module.css';
import styles from '../personal/Personal.module.css';
import local from './Classes.module.css';

type Props = { client: AuthClient; currentUrl: string; historyOnly: boolean; canRead: boolean; onNavigate: (url: string) => void };
type Location = { lifecycle: Lifecycle; classId?: string; ballotId?: string; classPage?: number; classSize?: number; keyword: string; status: ClassStatus; page: number; size: number; section: ClassSection };
function location(currentUrl: string, historyOnly: boolean): Location {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const page = Number(params.get('page'));
  const classPage = Number(params.get('classPage'));
  return {
    section: params.get('classSection') === 'meeting' ? 'meeting' : params.get('classSection') === 'dossier' ? 'dossier' : 'assessment',
    lifecycle: historyOnly || params.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE', classId: params.get('classRoundId') ?? undefined,
    ballotId: params.get('ballotId') ?? undefined, classPage: Number.isInteger(classPage) && classPage > 0 && classPage <= 2147483647 ? classPage : undefined,
    classSize: [20, 50, 100].includes(Number(params.get('classSize'))) ? Number(params.get('classSize')) : undefined,
    keyword: params.get('keyword') ?? '', status: (['ALL', 'WAITING_SELF', 'WAITING_CLASS', 'CLASS_SAVED', 'BLOCKING'].includes(params.get('status') ?? '') ? params.get('status') : 'ALL') as ClassStatus,
    page: Number.isInteger(page) && page >= 0 && page <= 2147483647 ? page : 0, size: [20, 50, 100].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20
  };
}
function classUrl(state: Location, changes: Partial<Location> = {}): string {
  const next = { ...state, ...changes };
  const params = new URLSearchParams({ roundLifecycle: next.lifecycle });
  if (next.classId) params.set('classRoundId', next.classId);
  if (next.classId && next.section !== 'assessment') params.set('classSection', next.section);
  if (next.ballotId) params.set('ballotId', next.ballotId);
  if (next.classPage) params.set('classPage', String(next.classPage));
  if (next.classSize) params.set('classSize', String(next.classSize));
  if (next.keyword) params.set('keyword', next.keyword);
  if (next.status !== 'ALL') params.set('status', next.status);
  if (next.page) params.set('page', String(next.page));
  if (next.size !== 20) params.set('size', String(next.size));
  return '/lop/drl?' + params;
}
function routeLink(event: MouseEvent<HTMLAnchorElement>, url: string, navigate: Props['onNavigate']) {
  if (isPlainClick(event)) {
    event.preventDefault();
    navigate(url);
  }
}
function Paging({ page, size, total, pages, change }: { page: number; size: number; total: number; pages: number; change: (page: number, size: number) => void }) {
  if (total <= 20 && page === 0) return null;
  if (page >= pages) return <button
    type="button"
    className={`${kit.btn} ${kit.btnSecondary}`}
    onClick={() => change(0, size)}>Về trang đầu</button>;
  return <PaginationBar
    page={{ number: page, size, totalElements: total, totalPages: pages }}
    pageSizeOptions={[20, 50, 100]}
    onPageChange={nextPage => change(nextPage, size)}
    onPageSizeChange={nextSize => change(0, nextSize)} />;
}
function ClassProgress({ item }: { item: ClassItem }) {
  return <dl className={local.facts} aria-label="Tiến độ toàn lớp">
      <div>
        <dt>Sĩ số</dt>
        <dd>{item.studentCount}</dd>
      </div>
      <div>
        <dt>SV đã xác nhận</dt>
        <dd>{item.selfConfirmedCount} / {item.studentCount}</dd>
      </div>
      <div>
        <dt>Xác nhận GVCN</dt>
        <dd>{item.advisorConfirmed ? 'Đã ký đủ hai văn bản' : 'Chưa ký đủ'}</dd>
      </div>
      {item.scoreVisible && <>
        <div>
          <dt>LT thực sự đã chấm</dt>
          <dd>{item.classScoredCount} / {item.studentCount}</dd>
        </div>
        <div>
          <dt>{item.classLockedAt ? 'Hoàn tất sau chốt' : 'Phiếu chặn chốt'}</dt>
          <dd>{item.classLockedAt ? item.completedCount : item.blockerCount}</dd>
        </div>
      </>}
    </dl>;
}
function ClassSchedule({ item }: { item: ClassItem }) {
  return <dl className={drl.factStrip}>
      <div>
        <dt>Bắt đầu chấm lớp</dt>
        <dd>{classDate(item.classStartAt)}</dd>
      </div>
      <div>
        <dt>Hạn chấm lớp</dt>
        <dd>{classDate(item.classDeadline)}</dd>
      </div>
      <div>
        <dt>Khung chấm lớp</dt>
        <dd>
          {item.scoreVisible ? 'Đã bắt đầu' : 'Chưa đến khung lớp'}
        </dd>
      </div>
    </dl>;
}
export function ClassPage({ client, currentUrl, historyOnly, canRead, onNavigate }: Props) {
  const state = location(currentUrl, historyOnly);
  if (!canRead) return <StatePanel
    empty
    emptyTitle="Bạn không có quyền đọc lớp được giao"
    emptyMessage="Dữ liệu lớp đã được dọn khỏi màn hình." />;
  if (state.classId && !isId(state.classId) || state.ballotId && (!isId(state.ballotId) || !state.classId)) return <StatePanel empty emptyTitle="Mã lớp hoặc phiếu không hợp lệ" />;
  return state.classId ? <ClassWorkspace
    key={`${client.sessionGeneration()}:${state.classId}`}
    client={client}
    classId={state.classId}
    state={state}
    onNavigate={onNavigate} /> : <AssignedClasses
      client={client}
      state={state}
      historyOnly={historyOnly}
      onNavigate={onNavigate} />;
}
function ClassWorkspace({ client, classId, state, onNavigate }: { client: AuthClient; classId: string; state: Location; onNavigate: Props['onNavigate'] }) {
  const [dossierCreatedAt, setDossierCreatedAt] = useState<string | null>();
  const [denial, setDenial] = useState<Error>();
  const denyOverview = useCallback((error: Error) => {
    setDossierCreatedAt(undefined);
    setDenial(error);
  }, []);
  const listUrl = classUrl(state, { classId: undefined, ballotId: undefined, classPage: undefined, classSize: undefined, keyword: '', status: 'ALL', page: state.classPage ?? 0, size: state.classSize ?? 20, section: 'assessment' });
  if (denial) return <section className={styles.page}>
    <header className={styles.header}>
      <h1 className={styles.title}>Tổng quan lớp–đợt</h1>
      <a href={listUrl} onClick={event => routeLink(event, listUrl, onNavigate)}>Về danh sách lớp</a>
    </header>
    <div role="alert" className={styles.message}>{classFailure(denial)} <button type="button" className={kit.btn} onClick={() => setDenial(undefined)}>Thử đọc lại</button></div>
  </section>;
  return state.ballotId ? <ClassBallotPage
    key={`${client.sessionGeneration()}:${state.classId}:${state.ballotId}`}
    client={client}
    classId={classId}
    ballotId={state.ballotId}
    back={classUrl(state, { ballotId: undefined })}
    onNavigate={onNavigate} />
    : state.section !== 'assessment' ? <ClassDossierPage
      key={`${client.sessionGeneration()}:${state.classId}`}
      client={client}
      classId={classId}
      section={state.section}
      sectionUrl={section => classUrl(state, { section })}
      listUrl={listUrl}
      dossierCreatedAt={dossierCreatedAt}
      onDossierState={setDossierCreatedAt}
      onNavigate={onNavigate} />
    : <ClassOverview
      key={`${client.sessionGeneration()}:${state.classId}`}
      client={client}
      state={state}
      listUrl={listUrl}
      onDenied={denyOverview}
      dossierCreatedAt={dossierCreatedAt}
      onNavigate={onNavigate} />;
}
function AssignedClasses({ client, state, historyOnly, onNavigate }: { client: AuthClient; state: Location; historyOnly: boolean; onNavigate: Props['onNavigate'] }) {
  const load = useCallback((signal: AbortSignal) => listClasses(client, state.lifecycle, state.page, state.size, signal), [client, state.lifecycle, state.page, state.size]);
  const { data, loading, error, retry } = useDrlRead(load);
  const heading = useRef<HTMLHeadingElement>(null);
  useEffect(() => {
    if (document.activeElement === document.body) heading.current?.focus();
  }, []);
  useDocumentTitle('Danh sách lớp được giao · Điểm rèn luyện');
  return <section className={styles.page}>
    <h1 className={styles.title} ref={heading} tabIndex={-1}>Danh sách lớp được giao</h1>
    <EditorialTabs<Lifecycle>
      baseId="drl-class-lifecycle"
      ariaLabel="Vòng đời đợt đánh giá"
      activeTab={state.lifecycle}
      tabs={[
        { id: 'ACTIVE', label: 'Hiện hành', disabled: historyOnly },
        { id: 'HISTORY', label: 'Lịch sử' },
      ]}
      onSelect={value => onNavigate(classUrl(state, { lifecycle: value, page: 0 }))}
    />
    <div
      className={styles.tabPanel}
      role="tabpanel"
      id={`drl-class-lifecycle-panel-${state.lifecycle}`}
      aria-labelledby={`drl-class-lifecycle-tab-${state.lifecycle}`}>
      {historyOnly && <p className={styles.context}>Chỉ xem lịch sử</p>}
      {loading && <StatePanel loading />}
      {error && <div role="alert" className={styles.message}>{classFailure(error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={retry}>Thử đọc lại</button></div>}
      {data && (data.items.length ? <>
        <div
          className={`${drl.tableFrame} ${styles.tableScroll}`}
          tabIndex={0}
          role="region"
          aria-label="Danh sách lớp, có thể cuộn ngang">
          <table className={local.table}>
            <thead>
              <tr>
                <th scope="col">Lớp / Đợt / Học kỳ</th>
                <th scope="col">Trạng thái</th>
                <th scope="col">Lịch chấm lớp</th>
                <th scope="col">Tiến độ</th>
                <th scope="col">Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map(item => {
                const href = classUrl(state, { classId: item.classRoundId, classPage: state.page, classSize: state.size, page: 0 });
                return <tr key={item.classRoundId}>
                  <td>
                    <strong>{item.className ?? item.classCode ?? 'Lớp đánh giá'}</strong>
                    <small>{item.roundName}</small>
                    <small>{item.semesterName ?? '—'}</small>
                  </td>
                  <td>
                    {item.roundStatus === 'PUBLISHED' ? 'Đã công bố' : item.classLockedAt ? 'Đã chốt điểm lớp' : item.scoreVisible ? 'Đang đánh giá cấp lớp' : 'Chưa đến khung lớp'}
                  </td>
                  <td>
                    {classDate(item.classStartAt)}
                    <small>Đến {classDate(item.classDeadline)}</small>
                  </td>
                  <td>SV xác nhận {item.selfConfirmedCount}/{item.studentCount}{item.scoreVisible && <small>LT đã chấm {item.classScoredCount}/{item.studentCount}</small>}</td>
                  <td>
                    <a href={href} className={drl.tableLink} onClick={event => routeLink(event, href, onNavigate)}>Mở lớp</a>
                  </td>
                </tr>;
              })}
            </tbody>
          </table>
        </div>
      </> : <StatePanel empty
        emptyTitle={state.page > 0 ? 'Trang lớp ngoài phạm vi' : 'Chưa có lớp được giao'}
        emptyMessage={state.page > 0 ? 'Về trang đầu để xem các lớp được giao.' : 'Không có lớp thuộc vòng đời đang xem.'} />)}
      {data && <Paging
        page={state.page}
        size={state.size}
        total={data.page.totalElements}
        pages={data.page.totalPages}
        change={(page, size) => onNavigate(classUrl(state, { page, size }))} />}
    </div>
  </section>;
}
function ClassOverview({ client, state, onNavigate, dossierCreatedAt, listUrl, onDenied }: {
  client: AuthClient; state: Location; onNavigate: Props['onNavigate']; dossierCreatedAt?: string | null;
  listUrl: string; onDenied: (error: Error) => void;
}) {
  const classId = state.classId!;
  const [refresh, setRefresh] = useState(0),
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
  const context = useDrlRead(load, true, refresh);
  const item = context.data;
  const selectedStatus = item && !item.scoreVisible && !['ALL', 'WAITING_SELF'].includes(state.status) ? 'ALL' : state.status;
  const loadRows = useCallback((signal: AbortSignal) => listClassBallots(client, classId, selectedStatus, state.keyword, state.page, state.size, signal), [client, classId, selectedStatus, state.keyword, state.page, state.size]);
  const rows = useDrlRead(loadRows, !!item, refresh);
  const loadBlockers = useCallback((signal: AbortSignal) => listClassBallots(client, classId, 'BLOCKING', '', blockerPage, blockerSize, signal), [client, classId, blockerPage, blockerSize]);
  const blockers = useDrlRead(loadBlockers, lock && !!item?.scoreVisible, refresh);
  const denial = [context.error, rows.error, blockers.error].find(error => error instanceof ApiError && [401, 403, 404].includes(error.status));
  useEffect(() => {
    if (denial) onDenied(denial);
  }, [denial, onDenied]);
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
  useEffect(() => {
    const refreshOnReturn = () => {
      if (!writing.current) setRefresh(value => value + 1);
    };
    const visible = () => {
      if (!document.hidden) refreshOnReturn();
    };
    window.addEventListener('focus', refreshOnReturn);
    document.addEventListener('visibilitychange', visible);
    return () => {
      window.removeEventListener('focus', refreshOnReturn);
      document.removeEventListener('visibilitychange', visible);
    };
  }, []);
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
  return <section className={styles.page + ' ' + local.overview}>
    {item ? <ClassContext context={item} listUrl={listUrl} onNavigate={onNavigate} dossierCreatedAt={dossierCreatedAt}>
      <EditorialTabs<ClassSection> baseId="drl-class-section" ariaLabel="Công việc của lớp" activeTab="assessment" tabs={CLASS_TABS}
        onSelect={section => onNavigate(classUrl(state, { section }))} />
    </ClassContext> : <header className={styles.header}>
      <h1 className={styles.title}>Tổng quan lớp–đợt</h1>
      <a href={listUrl} onClick={event => routeLink(event, listUrl, onNavigate)}>Về danh sách lớp</a>
    </header>}
    {context.loading && <StatePanel loading />}
    {context.error && <div role="alert" className={styles.message}>{notice ? 'Đã chốt thành công, nhưng chưa đọc lại được lớp. ' : ''}{classFailure(context.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={readAgain}>Thử đọc lại</button></div>}
    {item && <>
      <div className={styles.tabPanel} role="tabpanel" id="drl-class-section-panel-assessment" aria-labelledby="drl-class-section-tab-assessment">
      <ClassSchedule item={item} />
      <div className={local.filters} role="search" aria-label="Lọc sinh viên trong lớp">
        <div className={local.filterControls}>
        <SearchBox label="Tìm MSSV hoặc họ tên" placeholder="Tìm MSSV hoặc họ tên…" maxLength={200}
          value={keyword} onChange={changeKeyword} className={local.searchFilter} autoComplete="off" spellCheck={false} />
        <select aria-label="Trạng thái"
          className={kit.filterSelect + (selectedStatus !== 'ALL' ? ' ' + drl.selectActive : '')}
          value={selectedStatus}
          onChange={event => changeFilter(event.target.value as ClassStatus)}>
          <option value="ALL">Tất cả</option>
          <option value="WAITING_SELF">Chờ SV xác nhận</option>
          {item.scoreVisible && <>
            <option value="WAITING_CLASS">Chờ LT chấm</option>
            <option value="CLASS_SAVED">LT đã chấm</option>
            <option value="BLOCKING">Chặn chốt</option>
          </>}
        </select>
        {(state.keyword || selectedStatus !== 'ALL') && <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={clearFilters}>Xóa bộ lọc</button>}
        </div>
        <ClassProgress item={item} />
      </div>
      {rows.loading && <StatePanel loading />}
      {rows.error && <div role="alert" className={styles.message}>{classFailure(rows.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={rows.retry}>Thử đọc lại danh sách</button></div>}
      {rows.data && (rows.data.items.length ? <>
        <div
          className={`${drl.tableFrame} ${styles.tableScroll}`}
          tabIndex={0}
          role="region"
          aria-label="Danh sách sinh viên, có thể cuộn ngang">
          <table className={local.table}>
            <thead>
              <tr>
                <th scope="col">MSSV</th>
                <th scope="col">Họ tên</th>
                <th scope="col">Điểm cá nhân</th>
                <th scope="col">Điểm lớp</th>
                <th scope="col">Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {rows.data.items.map(row => {
                const href = classUrl(state, { ballotId: row.ballotId });
                return <tr key={row.ballotId}>
                  <td translate="no">{row.studentCode ?? '—'}</td>
                  <td>{row.studentName ?? '—'}</td>
                  <td className={local.scoreCell}>
                    {item.scoreVisible && <span className={local.scoreValue}>{scoreText(row.selfTotal)}</span>}
                    <small>{row.selfConfirmed ? 'Đã xác nhận' : 'Chưa xác nhận'}</small>
                    {!row.selfConfirmed && item.scoreVisible && <small>{row.selfTotal === '0.0' ? 'Đã hết hạn' : 'Còn hạn tự đánh giá'}</small>}
                    {!item.scoreVisible && <small>Chưa đến khung xem điểm</small>}
                  </td>
                  <td className={local.scoreCell}>
                    {item.scoreVisible ? <>
                      <span className={local.scoreValue}>{scoreText(row.classTotal)} {row.classRating}</span>
                      {row.officeTotal !== null && <>
                        <small>CTSV {scoreText(row.officeTotal)}</small>
                        <small>Điểm cuối {scoreText(row.finalScore)}{row.finalRating && ` · ${row.finalRating}`}</small>
                      </>}
                      <small>{row.classScored ? 'Đã chấm' : 'Chưa chấm'}</small>
                      {row.classTotal !== null && item.roundStatus !== 'PUBLISHED' && <small>Chưa chính thức</small>}
                      {row.lockedClassScoreSource && <small>{classSourceLabel(row.lockedClassScoreSource)}</small>}
                    </> : <small>Chưa đến khung xem điểm</small>}
                  </td>
                  <td>{item.scoreVisible
                    ? <a href={href} className={drl.tableLink} onClick={event => routeLink(event, href, onNavigate)}>Mở phiếu</a>
                    : '—'}</td>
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
      {item.lockOverviewAvailable && <section className={local.lockSection}>
        <p>Chốt điểm toàn lớp · Không thể hoàn tác</p>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={busy || needsRead}
          onClick={() => {
            setLock(true);
            setBlockerPage(0);
            setBlockerSize(20);
            setRefresh(value => value + 1);
          }}>Chốt điểm lớp</button>
      </section>}
      </div>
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
        <p>Sĩ số {item.studentCount} · LT thực sự đã chấm {item.classScoredCount} · Chưa tự đánh giá đã hết hạn {item.expiredUnconfirmedCount}</p>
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
              <a
                href={classUrl(state, { ballotId: row.ballotId })}
                onClick={event => routeLink(event, classUrl(state, { ballotId: row.ballotId }), onNavigate)}>Mở phiếu</a>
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
