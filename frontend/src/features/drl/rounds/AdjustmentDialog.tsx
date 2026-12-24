import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { adjustmentHistory, downloadProposal, saveAdjustment, uploadProposal,
  type HistoryEntry, type ScoreRow } from '../api/adjustments';
import { normalizeNetworkError, useDrlRead } from '../shared/useDrlRead';
import { formatTenths, parseScore } from '../personal/personalModel';
import styles from './AdjustmentTab.module.css';

type Props = {
  client: AuthClient;
  roundId: string;
  row: ScoreRow;
  lastFile?: string;
  refreshing: boolean;
  readError?: Error;
  retry: () => void;
  onRecheck: (denied: boolean) => void;
  onClose: () => void;
  onSaved: (entry: HistoryEntry) => void;
};

export function AdjustmentDialog({ client, roundId, row, lastFile, refreshing, readError, retry, onRecheck, onClose, onSaved }: Props) {
  const { classRoundId, ballotId, allowedActions } = row;
  const [page, setPage] = useState(0);
  const [correction, setCorrection] = useState(false);
  const [total, setTotal] = useState(row.finalScore);
  const [blurred, setBlurred] = useState(false);
  // Pinned form limits are validated by the server. The UI uses the largest configurable form score.
  const parsed = parseScore(total, '999.9');
  const shownTotal = blurred && !parsed.error ? formatTenths(parsed.tenths) : total;
  const [reason, setReason] = useState('');
  const [file, setFile] = useState<File>();
  const [existing, setExisting] = useState('');
  const [error, setError] = useState<Error>();
  const [busy, setBusy] = useState(false);
  const pending = useRef<AbortController | null>(null);
  const upload = useRef<{ file: File; key: string; id?: string } | null>(null);
  const command = useRef<{ intent: string; key: string } | null>(null);
  const read = useCallback((signal: AbortSignal) => adjustmentHistory(client, { roundId, classRoundId, ballotId }, page, signal),
    [client, roundId, classRoundId, ballotId, page]);
  const history = useDrlRead(read, !refreshing);
  useEffect(() => () => pending.current?.abort(), []);
  useEffect(() => {
    if (history.error instanceof ApiError && [403, 404].includes(history.error.status)) onRecheck(true);
  }, [history.error, onRecheck]);
  const writable = !refreshing && allowedActions.includes(correction ? 'correctAdjustment' : 'adjust');
  const target = { roundId, classRoundId, ballotId };

  async function run(action: (signal: AbortSignal) => Promise<void>) {
    if (pending.current) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setError(undefined);
    try {
      await action(request.signal);
    } catch (cause) {
      if (request.signal.aborted) return;
      if (cause instanceof ApiError && [403, 404].includes(cause.status)) {
        onRecheck(true);
      } else if (cause instanceof ApiError && cause.code === 'DRL_ADJUSTMENT_STATE_CONFLICT') {
        setError(new Error('Điểm hoặc trạng thái đợt đã thay đổi. Kiểm tra lại kết quả trước khi tiếp tục.'));
        onRecheck(false);
      } else {
        setError(normalizeNetworkError(cause));
      }
    } finally {
      pending.current = null;
      if (!request.signal.aborted) setBusy(false);
    }
  }

  async function save(signal: AbortSignal) {
    if (!writable) return;
    const officeTotal = correction ? row.finalScore : total.replace(',', '.');
    if ((!correction && parsed.error) || !reason.trim()) {
      throw new Error('Nhập tổng điểm hợp lệ và lý do.');
    }
    let supportingFileId = existing;
    if (!existing && file && allowedActions.includes('uploadDocument')) {
      if (upload.current?.file !== file) upload.current = { file, key: crypto.randomUUID() };
      const item = upload.current;
      supportingFileId = item.id ?? await uploadProposal(client, target, file, item.key, signal);
      item.id = supportingFileId;
    }
    if (signal.aborted) return;
    if (!supportingFileId) throw new Error('Hãy chọn tờ trình PDF.');
    const body = { officeTotal, reason: reason.trim(), supportingFileId };
    const intent = JSON.stringify([correction, body]);
    if (command.current?.intent !== intent) command.current = { intent, key: crypto.randomUUID() };
    const entry = await saveAdjustment(client, target, correction, body, command.current.key, signal);
    if (!signal.aborted) onSaved(entry);
  }

  return <ModalDialog title={row.studentCode + ' · ' + row.studentName} size="lg" busy={busy} onClose={onClose}
    footer={<>
      <button className={kit.btn} disabled={busy} onClick={onClose}>Đóng</button>
      {writable && <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy || !history.data}
        onClick={() => void run(save)}>{correction ? 'Lưu đính chính' : 'Lưu điều chỉnh'}</button>}
    </>}>
    {refreshing ? <StatePanel loading={!readError} error={readError} onRetry={retry} /> : <div className={styles.stack}>
      <p>Điểm lớp chốt {row.lockedClassTotal} · Điểm cuối {row.finalScore} · {row.finalRating}</p>
      {error && <NoticeBanner tone="err">{error.message}</NoticeBanner>}
      {writable && <fieldset disabled={busy} className={styles.fields}>
        <legend>Thông tin thay đổi</legend>
        {allowedActions.includes('correctAdjustment') && <label>
          <input type="checkbox" checked={correction} onChange={e => setCorrection(e.target.checked)} />
          Đính chính lý do hoặc tờ trình, giữ nguyên tổng
        </label>}
        <label className={styles.field}>Tổng điểm CTSV
          <input inputMode="decimal" value={correction ? row.finalScore.replace('.', ',') : shownTotal} readOnly={correction}
            onFocus={() => setBlurred(false)} onBlur={() => setBlurred(true)}
            aria-invalid={!correction && blurred && !!parsed.error}
            onChange={e => setTotal(e.target.value)} />
        </label>
        <label className={styles.field}>Lý do
          <textarea maxLength={2000} rows={3} value={reason} onChange={e => setReason(e.target.value)} />
        </label>
        {allowedActions.includes('uploadDocument') && <label className={styles.field}>Tờ trình PDF (tối đa 10 MB)
          <input type="file" accept="application/pdf" onChange={e => {
            setFile(e.target.files?.[0]);
            setExisting('');
          }} />
        </label>}
        {lastFile && <button className={kit.btn} onClick={() => setExisting(lastFile)}>Dùng tờ trình vừa lưu của lớp</button>}
        {existing && <NoticeBanner tone="info">Đã chọn tờ trình số {existing}. Chọn tệp mới để thay thế.</NoticeBanner>}
      </fieldset>}
      <h3>Lịch sử điều chỉnh</h3>
      {!history.data ? <StatePanel error={history.error} loading={history.loading} onRetry={history.retry} />
        : !history.data.items.length ? <p>Chưa có điều chỉnh.</p>
        : history.data.items.map(item => <article key={item.adjustmentId} className={styles.entry}>
          <strong>Lần {item.adjustmentNumber} · {item.previousScore} → {item.finalScore} · {item.finalRating}</strong>
          <p>{item.reason}</p>
          <p>Người thực hiện {item.actorId} · {new Date(item.adjustedAt).toLocaleString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh' })}</p>
          <div className={styles.row}>
            {item.allowedActions.includes('downloadPdf') && <button className={kit.btn} disabled={busy}
              onClick={() => void run(signal => downloadProposal(client, target, item.supportingFileId, signal))}>Tải tờ trình</button>}
            {writable && <button className={kit.btn} disabled={busy}
              onClick={() => setExisting(item.supportingFileId)}>Dùng lại tờ trình này</button>}
          </div>
        </article>)}
      {history.data && history.data.page.totalPages > 1 &&
        <PaginationBar page={history.data.page} pageSizeOptions={[20]} onPageChange={setPage} />}
    </div>}
  </ModalDialog>;
}
