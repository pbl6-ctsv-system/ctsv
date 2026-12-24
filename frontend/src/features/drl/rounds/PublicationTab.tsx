import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, PaginationBar, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { progress, publish } from '../api/publication';
import { listReviewClasses, type ReviewClassItem } from '../api/review';
import { normalizeNetworkError, useDrlRead } from '../shared/useDrlRead';
import drl from '../shared/DrlChrome.module.css';
import { ClassScores, type ReloadRound } from './AdjustmentTab';
import styles from './AdjustmentTab.module.css';

interface Props {
  client: AuthClient;
  roundId: string;
  canApprove: boolean;
  reloadRound: ReloadRound;
  onPublished: () => void;
}

export function PublicationTab({ client, roundId, canApprove, reloadRound, onPublished }: Props) {
  const [page, setPage] = useState(0);
  const [selected, select] = useState<ReviewClassItem>();
  const [confirm, setConfirm] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<Error>();
  const [committed, setCommitted] = useState(false);
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);
  const load = useCallback((signal: AbortSignal) => progress(client, roundId, signal), [client, roundId]);
  const status = useDrlRead(load);
  const read = useCallback((signal: AbortSignal) => listReviewClasses(client, roundId, page, 20, signal, true),
    [client, roundId, page]);
  const list = useDrlRead(read, canApprove && !!status.data);
  const data = status.data;
  const reported = useRef(false);
  useEffect(() => {
    if ((committed || data?.published) && !reported.current) {
      reported.current = true;
      onPublished();
    }
  }, [committed, data?.published, onPublished]);
  const allowed = !committed && canApprove && data?.allowedActions.includes('publish');

  async function submit() {
    if (!allowed || pending.current) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setError(undefined);
    try {
      await publish(client, roundId, request.signal);
      if (request.signal.aborted) return;
      setCommitted(true);
    } catch (cause) {
      if (!request.signal.aborted) setError(normalizeNetworkError(cause));
    } finally {
      pending.current = null;
      if (!request.signal.aborted) {
        setBusy(false);
        setConfirm(false);
        status.retry();
      }
    }
  }

  if (selected && canApprove) return <ClassScores client={client} target={selected} reloadRound={reloadRound}
    back={() => { select(undefined); status.retry(); }} />;
  return <section className={styles.stack} aria-label="Tiến độ công bố">
    {error && !data?.published && <NoticeBanner tone="warn">{error.message}</NoticeBanner>}
    {(committed || data?.published) && <NoticeBanner tone="ok">Đã công bố kết quả toàn đợt.</NoticeBanner>}
    {!data ? <StatePanel loading={status.loading} error={status.error} onRetry={status.retry} /> : <>
      <h2>Điều kiện công bố toàn đợt</h2>
      <div className={drl.tableFrame}>
        <table aria-label="Điều kiện công bố">
          <thead><tr><th scope="col">Mốc</th><th scope="col">Đã đạt</th><th scope="col">Tổng</th></tr></thead>
          <tbody>{[
            ['Lớp đã gửi Khoa', data.sentCount, data.classCount],
            ['Lớp đã được Khoa ký', data.signedCount, data.classCount],
            ['Lớp đã được CTSV xác nhận', data.confirmedCount, data.classCount],
            ['Khoa hoàn tất', data.completedFacultyCount, data.facultyCount],
            ['Phiếu có kết quả hợp lệ', data.validResultCount, data.ballotCount],
          ].map(([label, count, total]) => <tr key={label}>
            <th scope="row">{label}</th><td>{count}</td><td>{total}</td>
          </tr>)}</tbody>
        </table>
      </div>
      <div className={styles.row}>
        <button className={kit.btn} disabled={busy} onClick={status.retry}>Cập nhật tiến độ</button>
        {allowed && <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy}
          onClick={() => setConfirm(true)}>Công bố kết quả</button>}
      </div>
      {canApprove && <>
        <h2>Lớp đã được CTSV xác nhận</h2>
        {!list.data ? <StatePanel loading={list.loading} error={list.error} onRetry={list.retry} />
          : !list.data.items.length ? <NoticeBanner tone="info">Chưa có lớp được xác nhận.</NoticeBanner>
          : list.data.items.map(row => <div className={styles.row} key={row.classRoundId}>
            <strong>{row.classCode} · {row.className}</strong>
            <button className={kit.btn} onClick={() => select(row)}>Rà soát lớp {row.classCode}</button>
          </div>)}
        {list.data && list.data.page.totalPages > 1 &&
          <PaginationBar page={list.data.page} onPageChange={setPage} pageSizeOptions={[20]} />}
      </>}
      {allowed && confirm && <ModalDialog title="Công bố toàn đợt?" busy={busy} onClose={() => setConfirm(false)}
        footer={<>
          <button className={kit.btn} disabled={busy} onClick={() => setConfirm(false)}>Hủy</button>
          <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy} onClick={() => void submit()}>Xác nhận công bố</button>
        </>}>
        <p>Hệ thống lấy kết quả mới nhất, kể cả thay đổi sau lần rà soát. Sau công bố không thể điều chỉnh hoặc ký thêm.</p>
      </ModalDialog>}
    </>}
  </section>;
}
