import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { createIdempotencyKey } from '../../foundation/authz/authzAdminModel';
import { PdfViewer } from '../../../shared/ui/pdf';
import { ModalDialog, StatePanel, kitStyles as kit } from '../../../shared/ui/kit';
import { getSigningDocument, signSlot, type SigningDocument, type SigningState } from '../api/signing';
import { useDrlRead } from '../shared/useDrlRead';
import { classDate, classFailure } from '../classes/classModel';
import styles from './Dossier.module.css';
import pageStyles from '../personal/Personal.module.css';
import drl from '../shared/DrlChrome.module.css';

type Props = {
  client: AuthClient;
  classRoundId: string;
  documentId: string;
  documentType: SigningDocument['documentType'];
  minutesDocumentId?: string;
  onBack: () => void;
};
type Slot = SigningDocument['signingSlots'][number];
type Intent = { documentId: string; slotId: string; key: string; tag: string; revision: number };
const roles = { lop_truong: 'Lớp trưởng', gvcn: 'Giáo viên chủ nhiệm', khoa: 'Đại diện Khoa' };
const states: Record<SigningState, string> = {
  PREPARED: 'Chưa ký', IN_PROGRESS: 'Đang xử lý', SIGNED: 'Đã ký',
  PENDING_SAVE: 'Chờ lưu bản ký', PENDING_RECONCILIATION: 'Chờ đối soát',
};

function documentKey({ data, etag }: { data: SigningDocument; etag: string }) {
  return [data.classRoundId, data.documentId, etag, data.documentVersionId, data.file.fileId, data.file.sha256].join(':');
}

function resultMessage(state: SigningState, provider: SigningDocument['provider']) {
  if (state === 'PENDING_SAVE') return 'Lượt ký đang chờ lưu bản ký.';
  if (state === 'PENDING_RECONCILIATION') return 'Lượt ký đang chờ đối soát.';
  return provider === 'REAL' ? 'Đã ký và lưu bằng chứng.' : 'Đã ký mô phỏng và lưu bằng chứng.';
}

