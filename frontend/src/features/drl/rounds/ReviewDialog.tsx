import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { PdfViewer } from '../../../shared/ui/pdf';
import { confirmReview, downloadReviewPdf, getReviewDetail } from '../api/review';
import { normalizeNetworkError, useDrlRead } from '../shared/useDrlRead';
import styles from './ReviewTab.module.css';

type Props = { client: AuthClient; roundId: string };
const labels = { minutes: 'Biên bản', summary: 'Bảng tổng hợp' };
type DocumentType = keyof typeof labels;

export function ReviewDialog({ client, roundId, classRoundId, onRecheck, onClose, onConfirmed }: Props & {
  classRoundId: string;
  onRecheck: () => void;
  onClose: () => void;
  onConfirmed?: (message: string) => void;
}) {
  const load = useCallback((signal: AbortSignal) => getReviewDetail(client, roundId, classRoundId, signal),
    [client, roundId, classRoundId]);
  const { data, error, loading, retry } = useDrlRead(load);
  const [viewer, setViewer] = useState<DocumentType>();
  const [busy, setBusy] = useState(false);
  const [failure, setFailure] = useState<{ error: Error; write: boolean }>();
  const pending = useRef<AbortController | null>(null);
  useEffect(() => () => pending.current?.abort(), []);

  async function submit(type?: DocumentType) {
    if (pending.current || !data || (!type && !onConfirmed)) return;
    const request = new AbortController();
    pending.current = request;
    setBusy(true);
    setFailure(undefined);
    try {
      if (type) {
        await downloadReviewPdf(client, roundId, classRoundId, type, request.signal);
      } else {
        const result = await confirmReview(client, roundId, classRoundId, request.signal);
        if (!request.signal.aborted) {
          onConfirmed?.('Đã xác nhận hồ sơ lớp ' + data.classCode + ' lúc ' + new Date(result.confirmedAt).toLocaleString('vi-VN'));
        }
      }
    } catch (cause) {
      if (!request.signal.aborted) {
        setFailure({ error: normalizeNetworkError(cause), write: !type });
        if (!type) {
          retry();
          onRecheck();
        }
      }
    } finally {
      pending.current = null;
      if (!request.signal.aborted) setBusy(false);
    }
  }

  return <ModalDialog title={data ? 'Hồ sơ lớp ' + data.classCode : 'Hồ sơ lớp'} size="lg" busy={busy}
    onClose={onClose} footer={<>
      <button className={kit.btn} disabled={busy} onClick={onClose}>Đóng</button>
      {onConfirmed && data?.allowedActions.includes('review') &&
        <button className={kit.btn + ' ' + kit.btnPrimary} disabled={busy} onClick={() => void submit()}>
          Xác nhận hồ sơ
        </button>}
    </>}>
    {failure && !(failure.write && data?.confirmedAt) && <NoticeBanner tone="warn">{failure.error.message}</NoticeBanner>}
    {!data ? <StatePanel loading={loading} error={error} onRetry={retry} /> : <div className={styles.section}>
      <p>{data.className} · Đã xác minh {data.signedCount}/{data.expectedSignedCount} chữ ký</p>
      {data.confirmedAt && <p>CTSV đã xác nhận lúc {new Date(data.confirmedAt).toLocaleString('vi-VN')}</p>}
      {(['minutes', 'summary'] as const).map(type => <div className={styles.row} key={type}>
        <strong>{labels[type]}</strong>
        <div className={styles.actions}>
          {data[type].allowedActions.includes('viewAttachment') &&
            <button className={kit.btn} onClick={() => setViewer(type)}>Xem {labels[type].toLowerCase()}</button>}
          {data[type].allowedActions.includes('downloadPdf') &&
            <button className={kit.btn} disabled={busy} onClick={() => void submit(type)}>Tải {labels[type].toLowerCase()}</button>}
        </div>
      </div>)}
      {viewer && data[viewer].allowedActions.includes('viewAttachment') &&
        <PdfViewer key={data[viewer].fileId} client={client} fileId={data[viewer].fileId}
          title={labels[viewer]} fileName={data[viewer].fileName} expectedSha256={data[viewer].sha256} />}
    </div>}
  </ModalDialog>;
}
