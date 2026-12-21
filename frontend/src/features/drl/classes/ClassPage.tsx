import { useCallback, useEffect, useRef, useState, type MouseEvent } from 'react';
import { EditorialTabs, ModalDialog, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { closeClass, getClass, listClassBallots, listClasses, type ClassItem, type ClassStatus } from '../api/classes';
import { isId } from '../api/codec';
import type { Lifecycle } from '../api/personal';
import { useDrlRead } from '../shared/useDrlRead';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { blockerLabel, classDate, classFailure, classSourceLabel, scoreText } from './classModel';
import { ClassBallotPage } from './ClassBallotPage';
import drl from '../shared/DrlChrome.module.css';
import styles from '../personal/Personal.module.css';
import local from './Classes.module.css';

type Props = { client: AuthClient; currentUrl: string; historyOnly: boolean; canRead: boolean; onNavigate: (url: string) => void };
type Location = { lifecycle: Lifecycle; classId?: string; ballotId?: string; classPage?: number; classSize?: number; keyword: string; status: ClassStatus; page: number; size: number };
function location(currentUrl: string, historyOnly: boolean): Location {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const page = Number(params.get('page'));
  const classPage = Number(params.get('classPage'));
  return {
    lifecycle: historyOnly || params.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE', classId: params.get('classRoundId') ?? undefined,
    ballotId: params.get('ballotId') ?? undefined, classPage: Number.isInteger(classPage) && classPage > 0 && classPage <= 2147483647 ? classPage : undefined,
    classSize: [20, 50, 100].includes(Number(params.get('classSize'))) ? Number(params.get('classSize')) : undefined,
    keyword: params.get('keyword') ?? '', status: (['ALL', 'WAITING_SELF', 'WAITING_CLASS', 'CLASS_SAVED', 'BLOCKING'].includes(params.get('status') ?? '') ? params.get('status') : 'ALL') as ClassStatus,
    page: Number.isInteger(page) && page >= 0 && page <= 2147483647 ? page : 0, size: [20, 50, 100].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20
  };
}
export function classUrl(state: Location, changes: Partial<Location> = {}): string {
  const next = { ...state, ...changes };
  const params = new URLSearchParams({ roundLifecycle: next.lifecycle });
  if (next.classId) params.set('classRoundId', next.classId);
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
function Facts({ item }: { item: ClassItem }) {
  return <>
    <p className={styles.context}>{item.className ?? item.classCode ?? 'Lớp đánh giá'} · {item.roundName} · {item.semesterName ?? 'Học kỳ'}</p>
    <dl className={local.facts}>
      <div>
        <dt>Sĩ số</dt>
        <dd>{item.studentCount}</dd>
      </div>
      <div>
        <dt>SV đã xác nhận</dt>
        <dd>{item.selfConfirmedCount} / {item.studentCount}</dd>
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
    </dl>
    <dl className={drl.factStrip}>
      <div>
        <dt>Bắt đầu chấm lớp</dt>
        <dd>{classDate(item.classStartAt)}</dd>
      </div>
      <div>
        <dt>Hạn chấm lớp</dt>
        <dd>{classDate(item.classDeadline)}</dd>
      </div>
      <div>
        <dt>Trạng thái</dt>
        <dd>
          {item.roundStatus === 'PUBLISHED' ? 'Đã công bố' : item.classLockedAt ? 'Đã chốt điểm lớp' : item.scoreVisible ? 'Đang đánh giá cấp lớp' : 'Chưa đến khung lớp'}
        </dd>
      </div>
    </dl>
  </>;
}
export function ClassPage({ client, currentUrl, historyOnly, canRead, onNavigate }: Props) {
  const state = location(currentUrl, historyOnly);
  if (!canRead) return <StatePanel
    empty
    emptyTitle="Bạn không có quyền đọc lớp được giao"
    emptyMessage="Dữ liệu lớp đã được dọn khỏi màn hình." />;
  if (state.classId && !isId(state.classId) || state.ballotId && (!isId(state.ballotId) || !state.classId)) return <StatePanel empty emptyTitle="Mã lớp hoặc phiếu không hợp lệ" />;
  return state.classId ? state.ballotId ? <ClassBallotPage
    key={`${client.sessionGeneration()}:${state.classId}:${state.ballotId}`}
    client={client}
    classId={state.classId}
    ballotId={state.ballotId}
    back={classUrl(state, { ballotId: undefined })}
    onNavigate={onNavigate} />
    : <ClassOverview
      key={`${client.sessionGeneration()}:${state.classId}`}
      client={client}
      state={state}
      onNavigate={onNavigate} />
    : <AssignedClasses
      client={client}
      state={state}
      historyOnly={historyOnly}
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
      </> : <StatePanel empty emptyTitle="Chưa có lớp được giao" emptyMessage="Không có lớp thuộc vòng đời đang xem." />)}
      {data && <Paging
        page={state.page}
        size={state.size}
        total={data.page.totalElements}
        pages={data.page.totalPages}
        change={(page, size) => onNavigate(classUrl(state, { page, size }))} />}
    </div>
  </section>;
}
function ClassOverview({ client, state, onNavigate }: { client: AuthClient; state: Location; onNavigate: Props['onNavigate'] }) {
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
  }, [state.keyword]);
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
    if (!item || writing.current || needsRead || !item.allowedActions.includes('lockClassScore')) return;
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
  const listUrl = classUrl(state, { classId: undefined, ballotId: undefined, classPage: undefined, classSize: undefined, keyword: '', status: 'ALL', page: state.classPage ?? 0, size: state.classSize ?? 20 });
  return <section className={styles.page}>
    <header className={styles.header}>
      <h1 className={styles.title}>Tổng quan lớp–đợt</h1>
      <a href={listUrl} onClick={event => routeLink(event, listUrl, onNavigate)}>Về danh sách lớp</a>
    </header>
    {context.loading && <StatePanel loading />}
    {context.error && <div role="alert" className={styles.message}>{notice ? 'Đã chốt thành công, nhưng chưa đọc lại được lớp. ' : ''}{classFailure(context.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={readAgain}>Thử đọc lại</button></div>}
    {item && <>
      <Facts item={item} />
      <form
        className={local.filters}
        onSubmit={event => {
          event.preventDefault();
          onNavigate(classUrl(state, { keyword: keyword.trim(), page: 0 }));
        }}>
        <input
          aria-label="Tìm MSSV hoặc họ tên"
          placeholder="Tìm MSSV hoặc họ tên"
          maxLength={200}
          value={keyword}
          onChange={event => setKeyword(event.target.value)} />
        <button type="submit" className={`${kit.btn} ${kit.btnSecondary}`}>Tìm kiếm</button>
        <label>Trạng thái <select
          value={selectedStatus}
          onChange={event => onNavigate(classUrl(state, { status: event.target.value as ClassStatus, page: 0 }))}>
          <option value="ALL">Tất cả</option>
          <option value="WAITING_SELF">Chờ SV xác nhận</option>
          {item.scoreVisible && <>
            <option value="WAITING_CLASS">Chờ LT chấm</option>
            <option value="CLASS_SAVED">LT đã chấm</option>
            <option value="BLOCKING">Chặn chốt</option>
          </>}
        </select></label>
      </form>
      {rows.loading && <StatePanel loading />}
      {rows.error && <div role="alert" className={styles.message}>{classFailure(rows.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={rows.retry}>Thử đọc lại danh sách</button></div>}
      {rows.data && (rows.data.items.length ? <>
        <p className={styles.scrollHint}>Kéo ngang để xem đủ điểm và thao tác.</p>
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
                <th scope="col">SV xác nhận</th>
                {item.scoreVisible && <>
                  <th scope="col">LT chấm</th>
                  <th scope="col">Điểm cá nhân</th>
                  <th scope="col">Điểm lớp</th>
                  <th scope="col">Thao tác</th>
                </>}
              </tr>
            </thead>
            <tbody>
              {rows.data.items.map(row => {
                const href = classUrl(state, { ballotId: row.ballotId });
                return <tr key={row.ballotId}>
                  <td translate="no">{row.studentCode ?? '—'}</td>
                  <td>{row.studentName ?? '—'}</td>
                  <td>
                    {row.selfConfirmed ? 'Đã xác nhận' : 'Chưa xác nhận'}
                    {!row.selfConfirmed && item.scoreVisible && <small>{row.selfTotal === '0.0' ? 'Đã hết hạn' : 'Còn hạn tự đánh giá'}</small>}
                  </td>
                  {item.scoreVisible && <>
                    <td>{row.classScored ? 'Đã chấm' : 'Chưa chấm'}</td>
                    <td className={styles.numeric}>{scoreText(row.selfTotal)}</td>
                    <td className={styles.numeric}>
                      {scoreText(row.classTotal)}
                      {row.classTotal !== null && item.roundStatus !== 'PUBLISHED' && <small>Chưa chính thức</small>}
                      {row.lockedClassScoreSource && <small>{classSourceLabel(row.lockedClassScoreSource)}</small>}
                    </td>
                    <td>
                      <a href={href} className={drl.tableLink} onClick={event => routeLink(event, href, onNavigate)}>Mở phiếu</a>
                    </td>
                  </>}
                </tr>;
              })}
            </tbody>
          </table>
        </div>
      </> : <StatePanel empty emptyTitle="Không có phiếu phù hợp" emptyMessage="Hãy điều chỉnh tìm kiếm hoặc trạng thái." />)}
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
          disabled={busy || needsRead || !item.allowedActions.includes('lockClassScore') || blockers.loading || !!blockers.error}
          onClick={() => void submitLock()}>Chốt điểm lớp</button>
      </>}>
      <div className={local.blockers}>
        <p>{item.className ?? 'Lớp đánh giá'} · {item.roundName}</p>
        <p>Sĩ số {item.studentCount} · LT thực sự đã chấm {item.classScoredCount} · Chưa tự đánh giá đã hết hạn {item.expiredUnconfirmedCount}</p>
        <p>Sau khi chốt, điểm, xác nhận và hạn của toàn lớp không thể sửa.</p>
        {blockers.loading && <StatePanel loading />}
        {blockers.error && <div role="alert">{classFailure(blockers.error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={blockers.retry}>Thử đọc lại phiếu chặn</button></div>}
        {blockers.data && (blockers.data.items.length ? <>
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
        {blockers.data && <Paging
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
