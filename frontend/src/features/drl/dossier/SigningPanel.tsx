import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { createIdempotencyKey } from '../../foundation/authz/authzAdminModel';
import { PdfViewer } from '../../../shared/ui/pdf';
import { StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { getSigningDocument, signSlot, type SigningDocument } from '../api/signing';
import { useDrlRead } from '../shared/useDrlRead';
import { classFailure } from '../classes/classModel';
import styles from './Dossier.module.css';
import pageStyles from '../personal/Personal.module.css';
import drl from '../shared/DrlChrome.module.css';

type Props = { client: AuthClient; documentId: string; minutesDocumentId?: string; onBack: () => void };

export function SigningPanel({ client, documentId, minutesDocumentId, onBack }: Props) {
  const [activeDocumentId, setActiveDocumentId] = useState(documentId);
  const [revision, setRevision] = useState(0);
  const [busySlot, setBusySlot] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [writeError, setWriteError] = useState<string>();
  const [confirmSlot, setConfirmSlot] = useState<string>();
  const [viewedKey, setViewedKey] = useState<string>();
  const [pendingIntent, setPendingIntent] = useState<{ slotId: string; fingerprint: string; key: string; tag: string }>();
  const viewedDocuments = useRef(new Map<string, string>());
  const load = useCallback((signal: AbortSignal) => getSigningDocument(client, activeDocumentId, signal), [client, activeDocumentId]);
  const signing = useDrlRead(load, true, revision);
  const view: SigningDocument | undefined = signing.data?.data;
  const fingerprint = view && signing.data && `${signing.data.etag}:${view.documentVersionId}:${view.file.fileId}:${view.file.sha256}`;

  useEffect(() => {
    setActiveDocumentId(documentId);
    viewedDocuments.current.clear();
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setBusySlot(undefined);
    setNotice(undefined);
    setWriteError(undefined);
    setPendingIntent(undefined);
  }, [documentId]);
  useEffect(() => {
    if (!fingerprint || pendingIntent?.fingerprint !== documentId + ':' + fingerprint) {
      setViewedKey(undefined);
      setConfirmSlot(undefined);
    }
  }, [documentId, fingerprint, pendingIntent?.fingerprint]);

  async function sign(slotId: string) {
    if (!view || busySlot) return;
    const slot = view.signingSlots.find(item => item.slotId === slotId);
    const replay = pendingIntent?.slotId === slotId && pendingIntent.fingerprint.startsWith(documentId + ':');
    if ((!slot || (!slot.allowedActions.includes('sign') && !replay)) || !fingerprint
      || (!replay && viewedKey !== fingerprint)) return;
    if (slot.signerRole === 'khoa' && minutesDocumentId && !viewedDocuments.current.has(minutesDocumentId)) {
      setWriteError('Khoa cần mở và kiểm tra cả biên bản lẫn bảng tổng hợp trước khi ký.');
      return;
    }
    if (view.activeAttempt && view.activeAttempt.slotId === slotId) {
      setWriteError('Lượt ký đang được xử lý. Hãy đọc lại trạng thái trước khi gửi lệnh mới.');
      return;
    }
    setBusySlot(slotId);
    setNotice(undefined);
    setWriteError(undefined);
    try {
      const current = pendingIntent && pendingIntent.slotId === slotId
        ? pendingIntent : { slotId, fingerprint: documentId + ':' + fingerprint, key: createIdempotencyKey(), tag: signing.data!.etag };
      setPendingIntent(current);
      const result = await signSlot(client, activeDocumentId, slotId, current.tag, current.key);
      setNotice(result.status === 200 ? 'Đã ký mô phỏng và lưu bằng chứng.' : 'Lượt ký đang chờ đối soát.');
      setPendingIntent(undefined);
      viewedDocuments.current.clear();
      setConfirmSlot(undefined);
      setRevision(value => value + 1);
    } catch (error) {
      setWriteError('Chưa xác định được kết quả ký. Giữ nguyên lệnh hiện tại và đọc lại trạng thái trước khi quyết định gửi tiếp.');
      setConfirmSlot(undefined);
    } finally {
      setBusySlot(undefined);
    }
  }

  const isMinutes = minutesDocumentId !== undefined && activeDocumentId === minutesDocumentId;
  const providerLabel = view?.provider === 'REAL' ? 'Ký' : 'Ký mô phỏng';
  const providerNotice = view?.provider === 'REAL'
    ? 'Provider REAL. Kết quả được đối soát qua dịch vụ ký đang cấu hình.'
    : 'Provider STUB. Kết quả được đánh dấu SIMULATED và chưa xác minh CA thật.';

  return <section className={styles.section} aria-labelledby="drl-signing-title">
    <div className={styles.readerHeader}>
      <button type="button" className={kit.btn} onClick={onBack}>Về danh sách văn bản</button>
      <h2 id="drl-signing-title">{providerLabel}</h2>
    </div>
    {minutesDocumentId && <div role="group" aria-label="Văn bản trong hồ sơ">
      <button type="button" className={kit.btn} disabled={isMinutes} onClick={() => { setActiveDocumentId(minutesDocumentId); setViewedKey(undefined); }}>Xem biên bản</button>
      <button type="button" className={kit.btn} disabled={!isMinutes} onClick={() => { setActiveDocumentId(documentId); setViewedKey(undefined); }}>Xem bảng tổng hợp</button>
    </div>}
    {signing.loading && <StatePanel loading />}
    {signing.error && <div role="alert">{classFailure(signing.error)} <button type="button" className={kit.btn} onClick={signing.retry}>Đọc lại văn bản</button></div>}
    {(notice || writeError) && <div aria-live="polite">
      {notice && <p className={pageStyles.message}>{notice}</p>}
      {writeError && <p role="alert" className={pageStyles.message}>{writeError} <button type="button" className={kit.btn} onClick={() => setRevision(value => value + 1)}>Đọc lại văn bản</button></p>}
    </div>}
    {view && <>
      <p>Provider: <strong>{view.provider}</strong>. {providerNotice}</p>
      <PdfViewer client={client} fileId={view.file.fileId} title={view.title} fileName={view.file.fileName} expectedSha256={view.file.sha256}
        onReady={() => {
          if (fingerprint) {
            setViewedKey(fingerprint);
            viewedDocuments.current.set(activeDocumentId, fingerprint);
          }
        }} />
      <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Vị trí ký" tabIndex={0}>
        <table className={styles.table} aria-label="Vị trí ký">
          <thead><tr><th scope="col">Vai trò</th><th scope="col">Người được giao</th><th scope="col">Trạng thái</th><th scope="col">Thao tác</th></tr></thead>
          <tbody>{view.signingSlots.map(slot => <tr key={slot.slotId}>
            <td>{slot.signerRole}</td>
            <td>{slot.assignedName ?? 'Chưa phân công'}</td>
            <td>{slot.state}</td>
            <td>{(slot.allowedActions.includes('sign') || pendingIntent?.slotId === slot.slotId)
              ? <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!!busySlot || viewedKey !== fingerprint || (!!view.activeAttempt && pendingIntent?.slotId !== slot.slotId)}
                onClick={() => setConfirmSlot(slot.slotId)}>{busySlot === slot.slotId ? 'Đang ký…' : pendingIntent?.slotId === slot.slotId ? 'Đối chiếu lệnh đã gửi' : viewedKey === fingerprint ? providerLabel : 'Mở PDF để ký'}</button>
              : slot.state === 'SIGNED' ? 'Đã ký' : 'Chưa đến lượt'}</td>
          </tr>)}</tbody>
        </table>
      </div>
      {confirmSlot && <div role="dialog" aria-modal="true" aria-labelledby="drl-sign-confirm-title" className={styles.section}>
        <h3 id="drl-sign-confirm-title">Xác nhận ký văn bản</h3>
        <p>Bạn đang xác nhận đúng bản PDF đã mở và đúng vị trí được giao. Lệnh sẽ dùng cùng một mã chống gửi lặp nếu cần đọc lại sau lỗi kết nối.</p>
        <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!!busySlot} onClick={() => void sign(confirmSlot)}>Xác nhận ký</button>
        <button type="button" className={kit.btn} disabled={!!busySlot} onClick={() => setConfirmSlot(undefined)}>Hủy</button>
      </div>}
    </>}
  </section>;
}