export function SigningPanel({ client, classRoundId, documentId, documentType, minutesDocumentId, onBack }: Props) {
  const [activeDocumentId, setActiveDocumentId] = useState(documentId);
  const [revision, setRevision] = useState(0);
  const [busySlot, setBusySlot] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [writeError, setWriteError] = useState<string>();
  const [confirmSlot, setConfirmSlot] = useState<Slot>();
  const [viewedKey, setViewedKey] = useState<string>();
  const [pendingIntent, setPendingIntent] = useState<Intent>();
  const [viewedMinutes, setViewedMinutes] = useState<string>();
  const writing = useRef(false);
  const isMinutes = activeDocumentId === minutesDocumentId;
  const expectedMinutes = isMinutes ? undefined : viewedMinutes;
  const load = useCallback(async (signal: AbortSignal) => {
    const result = await getSigningDocument(client, activeDocumentId, signal);
    if (result.data.classRoundId !== classRoundId || result.data.documentType !== (isMinutes ? 'BIEN_BAN' : documentType)) {
      throw new Error('Văn bản không đúng loại hoặc không thuộc hồ sơ lớp này.');
    }
    let minutesVerified = false;
    if (expectedMinutes && minutesDocumentId && result.data.documentType === 'BANG_TONG_HOP') {
      const minutes = await getSigningDocument(client, minutesDocumentId, signal);
      minutesVerified = minutes.data.classRoundId === classRoundId && minutes.data.documentType === 'BIEN_BAN'
        && minutes.data.file.fileId !== result.data.file.fileId && documentKey(minutes) === expectedMinutes;
    }
    return { ...result, minutesVerified };
  }, [client, activeDocumentId, classRoundId, isMinutes, documentType, expectedMinutes, minutesDocumentId]);
  const signing = useDrlRead(load, true, revision);
  const view = signing.data?.data;
  const fingerprint = signing.data && documentKey(signing.data);
  const pending = pendingIntent?.documentId === activeDocumentId ? pendingIntent : undefined;
  const assigned = view?.signingSlots.find(slot => slot.allowedActions.includes('sign') || slot.slotId === pending?.slotId);

  useEffect(() => {
    setActiveDocumentId(documentId);
    setViewedMinutes(undefined);
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setBusySlot(undefined);
    setNotice(undefined);
    setWriteError(undefined);
    setPendingIntent(undefined);
  }, [documentId, client]);

  useEffect(() => {
    if (pending && view?.signingSlots.some(slot => slot.slotId === pending.slotId && slot.state === 'SIGNED')) {
      setPendingIntent(undefined);
      setWriteError(undefined);
    }
  }, [pending, view]);

  const reload = useCallback(() => {
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setRevision(value => value + 1);
  }, []);

  useEffect(() => {
    const refresh = () => {
      if (!writing.current && !document.hidden) reload();
    };
    window.addEventListener('focus', refresh);
    document.addEventListener('visibilitychange', refresh);
    return () => {
      window.removeEventListener('focus', refresh);
      document.removeEventListener('visibilitychange', refresh);
    };
  }, [reload]);

  function switchDocument(id: string) {
    if (id === minutesDocumentId) setViewedMinutes(undefined);
    setActiveDocumentId(id);
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setNotice(undefined);
    setWriteError(undefined);
  }

  function canSubmit(slot: Slot) {
    if (busySlot || !view || !fingerprint || viewedKey !== fingerprint || slot.state === 'SIGNED') {
      return false;
    }
    if (slot.signerRole === 'khoa' && !signing.data?.minutesVerified) return false;
    const active = view.activeAttempt;
    if (!pending) return !active && slot.allowedActions.includes('sign');
    return pending.slotId === slot.slotId && pending.revision !== revision
      && (!active || active.slotId === slot.slotId && active.state !== 'IN_PROGRESS');
  }

  async function sign(slot: Slot) {
    if (!view || !signing.data || writing.current || !canSubmit(slot)) return;
    const intent = pending ?? { documentId: activeDocumentId, slotId: slot.slotId, key: createIdempotencyKey(), tag: signing.data.etag, revision };
    writing.current = true;
    setBusySlot(slot.slotId);
    setNotice(undefined);
    setWriteError(undefined);
    try {
      const result = await signSlot(client, intent.documentId, intent.slotId, intent.tag, intent.key);
      setNotice(resultMessage(result.data.state, view.provider));
      setPendingIntent(undefined);
      setViewedMinutes(undefined);
      reload();
    } catch (error) {
      if (error instanceof ApiError && error.status >= 400 && error.status < 500
          && error.code !== 'IDEMPOTENCY_IN_PROGRESS') {
        setPendingIntent(undefined);
        setWriteError(error.status === 412 ? 'Văn bản đã thay đổi. Hãy kiểm tra lại bản hiện hành trước khi ký.' : classFailure(error));
        if ([403, 404, 412].includes(error.status)) {
          setViewedMinutes(undefined);
          reload();
        }
      } else {
        setPendingIntent({ ...intent, revision });
        setWriteError('Chưa xác định được kết quả ký. Hãy đọc lại văn bản trước khi đối chiếu lệnh đã gửi.');
      }
    } finally {
      writing.current = false;
      setConfirmSlot(undefined);
      setBusySlot(undefined);
    }
  }

  const providerLabel = view?.provider === 'REAL' ? 'Ký' : 'Ký mô phỏng';

  return <section className={styles.section} aria-labelledby="drl-signing-title">
    <div className={styles.readerHeader}>
      <button type="button" className={kit.btn} disabled={!!busySlot} onClick={onBack}>Về danh sách văn bản</button>
      <h2 id="drl-signing-title">{view ? providerLabel : 'Văn bản ký'}</h2>
    </div>
    {minutesDocumentId && <div role="group" className={styles.actions} aria-label="Văn bản trong hồ sơ">
      <button type="button" className={kit.btn} disabled={isMinutes || !!busySlot} onClick={() => switchDocument(minutesDocumentId)}>Xem biên bản</button>
      <button type="button" className={kit.btn} disabled={!isMinutes || !!busySlot} onClick={() => switchDocument(documentId)}>Xem bảng tổng hợp</button>
    </div>}
    {signing.loading && <StatePanel loading />}
    {signing.error && <div role="alert">{classFailure(signing.error)} <button type="button" className={kit.btn} onClick={signing.retry}>Đọc lại văn bản</button></div>}
    {notice && <p role="status" className={pageStyles.message}>{notice}</p>}
    {view && <>
      {assigned?.signerRole === 'khoa' && !signing.data?.minutesVerified &&
        <p role="status">Khoa cần mở và kiểm tra cả biên bản lẫn bảng tổng hợp trước khi ký.</p>}
      {(writeError || pending || view.activeAttempt) && <div role={writeError ? 'alert' : 'status'} className={pageStyles.message}>
        <span>{writeError ?? (view.activeAttempt ? 'Văn bản đang có lượt ký chưa hoàn tất.' : 'Hãy đọc lại trước khi đối chiếu lệnh đã gửi.')}</span>{' '}
        <button type="button" className={kit.btn} disabled={!!busySlot} onClick={reload}>Đọc lại văn bản</button>
      </div>}
      <p>{view.provider === 'REAL' ? 'Văn bản được ký qua dịch vụ ký số.' : 'Đây là bản mô phỏng, chưa xác minh chữ ký số thực.'}</p>
      <PdfViewer key={fingerprint} client={client} fileId={view.file.fileId} title={view.title} fileName={view.file.fileName}
        initialPage={assigned?.page ?? undefined} expectedSha256={view.file.sha256}
        onReady={() => {
          if (fingerprint) {
            setViewedKey(fingerprint);
            if (isMinutes) setViewedMinutes(fingerprint);
          }
        }} />
      <div className={drl.tableFrame + ' ' + styles.tableScroll} role="region" aria-label="Vị trí ký" tabIndex={0}>
        <table className={styles.table} aria-label="Vị trí ký">
          <thead><tr><th scope="col">Vai trò</th><th scope="col">Người được giao</th><th scope="col">Trạng thái</th><th scope="col">Người ký và thời điểm</th><th scope="col">Thao tác</th></tr></thead>
          <tbody>{view.signingSlots.map(slot => {
            const replay = pending?.slotId === slot.slotId;
            return <tr key={slot.slotId}>
              <td>{roles[slot.signerRole]}</td>
              <td>{slot.assignedName ?? 'Chưa phân công'}</td>
              <td>{slot.state ? states[slot.state] : 'Chưa có thông tin'}</td>
              <td>{slot.signedBy ?? '—'}{slot.signedAt && <><br /><time dateTime={slot.signedAt}>{classDate(slot.signedAt)}</time></>}</td>
              <td>{slot.state !== 'SIGNED' && (slot.allowedActions.includes('sign') || replay)
                ? <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canSubmit(slot)}
                  onClick={() => setConfirmSlot(slot)}>{busySlot === slot.slotId ? 'Đang ký…' : replay ? 'Đối chiếu lệnh đã gửi' : viewedKey === fingerprint ? providerLabel : 'Mở PDF để ký'}</button>
                : '—'}</td>
            </tr>;
          })}</tbody>
        </table>
      </div>
      {confirmSlot && <ModalDialog title="Xác nhận ký văn bản" busy={!!busySlot} onClose={() => setConfirmSlot(undefined)} footer={<>
        <button type="button" className={kit.btn} disabled={!!busySlot} onClick={() => setConfirmSlot(undefined)}>Hủy</button>
        <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canSubmit(confirmSlot)} onClick={() => void sign(confirmSlot)}>Xác nhận ký</button>
      </>}>
        <p>{view.title} · {roles[confirmSlot.signerRole]}</p>
        <p>{pending ? 'Đối chiếu lệnh đã gửi với cùng mã yêu cầu và phiên bản PDF ban đầu.' : 'Hãy kiểm tra đúng bản PDF và vị trí được giao trước khi xác nhận.'}</p>
      </ModalDialog>}
    </>}
  </section>;
}
