import { useEffect, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { NoticeBanner, PaginationBar, SplitWorkspace, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  decideReconciliation, getReconciliation, listReconciliation, type ReconciliationAction,
  type ReconciliationDecision, type ReconciliationPhase, type ReconciliationQueue,
} from '../api/reconciliation';
import { formatShortVnDateTime } from '../shared/format';
import styles from './ReconciliationPage.module.css';

const actionLabels = {
  recordUploadedDocument: 'Ghi nhận tệp đã tải',
  acceptSigningReceipt: 'Tiếp nhận biên nhận',
  confirmNotExecuted: 'Xác nhận chưa thực hiện',
  retrySave: 'Thử lưu lại',
};
const stateLabels = { PENDING_RECONCILIATION: 'Chờ đối soát', PENDING_SAVE: 'Chờ lưu' };
const phaseLabels = { UPLOAD: 'Tải lên', SIGN: 'Ký', SAVE: 'Lưu' };
type Detail = Awaited<ReturnType<typeof getReconciliation>>;
type Intent = {
  attemptId: string;
  action: ReconciliationAction;
  fence: string;
  etag: string;
  reason: string;
  evidenceRef?: string;
  key: string;
};

function resultMessage(result: ReconciliationDecision) {
  switch (result.state) {
    case 'SIGNED': return 'Đã lưu bản ký.';
    case 'UPLOAD_RESOLVED': return 'Đã ghi nhận tệp tải lên. Người ký có thể xem lại và ký.';
    case 'FAILED': return 'Đã xác nhận yêu cầu chưa được thực hiện và đóng lượt cũ.';
    case 'PENDING_SAVE': return result.action === 'retrySave'
      ? 'Đã ghi nhận lần thử lưu. Bản ký vẫn đang chờ lưu.'
      : 'Đã tiếp nhận biên nhận. Bản ký đang chờ lưu.';
  }
}

export function ReconciliationPage({ client }: { client: AuthClient }) {
  const [query, setQuery] = useState<{ page: number; size: number; phase?: ReconciliationPhase }>({ page: 0, size: 20 });
  const [queue, setQueue] = useState<ReconciliationQueue | null>(null);
  const [selected, setSelected] = useState<Detail | null>(null);
  const [reason, setReason] = useState('');
  const [loading, setLoading] = useState(true);
  const [opening, setOpening] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [committed, setCommitted] = useState<ReconciliationDecision | null>(null);
  const [pendingIntent, setPendingIntent] = useState<Intent | null>(null);
  const currentRead = useRef<AbortController | null>(null);
  const currentWrite = useRef<Intent | null>(null);
  const refreshId = useRef<string | undefined>(undefined);

  function clearDetail() {
    setSelected(null);
    setReason('');
  }

  function denied(failure: unknown) {
    if (!(failure instanceof ApiError) || failure.status !== 403) return false;
    currentRead.current?.abort();
    refreshId.current = undefined;
    clearDetail();
    setQueue(null);
    setPendingIntent(null);
    setCommitted(null);
    setLoading(false);
    setOpening(false);
    setError(errorMessage(failure));
    return true;
  }

  function startRead() {
    currentRead.current?.abort();
    currentRead.current = new AbortController();
    return currentRead.current.signal;
  }

  async function openRow(id: string) {
    if (currentWrite.current || pendingIntent) return;
    const signal = startRead();
    refreshId.current = id;
    setError('');
    setCommitted(null);
    clearDetail();
    setOpening(true);
    try {
      const next = await getReconciliation(client, id, signal);
      if (!signal.aborted) setSelected(next);
    } catch (failure) {
      if (!signal.aborted && !denied(failure)) setError(errorMessage(failure));
    } finally {
      if (!signal.aborted) setOpening(false);
    }
  }

  // A read can refresh a pending attempt. It must never send a decision.
  async function reload(id?: string, uncertain = false, notice = '') {
    const signal = startRead();
    refreshId.current = id;
    clearDetail();
    setError(notice);
    setOpening(false);
    setLoading(true);
    let queueLoaded = false;
    try {
      const { data } = await listReconciliation(client, query.page, query.size, query.phase, signal);
      if (signal.aborted) return;
      if (query.page > 0 && query.page >= data.page.totalPages) {
        setQuery({ ...query, page: Math.max(0, data.page.totalPages - 1) });
        return;
      }
      queueLoaded = true;
      setQueue(data);
      if (id) {
        const next = await getReconciliation(client, id, signal);
        if (!signal.aborted && !uncertain) setSelected(next);
      }
    } catch (failure) {
      if (signal.aborted || denied(failure)) return;
      if (failure instanceof ApiError && failure.status === 404 && queueLoaded && id) {
        refreshId.current = undefined;
        if (!uncertain) setError(notice || 'Lượt xử lý đã rời hàng đợi.');
      } else {
        setQueue(null);
        setError('Không thể tải lại dữ liệu. ' + errorMessage(failure));
      }
    } finally {
      if (!signal.aborted) setLoading(false);
    }
  }

  useEffect(() => {
    void reload(refreshId.current, !!pendingIntent);
    return () => {
      currentRead.current?.abort();
      currentWrite.current = null;
    };
  }, [client, query]);

  function changePage(page: number, size: number, phase?: ReconciliationPhase) {
    currentRead.current?.abort();
    refreshId.current = undefined;
    setCommitted(null);
    clearDetail();
    setQuery({ page, size, phase });
  }

  async function submit(intent: Intent) {
    if (currentWrite.current) return;
    currentWrite.current = intent;
    setBusy(true);
    setCommitted(null);
    setError('');
    const { attemptId, action, fence, etag, reason, evidenceRef, key } = intent;
    try {
      const { data } = await decideReconciliation(client, attemptId, action, fence, etag, reason, evidenceRef, key);
      if (currentWrite.current !== intent) return;
      setPendingIntent(null);
      setCommitted(data);
      await reload(data.state === 'PENDING_SAVE' ? attemptId : undefined);
    } catch (failure) {
      if (currentWrite.current !== intent || denied(failure)) return;
      const uncertain = !(failure instanceof ApiError) || failure.code === 'IDEMPOTENCY_IN_PROGRESS'
        || (failure.status >= 500 && failure.code !== 'DEPENDENCY_UNAVAILABLE');
      setPendingIntent(uncertain ? intent : null);
      const message = failure instanceof ApiError && failure.code === 'DRL_RECONCILIATION_EVIDENCE_INVALID'
        ? 'Căn cứ đã thay đổi hoặc chưa đủ để xác nhận. Hãy tải lại chi tiết lượt xử lý.' : errorMessage(failure);
      await reload(attemptId, uncertain, uncertain ? '' : message);
    } finally {
      if (currentWrite.current === intent) {
        currentWrite.current = null;
        setBusy(false);
      }
    }
  }

  function decide(action: ReconciliationAction) {
    if (!selected || pendingIntent || !selected.data.allowedActions.includes(action)) return;
    if (reason.trim().length < 5 || reason.trim().length > 500) {
      setError('Lý do phải có từ 5 đến 500 ký tự.');
      return;
    }
    void submit({
      attemptId: selected.data.attemptId, action, fence: selected.data.fence, etag: selected.etag,
      reason: reason.trim(), evidenceRef: selected.data.evidenceRef ?? undefined, key: crypto.randomUUID(),
    });
  }

  const detail = selected?.data;
  const locked = busy || loading || !!pendingIntent;
  return <SplitWorkspace><section className={styles.page} aria-labelledby="reconcile-title">
    <header className={styles.header}>
      <div>
        <h1 id="reconcile-title" className={styles.title}>Đối soát ký số</h1>
        <p className={styles.intro}>Chọn lượt ký gián đoạn để kiểm tra căn cứ và xử lý.</p>
      </div>
      <Button variant="secondary" onClick={() => void reload(pendingIntent?.attemptId ?? refreshId.current, !!pendingIntent)}
        disabled={loading || busy}>Tải lại</Button>
    </header>
    {committed && <NoticeBanner tone={committed.state === 'PENDING_SAVE' ? 'info' : 'ok'}
      title={`Lượt #${committed.attemptId} · ${formatShortVnDateTime(committed.decidedAt)}`}>
      <span>{resultMessage(committed)}</span>
    </NoticeBanner>}
    {pendingIntent && <NoticeBanner tone="warn" title={`Chưa rõ kết quả lượt #${pendingIntent.attemptId}`}
      action={queue && !loading && <Button disabled={busy} onClick={() => void submit(pendingIntent)}>Kiểm tra lại quyết định</Button>}>
      Kiểm tra lại bằng đúng yêu cầu đã gửi. Việc lượt ký rời hàng đợi chưa xác nhận quyết định này.
    </NoticeBanner>}
    {error && <NoticeBanner tone="err">{error}</NoticeBanner>}
    <div className={styles.toolbar}><div className={styles.field}>
      <label htmlFor="reconcile-phase">Giai đoạn</label>
      <select id="reconcile-phase" value={query.phase ?? ''} disabled={locked}
        onChange={event => changePage(0, query.size, (event.target.value || undefined) as ReconciliationPhase | undefined)}>
        <option value="">Tất cả</option>
        <option value="UPLOAD">Tải lên</option><option value="SIGN">Ký</option><option value="SAVE">Lưu</option>
      </select>
    </div></div>
    {loading ? <StatePanel loading /> : queue && (queue.items.length === 0
      ? <StatePanel empty emptyTitle="Không có lượt cần đối soát" emptyMessage="Hàng đợi hiện không có lượt xử lý phù hợp." />
      : <>
        <div className={styles.tableWrap} role="region" aria-label="Hàng đợi đối soát ký số, có thể cuộn ngang" tabIndex={0}>
          <table className={styles.table}>
            <caption className={kit.srOnly}>Hàng đợi đối soát ký số</caption>
            <thead><tr><th scope="col">Lượt xử lý</th><th scope="col">Giai đoạn</th><th scope="col">Trạng thái</th>
              <th scope="col">Cập nhật</th><th scope="col">Cảnh báo</th></tr></thead>
            <tbody>{queue.items.map(row => <tr key={row.attemptId}>
              <td><button className={styles.link} type="button" disabled={locked}
                onClick={() => void openRow(row.attemptId)}>#{row.attemptId}</button></td>
              <td>{phaseLabels[row.phase]}</td><td className={styles.status}>{stateLabels[row.state]}</td>
              <td>{formatShortVnDateTime(row.updatedAt)}</td>
              <td className={row.anomaly ? styles.anomaly : ''}>{row.anomaly ? 'Cần kiểm tra' : '—'}</td>
            </tr>)}</tbody>
          </table>
        </div>
        <PaginationBar page={queue.page} pageSizeOptions={[20, 50, 100]} disabled={locked}
          onPageChange={page => changePage(page, query.size, query.phase)}
          onPageSizeChange={size => changePage(0, size, query.phase)} />
      </>)}
    {opening && <StatePanel loading />}
    {detail && <section className={styles.detail} aria-labelledby="reconcile-detail-title">
      <h2 id="reconcile-detail-title">Chi tiết lượt #{detail.attemptId}</h2>
      <dl className={styles.facts}>
        <div><dt>Giai đoạn</dt><dd>{phaseLabels[detail.phase]}</dd></div>
        <div><dt>Trạng thái</dt><dd>{stateLabels[detail.state]}</dd></div>
        <div><dt>Bắt đầu</dt><dd>{formatShortVnDateTime(detail.startedAt)}</dd></div>
        <div><dt>Cảnh báo</dt><dd>{detail.anomaly ? 'Có' : 'Không'}</dd></div>
      </dl>
      {detail.recoveryStatus === 'SUMMARY_ONLY' && <p>CA chỉ trả về lịch sử tóm tắt, chưa đủ thông tin để xác minh biên nhận.</p>}
      {detail.recoveryStatus === 'UNAVAILABLE' && <p>Hiện chưa thể tra cứu lịch sử ký từ CA. Hãy tải lại sau.</p>}
      {detail.allowedActions.length === 0
        ? <p role="status">{detail.phase === 'SAVE' ? 'Chưa thể thử lưu. Hãy tải lại để kiểm tra trạng thái.'
          : 'Chưa có đủ căn cứ từ CA để kết luận. Hãy liên hệ đầu mối CA và giữ nguyên lượt này.'}</p>
        : <>
          <p>{detail.phase === 'SAVE' ? 'Hệ thống sẽ kiểm tra và lưu lại bản đã ký, không gửi thêm yêu cầu ký.'
            : 'Hệ thống đã kiểm tra căn cứ từ CA và sẽ đính kèm căn cứ này khi bạn gửi quyết định.'}</p>
          <label htmlFor="reconcile-reason">Lý do quyết định</label>
          <textarea id="reconcile-reason" className={styles.reason} value={reason} disabled={locked}
            maxLength={500} onChange={event => setReason(event.target.value)} />
          <div className={styles.actions}>{detail.allowedActions.map(action =>
            <Button key={action} variant={action === 'confirmNotExecuted' ? 'secondary' : 'primary'}
              disabled={locked} onClick={() => decide(action)}>{actionLabels[action]}</Button>)}</div>
        </>}
    </section>}
  </section></SplitWorkspace>;
}
