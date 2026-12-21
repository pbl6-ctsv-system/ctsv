import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import { EditorialTabs, ModalDialog, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { getPersonal, listPersonal, writePersonal, type Lifecycle, type PersonalDetail } from '../api/personal';
import { isId } from '../api/codec';
import { useDrlRead } from '../shared/useDrlRead';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { CriteriaTable } from './CriteriaTable';
import { detailScores, evaluateScores, formatTenths, preparePersonal, statusLabel, writable, type Scores, type ScoreIssue } from './personalModel';
import drl from '../shared/DrlChrome.module.css';
import styles from './Personal.module.css';

type Props = { client: AuthClient; currentUrl: string; historyOnly: boolean; canRead: boolean; onNavigate: (url: string) => void };
const date = (value: string) => new Intl.DateTimeFormat('vi-VN', { dateStyle: 'short', timeStyle: 'short', timeZone: 'Asia/Ho_Chi_Minh' }).format(new Date(value));
function failure(error: unknown): string {
  if (error instanceof ApiError) {
    const messages: Record<string, string> = {
      DRL_INDIVIDUAL_SCORE_CONFIRMED: 'Phiếu đã được xác nhận. Hãy đọc lại trạng thái mới nhất.',
      DRL_CLASS_RESULT_LOCKED: 'Lớp đã chốt điểm. Hãy đọc lại phiếu.',
      ROUND_READ_ONLY: 'Đợt đã công bố và chỉ được xem.',
      ACTION_FORBIDDEN_IN_STATE: 'Phiếu chưa đến khung hoặc đã hết hạn tự đánh giá. Hãy đọc lại lịch.',
      PERMISSION_DENIED: 'Bạn không còn quyền thực hiện thao tác này.',
      RESOURCE_NOT_FOUND: 'Không tìm thấy phiếu trong phạm vi được phép.',
      DRL_SCORE_DETAIL_INVALID: 'Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.',
      DRL_SCORE_TOTAL_EXCEEDED: 'Tổng điểm vượt trần. Hãy kiểm tra các vị trí được đánh dấu.',
    };
    return messages[error.code] ?? 'Chưa hoàn tất yêu cầu. Hãy kiểm tra quyền hoặc thử đọc lại dữ liệu.';
  }
  return error instanceof Error && !(error instanceof TypeError) ? error.message : 'Không thể kết nối với máy chủ. Hãy thử đọc lại.';
}
function pageUrl(lifecycle: Lifecycle, page: number, size: number, id?: string): string {
  const params = new URLSearchParams({ roundLifecycle: lifecycle });
  if (page) params.set('page', String(page));
  if (size !== 20) params.set('size', String(size));
  if (id) params.set('ballotId', id);
  return '/ca-nhan/drl?' + params;
}

export function PersonalPage({ client, currentUrl, historyOnly, canRead, onNavigate }: Props) {
  const params = new URL(currentUrl, window.location.origin).searchParams;
  const lifecycle: Lifecycle = historyOnly || params.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE';
  const requested = Number(params.get('page'));
  const page = Number.isInteger(requested) && requested >= 0 && requested <= 2147483647 ? requested : 0;
  const size = [20, 50, 100].includes(Number(params.get('size'))) ? Number(params.get('size')) : 20;
  const id = params.get('ballotId');
  if (!canRead) return <StatePanel
    empty
    emptyTitle="Bạn không có quyền đọc phiếu cá nhân"
    emptyMessage="Nội dung phiếu đã được dọn khỏi màn hình." />;
  if (id && !isId(id)) return <StatePanel empty emptyTitle="Mã phiếu không hợp lệ" />;
  return id ? <PersonalBallot
    key={`${client.sessionGeneration()}:${id}`}
    client={client}
    id={id}
    back={pageUrl(lifecycle, page, size)}
    onNavigate={onNavigate} />
    : <PersonalList
      client={client}
      lifecycle={lifecycle}
      page={page}
      size={size}
      historyOnly={historyOnly}
      onNavigate={onNavigate} />;
}

function PersonalList({ client, lifecycle, page, size, historyOnly, onNavigate }: {
  client: AuthClient; lifecycle: Lifecycle; page: number; size: number; historyOnly: boolean; onNavigate: Props['onNavigate'];
}) {
  const heading = useRef<HTMLHeadingElement>(null);
  const [refresh, setRefresh] = useState(0);
  const load = useCallback((signal: AbortSignal) => listPersonal(client, lifecycle, page, size, signal), [client, lifecycle, page, size]);
  const { data, error, loading, retry } = useDrlRead(load, true, refresh);
  const currentRound = lifecycle === 'ACTIVE' && data?.page.totalElements === 1 && data.items.length === 1
    ? data.items[0] : undefined;
  const outOfRange = data && page > 0 && page >= data.page.totalPages;
  useDocumentTitle('Danh sách phiếu cá nhân · Điểm rèn luyện');
  useEffect(() => {
    if (document.activeElement === document.body) heading.current?.focus();
  }, []);
  useEffect(() => {
    const reload = () => {
      if (document.visibilityState !== 'hidden') setRefresh(value => value + 1);
    };
    window.addEventListener('focus', reload);
    document.addEventListener('visibilitychange', reload);
    return () => {
      window.removeEventListener('focus', reload);
      document.removeEventListener('visibilitychange', reload);
    };
  }, []);
  function open(event: MouseEvent<HTMLAnchorElement>, href: string) {
    if (!isPlainClick(event)) return;
    event.preventDefault();
    onNavigate(href);
  }
  return <section className={styles.page}>
    <h1 className={styles.title} ref={heading} tabIndex={-1}>Danh sách phiếu cá nhân</h1>
    <EditorialTabs<Lifecycle>
      baseId="drl-personal-lifecycle"
      ariaLabel="Vòng đời đợt đánh giá"
      activeTab={lifecycle}
      tabs={[
        { id: 'ACTIVE', label: 'Hiện hành', disabled: historyOnly },
        { id: 'HISTORY', label: 'Lịch sử' },
      ]}
      onSelect={value => onNavigate(pageUrl(value, 0, size))}
    />
    <div
      className={styles.tabPanel}
      role="tabpanel"
      id={`drl-personal-lifecycle-panel-${lifecycle}`}
      aria-labelledby={`drl-personal-lifecycle-tab-${lifecycle}`}>
      {historyOnly && <p className={styles.context}>Chỉ xem lịch sử</p>}
      {loading && <StatePanel loading />}
      {error && <div role="alert" className={`${styles.message} ${styles.error}`}>{failure(error)} <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={retry}>Thử đọc lại</button></div>}
      {currentRound && (
        <section className={styles.currentRound} aria-label="Đợt đánh giá hiện hành">
          <header className={styles.header}>
            <div>
              <h2 className={styles.formTitle}>{currentRound.roundName}</h2>
              <p className={styles.context}>{currentRound.semesterName ?? currentRound.roundCode}</p>
            </div>
            <a className={`${kit.btn} ${kit.btnPrimary}`} href={pageUrl(lifecycle, page, size, currentRound.ballotId)}
              onClick={event => open(event, pageUrl(lifecycle, page, size, currentRound.ballotId))}>Mở phiếu</a>
          </header>
          <dl className={drl.factStrip}>
            <div><dt>Trạng thái</dt><dd>{statusLabel(currentRound)}</dd></div>
            <div>
              <dt>Hạn xác nhận</dt>
              <dd>{date(currentRound.effectiveSelfDeadline)}{currentRound.extendedDeadline && <small>Hạn bổ sung</small>}</dd>
            </div>
            <div><dt>Điểm cá nhân</dt><dd>{currentRound.selfTotal?.replace('.', ',') ?? '—'}</dd></div>
            <div>
              <dt>Điểm lớp</dt>
              <dd>
                <span>{currentRound.classTotal?.replace('.', ',') ?? '—'}</span>
                {currentRound.classTotal !== null && <small>Chưa chính thức</small>}
                {currentRound.lockedClassScoreSource && <small>{currentRound.lockedClassScoreSource === 'LT_CHAM' ? 'LT chấm' : 'Không tự đánh giá'}</small>}
              </dd>
            </div>
          </dl>
        </section>
      )}
      {data && !currentRound && (data.items.length ? <>
        <p className={styles.listScrollHint}>Kéo ngang để xem đủ điểm và thao tác.</p>
        <div
          className={`${drl.tableFrame} ${styles.tableScroll}`}
          tabIndex={0}
          role="region"
          aria-label="Danh sách phiếu, có thể cuộn ngang">
          <table className={styles.list}>
            <thead>
              <tr>
                <th scope="col">Đợt / Học kỳ</th>
                <th scope="col">Trạng thái</th>
                <th scope="col">Hạn xác nhận</th>
                <th scope="col">Điểm cá nhân</th>
                <th scope="col">Điểm lớp</th>
                <th scope="col">Thao tác</th>
              </tr>
            </thead>
            <tbody>
              {data.items.map(item => <tr key={item.ballotId}>
                <td>
                  <strong>{item.roundName}</strong>
                  <small>{item.semesterName ?? item.roundCode}</small>
                </td>
                <td>{statusLabel(item)}</td>
                <td>
                  {date(item.effectiveSelfDeadline)}
                  {item.extendedDeadline && <small>Hạn bổ sung</small>}
                </td>
                <td className={styles.numeric}>{item.selfTotal?.replace('.', ',') ?? '—'}</td>
                <td className={styles.numeric}>
                  <span>{item.classTotal?.replace('.', ',') ?? '—'}</span>
                  {item.classTotal !== null && item.roundStatus !== 'PUBLISHED' && <small>Chưa chính thức</small>}
                  {item.lockedClassScoreSource && <small>{item.lockedClassScoreSource === 'LT_CHAM' ? 'LT chấm' : 'Không tự đánh giá'}</small>}
                </td>
                <td>
                  <a
                    className={drl.tableLink}
                    href={pageUrl(lifecycle, page, size, item.ballotId)}
                    onClick={event => open(event, pageUrl(lifecycle, page, size, item.ballotId))}>Mở phiếu</a>
                </td>
              </tr>)}
            </tbody>
          </table>
        </div>
      </> : <StatePanel empty emptyTitle={outOfRange ? 'Trang này không còn phiếu' : 'Chưa có phiếu đánh giá'}
        emptyMessage={outOfRange ? 'Hãy trở về trang đầu để xem danh sách hiện tại.' : 'Không có phiếu thuộc vòng đời đang xem.'} />)}
      {data && !outOfRange && data.page.totalElements > 20 && (
        <PaginationBar page={data.page} pageSizeOptions={[20, 50, 100]}
          onPageChange={nextPage => onNavigate(pageUrl(lifecycle, nextPage, size))}
          onPageSizeChange={nextSize => onNavigate(pageUrl(lifecycle, 0, nextSize))} />
      )}
      {outOfRange && <button type="button" className={`${kit.btn} ${kit.btnSecondary}`}
        onClick={() => onNavigate(pageUrl(lifecycle, 0, size))}>Về trang đầu</button>}
    </div>
  </section>;
}

function PersonalBallot({ client, id, back, onNavigate }: { client: AuthClient; id: string; back: string; onNavigate: Props['onNavigate'] }) {
  const [detail, setDetail] = useState<PersonalDetail>();
  const [scores, setScores] = useState<Scores>({});
  const [baseline, setBaseline] = useState<Scores>({});
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState(false);
  const [readError, setReadError] = useState<string>();
  const [writeError, setWriteError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [needsRead, setNeedsRead] = useState(false);
  const [issues, setIssues] = useState<ScoreIssue[]>([]);
  const [dialog, setDialog] = useState<'confirm' | 'leave'>();
  const [leaving, setLeaving] = useState(false);
  const [changedElsewhere, setChangedElsewhere] = useState(false);
  const [now, setNow] = useState(Date.now());
  const offset = useRef(0);
  const active = useRef(true);
  const request = useRef<AbortController | undefined>(undefined);
  const writing = useRef(false);
  const feedback = useRef<HTMLDivElement>(null);
  const initial = useRef(true);
  const dirty = Object.keys(scores).some(key => scores[key] !== baseline[key]);
  const currentDraft = useRef({ dirty, baseline });
  currentDraft.current = { dirty, baseline };
  useDirtyGuard(!leaving && (dirty || busy || needsRead));
  useDocumentTitle('Phiếu tự đánh giá · Điểm rèn luyện');

  const read = useCallback(async (replace: boolean) => {
    request.current?.abort();
    const controller = new AbortController();
    request.current = controller;
    setLoading(true);
    setReadError(undefined);
    try {
      const data = await getPersonal(client, id, controller.signal);
      if (!active.current || controller.signal.aborted) return;
      offset.current = Date.parse(data.serverTime) - Date.now();
      setNow(Date.parse(data.serverTime));
      setDetail(data);
      const values = detailScores(data);
      if (replace || initial.current || !currentDraft.current.dirty) {
        setScores(values);
        setChangedElsewhere(false);
      } else if (JSON.stringify(values) !== JSON.stringify(currentDraft.current.baseline)) {
        setChangedElsewhere(true);
      }
      setBaseline(values);
      initial.current = false;
      setNeedsRead(false);
    } catch (error) {
      if (!active.current || controller.signal.aborted) return;
      setReadError(failure(error));
      if (error instanceof ApiError && [401, 403, 404].includes(error.status)) {
        setDetail(undefined);
        setScores({});
        setBaseline({});
        setNeedsRead(false);
      }
    } finally {
      if (active.current && !controller.signal.aborted) setLoading(false);
    }
  }, [client, id]);
  useEffect(() => {
    active.current = true;
    void read(true);
    return () => {
      active.current = false;
      request.current?.abort();
    };
  }, [read]);
  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now() + offset.current), 1000);
    return () => window.clearInterval(timer);
  }, []);
  useEffect(() => {
    const onFocus = () => {
      if (!writing.current) void read(false);
    };
    window.addEventListener('focus', onFocus);
    return () => window.removeEventListener('focus', onFocus);
  }, [read]);
  useLayoutEffect(() => {
    if (writeError || notice || readError) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [writeError, notice, readError]);
  useEffect(() => {
    if (leaving) onNavigate(back);
  }, [leaving, onNavigate, back]);

  function validate(): boolean {
    if (!detail) return false;
    const result = preparePersonal(detail.form, scores);
    setIssues(result.errors);
    if (result.errors.length) {
      setWriteError('Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.');
      return false;
    }
    return true;
  }
  async function write(confirm: boolean) {
    if (!detail || writing.current || needsRead || !writable(detail, now, confirm ? 'submit' : 'update') || !validate()) return;
    const { body } = preparePersonal(detail.form, scores);
    writing.current = true;
    setBusy(true);
    setDialog(undefined);
    setWriteError(undefined);
    setNotice(undefined);
    setIssues([]);
    try {
      await writePersonal(client, id, confirm, body!);
      if (!active.current) return;
      setNotice(confirm ? 'Đã xác nhận tự đánh giá.' : 'Đã lưu nháp.');
      setNeedsRead(true);
      await read(true);
    } catch (error) {
      if (!active.current) return;
      setWriteError(failure(error));
      if (error instanceof ApiError && error.status < 500) {
        const fieldErrors = error.fieldErrors as { column?: string; ballotId?: string; criterionId?: string; groupId?: string; message: string }[];
        setIssues(fieldErrors.filter(issue => issue.column === 'SELF' && (!issue.ballotId || issue.ballotId === id))
          .map(issue => ({ criterionId: issue.criterionId, groupId: issue.groupId, message: issue.message })));
        if ([403, 404, 409].includes(error.status)) {
          setNeedsRead(true);
          await read(false);
        }
      } else {
        setWriteError('Chưa xác định được kết quả ghi. Hãy đọc lại phiếu trước khi quyết định ghi tiếp.');
        setNeedsRead(true);
      }
    } finally {
      writing.current = false;
      if (active.current) setBusy(false);
    }
  }
  if (!detail) return <section className={styles.page}>
    <h1 className={styles.title}>Phiếu tự đánh giá</h1>
    {loading ? <StatePanel loading /> : <div role="alert" className={styles.message}>
      <p>{readError}</p>
      <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => void read(true)}>Thử đọc lại</button>
    </div>}
    <a href={back} onClick={event => {
      if (isPlainClick(event)) {
        event.preventDefault();
        onNavigate(back);
      }
    }}>Về danh sách</a>
  </section>;
  const canEdit = writable(detail, now) && !needsRead && !loading;
  const total = evaluateScores(detail.form, scores);
  const hidden = detail.draftState === 'HIDDEN';
  const absent = detail.draftState === 'NOT_SAVED' && !dirty;
  return <section className={styles.page}>
    <header className={styles.header}>
      <h1 className={styles.title}>Phiếu tự đánh giá</h1>
      <a
        href={back}
        aria-disabled={busy}
        onClick={event => {
          if (!isPlainClick(event)) return;
          event.preventDefault();
          if (busy) return;
          if (dirty || needsRead) setDialog('leave'); else onNavigate(back);
        }}>Về danh sách</a>
    </header>
    <p className={styles.context}>{detail.studentName ?? 'Sinh viên'} · MSSV {detail.studentCode ?? '—'} · {detail.className ?? '—'}</p>
    <dl className={drl.factStrip}>
      <div>
        <dt>Đợt đánh giá</dt>
        <dd>{detail.roundName}</dd>
      </div>
      <div>
        <dt>Bắt đầu</dt>
        <dd>{date(detail.selfStartAt)}</dd>
      </div>
      <div>
        <dt>Hạn xác nhận{detail.extendedDeadline ? ' bổ sung' : ''}</dt>
        <dd>{date(detail.effectiveSelfDeadline)}</dd>
      </div>
    </dl>
    <p className={styles.context}>
      {statusLabel(detail, now)}
      {detail.selfConfirmedAt ? ` · Xác nhận lúc ${date(detail.selfConfirmedAt)}` : ''}
    </p>
    {!writable(detail, now) && !detail.selfConfirmed && !detail.classLockedAt && detail.roundStatus === 'OPEN' && <p className={styles.message}>Hiện không thể ghi điểm. Hãy kiểm tra thời hạn và quyền của phiếu.</p>}
    <h2 className={styles.formTitle}>{detail.form.title} · Phiên bản {detail.form.formVersion}</h2>
    {detail.form.generalInstructions && <p className={styles.guidance}>{detail.form.generalInstructions}</p>}
    <CriteriaTable
      form={detail.form}
      scores={scores}
      editable={canEdit}
      busy={busy}
      hidden={hidden}
      absent={absent}
      errors={issues}
      onChange={(key, raw) => {
        setScores(current => ({ ...current, [key]: raw }));
        setIssues([]);
        setWriteError(undefined);
        setNotice(undefined);
      }} />
    <div ref={feedback} aria-live="polite">
      {detail.draftState === 'SAVED' && !dirty && <p className={styles.context}>Điểm đang hiển thị là bản nháp đã lưu.</p>}
      {dirty && <p className={styles.context}>Thay đổi chưa lưu{!writable(detail, now) ? ' · Các thay đổi chưa lưu chưa được ghi nhận.' : ''}</p>}
      {changedElsewhere && dirty && <details className={styles.message}>
        <summary>Bản lưu đã thay đổi ở phiên khác. Đối chiếu với phần đang nhập</summary>
        <dl>
          {detail.form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING' && scores[row.criterionId] !== baseline[row.criterionId])
            .map(row => <div key={row.criterionId}>
              <dt>{row.content}</dt>
              <dd>Đang nhập {scores[row.criterionId] || '—'} · Đã lưu {baseline[row.criterionId] || '—'}</dd>
            </div>))}
        </dl>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnSecondary}`}
          onClick={() => {
            setScores(baseline);
            setChangedElsewhere(false);
          }}>Dùng bản đã lưu</button>
      </details>}
      {notice && <p className={styles.message}>{notice}</p>}
      {writeError && <p role="alert" className={`${styles.message} ${styles.error}`}>{writeError}</p>}
      {readError && <p role="alert" className={`${styles.message} ${styles.error}`}>
        {notice ? 'Đã ghi thành công, nhưng chưa đọc lại được phiếu. ' : ''}
        {readError}
      </p>}
      {(needsRead || readError || !writable(detail, now)) && <button
        type="button"
        className={`${kit.btn} ${kit.btnSecondary}`}
        disabled={busy || loading}
        onClick={() => void read(!!notice)}>Thử đọc lại</button>}
    </div>
    <div className={styles.actions}>
      {detail.allowedActions.includes('update') && <button
        type="button"
        className={`${kit.btn} ${kit.btnSecondary}`}
        disabled={!canEdit || busy}
        onPointerDown={event => event.preventDefault()}
        onClick={() => void write(false)}>Lưu nháp</button>}
      {detail.allowedActions.includes('submit') && <button
        type="button"
        className={`${kit.btn} ${kit.btnPrimary}`}
        disabled={!writable(detail, now, 'submit') || needsRead || loading || busy}
        onPointerDown={event => event.preventDefault()}
        onClick={() => {
          if (validate()) setDialog('confirm');
        }}>Xác nhận</button>}
    </div>
    {dialog === 'confirm' && <ModalDialog
      title="Xác nhận tự đánh giá?"
      busy={busy}
      onClose={() => setDialog(undefined)}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setDialog(undefined)}>Quay lại sửa</button>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={busy}
          onClick={() => void write(true)}>Xác nhận</button>
      </>}>
      <p>Tổng tự chấm {formatTenths(total.total)} / {detail.form.maxScore.replace('.', ',')}</p>
      <p>Sau xác nhận, bạn không thể sửa điểm cá nhân.</p>
    </ModalDialog>}
    {dialog === 'leave' && <ModalDialog
      title="Rời phiếu?"
      onClose={() => setDialog(undefined)}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setDialog(undefined)}>Tiếp tục chỉnh sửa</button>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          onClick={() => {
            setDialog(undefined);
            setLeaving(true);
          }}>Bỏ thay đổi và rời</button>
      </>}>
      <p>Các thay đổi chưa lưu sẽ bị bỏ.</p>
    </ModalDialog>}
  </section>;
}
