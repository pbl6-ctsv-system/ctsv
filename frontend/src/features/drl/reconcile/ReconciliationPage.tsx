import { useSearchInput } from '../shared/useSearchInput';
import { useEffect, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { useDirtyGuard } from '../../../shared/hooks/useDirtyGuard';
import { Icon } from '../../../shared/ui/Icon';
import { DRL_PAGE_SIZES } from '../shared/drlUi';
import drl from '../shared/DrlChrome.module.css';
import { ReconciliationInspector, Situation } from './ReconciliationInspector';
import { classLabel, documents, phases, resultMessage, roles } from './reconciliationModel';
import { DataTable, NoticeBanner, PaginationBar, SearchBox, SegmentedControl, SplitWorkspace, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import {
  decideReconciliation, getReconciliation, listReconciliation, type ReconciliationAction,
  type ReconciliationDecision, type ReconciliationPhase, type ReconciliationQueue, type QueueFilters,
} from '../api/reconciliation';
import { formatShortVnDateTime } from '../shared/format';
import styles from './ReconciliationPage.module.css';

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

type Query = QueueFilters & { page: number; size: number; phase?: ReconciliationPhase };

function Keyword({value, onSearch, reset}: {value: string; reset: unknown; onSearch: (keyword: string) => boolean}) {
  const { input, change, submit } = useSearchInput(value, reset, text => text === value || onSearch(text));
  return <form onSubmit={event => { event.preventDefault(); submit(); }}>
    <SearchBox label="Mã lượt, mã lớp, tên lớp" placeholder="Tìm mã lượt, mã lớp, tên lớp..." value={input}
      maxLength={200} autoComplete="off" onChange={change}/>
  </form>;
}

export function ReconciliationPage({ client }: { client: AuthClient }) {
  const [query, setQuery] = useState<Query>({ page: 0, size: 20 });
  const [queue, setQueue] = useState<ReconciliationQueue | null>(null);
  const [selected, setSelected] = useState<Detail | null>(null);
  const [reason, setReason] = useState('');
  const [loading, setLoading] = useState(true);
  const [opening, setOpening] = useState<string>();
  const [revoked, setRevoked] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const [committed, setCommitted] = useState<ReconciliationDecision | null>(null);
  const [pendingIntent, setPendingIntent] = useState<Intent | null>(null);
  const currentRead = useRef<AbortController | null>(null);
  const currentWrite = useRef<Intent | null>(null);
  const refreshId = useRef<string | undefined>(undefined);

  const discard = useDirtyGuard(!!reason.trim() || busy || !!pendingIntent);

  function close() {
    if (busy || !discard()) return;
    currentRead.current?.abort();
    refreshId.current = undefined;
    setOpening(undefined);
    setError('');
    clearDetail();
  }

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
    setRevoked(true);
    setCommitted(null);
    setLoading(false);
    setOpening(undefined);
    setError(errorMessage(failure));
    return true;
  }

  function startRead() {
    currentRead.current?.abort();
    currentRead.current = new AbortController();
    return currentRead.current.signal;
  }

  async function openRow(id: string) {
    if (currentWrite.current || pendingIntent || loading || !discard()) return;
    const signal = startRead();
    refreshId.current = id;
    setError('');
    setCommitted(null);
    clearDetail();
    setOpening(id);
    try {
      const next = await getReconciliation(client, id, signal);
      if (!signal.aborted) setSelected(next);
    } catch (failure) {
      if (signal.aborted || denied(failure)) return;
      if (failure instanceof ApiError && failure.status === 404) {
        await reload(undefined, false, 'Lượt xử lý đã rời hàng đợi.');
      } else setError(errorMessage(failure));
    } finally {
      if (!signal.aborted) setOpening(undefined);
    }
  }

  // A read can refresh a pending attempt. It must never send a decision.
  async function reload(id?: string, uncertain = false, notice = '') {
    const signal = startRead();
    refreshId.current = id;
    clearDetail();
    setError(notice);
    setOpening(undefined);
    setLoading(true);
    let queueLoaded = false;
    try {
      const { data } = await listReconciliation(client, query.page, query.size, query.phase, signal, query);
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

  function changePage(next: Partial<Query>) {
    if (currentWrite.current || pendingIntent || !discard()) return false;
    setOpening(undefined);
    currentRead.current?.abort();
    refreshId.current = undefined;
    setCommitted(null);
    clearDetail();
    setLoading(true);
    setQuery({ ...query, page: 0, ...next });
    return true;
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
      const uncertain = !(failure instanceof ApiError) || failure.code === 'IDEMPOTENCY_IN_PROGRESS' || failure.status === 408 || (failure.status === 409 && failure.code === 'REQUEST_FAILED')
        || (failure.status >= 500 && failure.code !== 'DEPENDENCY_UNAVAILABLE');
      setPendingIntent(uncertain ? intent : null);
      const message = failure instanceof ApiError && failure.status === 412
        ? 'Lượt ký đã thay đổi. Hãy kiểm tra trạng thái mới trước khi quyết định.'
        : failure instanceof ApiError && failure.code === 'DRL_RECONCILIATION_EVIDENCE_INVALID'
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
  const id = detail?.attemptId ?? opening;
  const locked = busy || loading || !!pendingIntent;
  const filtered = !!(query.keyword || query.roundId || query.facultyCode || query.phase);
  const rounds = queue?.meta.rounds ?? [];
  const faculties = queue?.meta.faculties ?? [];
  const many = rounds.length > 1;
  const notices = <>
    {committed && <NoticeBanner tone={committed.state === 'PENDING_SAVE' ? 'info' : 'ok'}
      title={'Lượt #' + committed.attemptId + ' · ' + formatShortVnDateTime(committed.decidedAt)}>
      {resultMessage(committed)}
    </NoticeBanner>}
    {error && <NoticeBanner tone="err">{error}</NoticeBanner>}
  </>;
  return <SplitWorkspace wide inspectorOpen={!!id} inspector={id &&
    <ReconciliationInspector key={id} id={id} detail={detail} busy={busy} reason={reason} onReason={setReason}
      onClose={close} onRead={() => void openRow(id)} onDecide={decide}>{notices}</ReconciliationInspector>}>
    <section aria-busy={loading} className={styles.page} aria-labelledby="reconcile-title">
      <header className={drl.pageHeader}>
        <h1 className={drl.pageTitle} id="reconcile-title">Đối soát ký số</h1>
        <button type="button" className={kit.btn + ' ' + kit.btnSecondary} disabled={revoked || loading || busy}
          onClick={() => {
            if (pendingIntent || discard()) void reload(pendingIntent?.attemptId ?? refreshId.current, !!pendingIntent);
          }}><Icon name="refresh" size={16}/>Tải lại</button>
      </header>
      {!id && notices}
      {pendingIntent && <NoticeBanner tone="warn" title={'Chưa rõ kết quả lượt #' + pendingIntent.attemptId}
        action={queue && !loading && <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy}
          onClick={() => void submit(pendingIntent)}>Kiểm tra lại quyết định</button>}>
        Kiểm tra lại bằng đúng yêu cầu đã gửi. Việc lượt ký rời hàng đợi chưa xác nhận quyết định này.
      </NoticeBanner>}
      {queue && (filtered || queue.items.length > 0) && <div className={styles.toolbar} inert={busy || !!pendingIntent}>
        <div className={styles.quick}>
          <SegmentedControl ariaLabel="Giai đoạn" options={phases} value={query.phase ?? ''}
            onChange={value => { if (value !== (query.phase ?? '')) changePage({phase: value || undefined}); }}/>
          {rounds.length === 1 && !query.roundId && <span>{rounds[0].name}</span>}
        </div>
        <div className={styles.filters}>
          <Keyword value={query.keyword ?? ''} reset={id ?? query} onSearch={keyword => changePage({keyword})}/>
          {(many || query.roundId) && <select aria-label="Đợt đánh giá" value={query.roundId ?? ''}
            onChange={event => changePage({roundId: event.target.value || undefined})}>
            <option value="">Đợt đánh giá</option>
            {query.roundId && !rounds.some(r => r.id === query.roundId) && <option value={query.roundId}>Đợt đã hết lượt</option>}
            {rounds.map(r => <option value={r.id} key={r.id}>{r.name}</option>)}
          </select>}
          <select aria-label="Khoa" value={query.facultyCode ?? ''}
            onChange={event => changePage({facultyCode: event.target.value || undefined})}>
            <option value="">Khoa</option>
            {query.facultyCode && !faculties.some(u => u.code === query.facultyCode) &&
              <option value={query.facultyCode}>{query.facultyCode}</option>}
            {faculties.map(u => <option key={u.code} value={u.code}>{u.name}</option>)}
          </select>
        </div>
      </div>}
      {loading && !queue && <StatePanel loading/>}
      {loading && queue && <span role="status" className={kit.srOnly}>Đang tải danh sách</span>}
      {queue && (queue.items.length === 0
        ? <StatePanel empty emptyTitle={filtered ? 'Không tìm thấy lượt ký phù hợp' : 'Không có lượt cần đối soát'}
          emptyMessage={filtered ? undefined : 'Hiện không có lượt ký nào cần bạn xử lý.'}
          emptyAction={filtered && <button className={kit.btn + ' ' + kit.btnSecondary}
            disabled={locked} onClick={() => changePage({phase: undefined, keyword: '', roundId: undefined, facultyCode: undefined})}>Xóa bộ lọc</button>}/>
        : <>
          <div className={drl.tableFrame + ' ' + styles.table}>
            <DataTable ariaLabel="Hàng đợi đối soát ký số">
              <thead><tr><th scope="col">Lớp / Khoa</th>{many && <th scope="col">Đợt đánh giá</th>}
                <th scope="col">Tài liệu</th><th scope="col">Tình trạng</th><th scope="col">Bắt đầu</th><th scope="col">Thao tác</th>
              </tr></thead>
              <tbody>{queue.items.map(row => {
                const c = row.context;
                return <tr key={row.attemptId} className={id === row.attemptId ? styles.active : undefined}>
                  <td data-label="Lớp / Khoa"><strong>{classLabel(row)}</strong><small>{c.facultyName || c.facultyCode}</small></td>
                  {many && <td data-label="Đợt đánh giá">{c.roundCode}<small>{c.roundName}</small></td>}
                  <td data-label="Tài liệu">{documents[c.documentType]}<small>{roles[c.signingRole]}</small></td>
                  <td data-label="Tình trạng"><Situation row={row}/>{row.anomaly && <small className={styles.danger}>⚠ Có sai khác</small>}</td>
                  <td data-label="Bắt đầu">{formatShortVnDateTime(row.startedAt)}<small>#{row.attemptId}</small></td>
                  <td data-label="Thao tác"><button className={styles.link} disabled={locked}
                    aria-label={'Kiểm tra lượt #' + row.attemptId} aria-expanded={id === row.attemptId}
                    onClick={() => void openRow(row.attemptId)}>Kiểm tra <Icon name="chevron" size={15}/></button></td>
                </tr>;
              })}</tbody>
            </DataTable>
          </div>
          <PaginationBar page={queue.page} pageSizeOptions={DRL_PAGE_SIZES} disabled={locked}
            onPageChange={page => changePage({page})} onPageSizeChange={size => changePage({size})}/>
        </>)}
    </section>
  </SplitWorkspace>;
}
