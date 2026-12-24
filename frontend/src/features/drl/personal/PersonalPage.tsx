import { useCallback, useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
import { EditorialTabs, ModalDialog, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import type { AuthClient } from '../../../shared/types/api';
import { getPersonal, listPersonal, writePersonal, type Lifecycle, type PersonalItem } from '../api/personal';
import { isId } from '../api/codec';
import { useDrlRead } from '../shared/useDrlRead';
import { isPlainClick, useDocumentTitle } from '../shared/drlUi';
import { formatShortVnDateTime as date } from '../shared/format';
import { classSourceLabel, scoreText } from '../classes/classModel';
import { CriteriaTable } from './CriteriaTable';
import { detailScores, evaluateScores, formatTenths, preparePersonal, statusLabel, writable, type ScoreIssue } from './personalModel';
import { useBallotDraft } from './useBallotDraft';
import drl from '../shared/DrlChrome.module.css';
import styles from './Personal.module.css';

type Props = { client: AuthClient; currentUrl: string; historyOnly: boolean; canRead: boolean; onNavigate: (url: string) => void };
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
    <header className={drl.pageHeader}>
      <h1 className={drl.pageTitle} ref={heading} tabIndex={-1}>Danh sách phiếu cá nhân</h1>
    </header>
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
      {data && (data.items.length ? <>
        <div
          className={`${drl.tableFrame} ${styles.tableScroll}`}
          tabIndex={0}
          role="region"
          aria-label="Danh sách phiếu, có thể cuộn ngang">
          <table className={styles.list} aria-label="Danh sách phiếu cá nhân">
            <thead>
              <tr>
                <th scope="col">Đợt / Học kỳ</th>
                <th scope="col">Trạng thái</th>
                <th scope="col">Hạn xác nhận</th>
                <th scope="col">Điểm cá nhân</th>
                <th scope="col">Điểm lớp</th>
                <th scope="col">Điểm cuối</th>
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
                <td className={styles.numeric}>{scoreText(item.selfTotal)}</td>
                <td className={styles.numeric}>
                  {item.classRating && <small>{item.classRating}</small>}
                  <span>{scoreText(item.classTotal)}</span>
                  {item.classTotal !== null && item.roundStatus !== 'PUBLISHED' && <small>Chưa chính thức</small>}
                  {item.lockedClassScoreSource && <small>{classSourceLabel(item.lockedClassScoreSource)}</small>}
                </td>
                <td>
                  <strong>{scoreText(item.finalScore)} {item.finalRating}</strong>
                  {item.officeTotal != null && <small>CTSV điều chỉnh còn {scoreText(item.officeTotal)}</small>}
                  {item.adjustmentReason && <small>{item.adjustmentReason}</small>}
                  {item.adjustedAt && <small>{date(item.adjustedAt)}</small>}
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

function ratingText(value: string | null, rating: string | null) {
  const score = scoreText(value);
  return rating ? `${score} · ${rating}` : score;
}

function PersonalResult({ item }: { item: PersonalItem }) {
  if (!item.published && !item.classLockedAt && item.classTotal === null && item.finalScore === null && item.officeTotal === null) {
    return null;
  }
  return <section aria-label="Kết quả đánh giá">
    <dl className={drl.factStrip}>
      <div>
        <dt>Điểm lớp</dt>
        <dd>{ratingText(item.classTotal, item.classRating)}</dd>
        {item.lockedClassScoreSource && <dd>{classSourceLabel(item.lockedClassScoreSource)}</dd>}
      </div>
      <div><dt>Điểm CTSV</dt><dd>{scoreText(item.officeTotal)}</dd></div>
      <div>
        <dt>Điểm cuối</dt>
        <dd>{ratingText(item.finalScore, item.finalRating)}</dd>
        <dd>{item.published ? 'Đã công bố' : 'Chưa chính thức'}</dd>
      </div>
      {item.adjustmentReason && <div><dt>Lý do điều chỉnh</dt><dd>{item.adjustmentReason}</dd></div>}
      {item.adjustedAt && <div><dt>Thời điểm điều chỉnh</dt><dd>{date(item.adjustedAt)}</dd></div>}
    </dl>
  </section>;
}

function PersonalBallot({ client, id, back, onNavigate }: { client: AuthClient; id: string; back: string; onNavigate: Props['onNavigate'] }) {
  const load = useCallback((signal: AbortSignal) => getPersonal(client, id, signal), [client, id]);
  const {
    detail, now, read, loading, readError, needsRead, setNeedsRead, active, writing,
    scores, baseline, changedElsewhere, dirty, changeScore, restore,
  } = useBallotDraft(load, detailScores, failure);
  const [busy, setBusy] = useState(false);
  const [writeError, setWriteError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [issues, setIssues] = useState<ScoreIssue[]>([]);
  const [dialog, setDialog] = useState<'confirm' | 'leave'>();
  const [leaving, setLeaving] = useState(false);
  const feedback = useRef<HTMLDivElement>(null);
  useDirtyGuard(!leaving && (dirty || busy || needsRead));
  useDocumentTitle('Phiếu tự đánh giá · Điểm rèn luyện');
  useLayoutEffect(() => {
    if (writeError || notice || readError) feedback.current?.scrollIntoView({ block: 'nearest' });
  }, [writeError, notice, readError]);
  useEffect(() => {
    if (leaving) onNavigate(back);
  }, [leaving, onNavigate, back]);
  const canConfirm = !!detail && writable(detail, now, 'submit') && !busy && !needsRead && !loading;
  useEffect(() => {
    if (dialog === 'confirm' && !canConfirm) setDialog(undefined);
  }, [dialog, canConfirm]);

  function prepare() {
    if (!detail) return;
    const result = preparePersonal(detail.form, scores);
    setIssues(result.errors);
    if (result.errors.length) {
      setWriteError('Có điểm chưa hợp lệ. Hãy kiểm tra các vị trí được đánh dấu.');
    }
    return result.body;
  }
  async function write(confirm: boolean) {
    if (!detail || writing.current || busy || needsRead || loading || !writable(detail, now, confirm ? 'submit' : 'update')) return;
    const body = prepare();
    if (!body) return;
    writing.current = true;
    setBusy(true);
    setDialog(undefined);
    setWriteError(undefined);
    setNotice(undefined);
    setIssues([]);
    try {
      await writePersonal(client, id, confirm, body);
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
    <header className={drl.pageHeader}>
      <h1 className={drl.pageTitle}>Phiếu tự đánh giá</h1>
    </header>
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
    <header className={drl.pageHeader}>
      <h1 className={drl.pageTitle}>Phiếu tự đánh giá</h1>
      <a
        className={`${kit.btn} ${kit.btnSecondary}`}
        href={back}
        aria-disabled={busy}
        onClick={event => {
          if (!isPlainClick(event)) return;
          event.preventDefault();
          if (busy) return;
          if (dirty || needsRead) setDialog('leave'); else onNavigate(back);
        }}>Về danh sách</a>
    </header>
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
    <PersonalResult item={detail} />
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
        changeScore(key, raw);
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
          onClick={restore}>Dùng bản đã lưu</button>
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
        disabled={!canConfirm}
        onPointerDown={event => event.preventDefault()}
        onClick={() => {
          if (prepare()) setDialog('confirm');
        }}>Xác nhận</button>}
    </div>
    {dialog === 'confirm' && canConfirm && <ModalDialog
      title="Xác nhận tự đánh giá?"
      busy={busy}
      onClose={() => setDialog(undefined)}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={() => setDialog(undefined)}>Quay lại sửa</button>
        <button
          type="button"
          className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={!canConfirm}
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
