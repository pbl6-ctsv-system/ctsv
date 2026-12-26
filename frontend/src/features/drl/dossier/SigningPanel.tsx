import { useRefreshOnReturn } from '../shared/useRefreshOnReturn';
import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { createIdempotencyKey } from '../../foundation/authz/authzAdminModel';
import { AdvisorReader, advisorIdentity, classSigner, firstDocument, type AdvisorContext } from './AdvisorReader';
import { FacultyReader, type FacultyContext } from '../faculty/FacultyReader';
import { progressClassLabel } from '../shared/display';
import { ModalDialog, StatePanel, StatusTag, kitStyles as kit } from '../../../shared/ui/kit';
import { getSigningDocument, retrySigningSave, signSlot, type SigningDocument, type SigningState } from '../api/signing';
import { useDrlRead, useScopeCheck } from '../shared/useDrlRead';
import { classDate, classFailure } from '../classes/classModel';
import styles from './Dossier.module.css';
import pageStyles from '../scoring/Ballot.module.css';

type Props = {
  client: AuthClient;
  classRoundId: string;
  documentId: string;
  documentType: SigningDocument['documentType'];
  minutesDocumentId?: string;
} & (
  | { faculty:FacultyContext; advisor?:never; onBack:()=>void }
  | { advisor:AdvisorContext; faculty?:never; onBack?:never }
);
type Slot = SigningDocument['signingSlots'][number];
type Intent = { documentId: string; slotId: string; attemptId?: string; key: string; tag: string; revision: number };
const roles = { lop_truong: 'Lớp trưởng', gvcn: 'Giáo viên chủ nhiệm', khoa: 'Đại diện Khoa' };
const states: Record<SigningState, string> = {
  PREPARED: 'Chưa ký', IN_PROGRESS: 'Đang xử lý', SIGNED: 'Đã ký',
  PENDING_SAVE: 'Chờ lưu bản ký', PENDING_RECONCILIATION: 'Chờ đối soát',
};

function documentKey({ data, etag }: { data: SigningDocument; etag: string }) {
  return [data.classRoundId, data.documentId, etag, data.documentVersionId, data.file.fileId, data.file.sha256].join(':');
}

function resultMessage(state: SigningState, saving: boolean) {
  if (state === 'PENDING_SAVE') return 'Lượt ký đang chờ lưu bản ký.';
  if (state === 'PENDING_RECONCILIATION') return 'Lượt ký đang chờ đối soát.';
  return saving ? 'Đã lưu bản ký.' : 'Đã ký và lưu văn bản.';
}

const identityWarning = 'Chưa xác định được danh tính hoặc email ký số. Hãy liên hệ quản trị CTSV.';

function signingFailure(error: ApiError) {
  if (error.status === 412) return 'Văn bản đã thay đổi. Hãy kiểm tra lại bản hiện hành và email ký số.';
  const messages: Record<string, string> = {
    DRL_SIGNER_IDENTITY_INVALID: identityWarning,
    DRL_SIGNING_CERTIFICATE_INVALID: 'Không xác định được một chứng thư phù hợp. Hãy kiểm tra email và liên hệ quản trị CA.',
    DRL_SIGNING_REJECTED: 'CA đã từ chối yêu cầu ký. Hãy kiểm tra chứng thư và đọc lại văn bản.',
    DRL_SIGNING_BUSY: 'Văn bản đang được xử lý. Hãy đọc lại để xem kết quả.',
    DRL_SIGNING_NOT_READY: 'Vị trí này chưa sẵn sàng để ký. Hãy đọc lại văn bản.',
    DRL_SIGNING_INTEGRITY_CONFLICT: 'Không thể xác minh bản PDF hiện hành. Hãy liên hệ Phòng CTSV.',
    DEPENDENCY_UNAVAILABLE: 'Dịch vụ ký số chưa sẵn sàng. Hãy đọc lại trạng thái trước khi tiếp tục.',
  };
  return messages[error.code] ?? classFailure(error);
}

export function SigningPanel({ advisor, faculty, client, classRoundId, documentId, documentType, minutesDocumentId, onBack }: Props) {
  const initial = advisor ? firstDocument(advisor.documents,advisor.item) : faculty && !faculty.row.facultySignedAt && minutesDocumentId ? minutesDocumentId : documentId;
  const [activeDocumentId, setActiveDocumentId] = useState(initial);
  const [revision, setRevision] = useState(0);
  const [busySlot, setBusySlot] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [writeError, setWriteError] = useState<string>();
  const [confirmSlot, setConfirmSlot] = useState<Slot>();
  const [viewedKey, setViewedKey] = useState<string>();
  const [pendingIntent, setPendingIntent] = useState<Intent>();
  const [viewedMinutes, setViewedMinutes] = useState<string>();
  const writing = useRef<Intent | null>(null);
  const isMinutes = activeDocumentId === minutesDocumentId;
  const advisorView = !!advisor;
  const expectedMinutes = !faculty || isMinutes ? undefined : viewedMinutes;
  const load = useCallback(async (signal: AbortSignal) => {
    const result = await getSigningDocument(client, activeDocumentId, signal);
    if (result.data.classRoundId !== classRoundId || result.data.documentType !== (isMinutes ? 'BIEN_BAN' : documentType)) {
      throw new Error('Văn bản không đúng loại hoặc không thuộc hồ sơ lớp này.');
    }
    if (advisorView && (!result.data.allowedActions.includes('viewAttachment') || !result.data.file.allowedActions.includes('viewAttachment'))) {
      throw new Error('Bạn chưa được phép xem tài liệu của lớp.');
    }
    let minutesVerified = false;
    if (expectedMinutes && minutesDocumentId && result.data.documentType === 'BANG_TONG_HOP') {
      const minutes = await getSigningDocument(client, minutesDocumentId, signal);
      minutesVerified = minutes.data.classRoundId === classRoundId && minutes.data.documentType === 'BIEN_BAN'
        && minutes.data.file.fileId !== result.data.file.fileId && documentKey(minutes) === expectedMinutes;
    }
    return { ...result, minutesVerified };
  }, [client, activeDocumentId, classRoundId, isMinutes, documentType, expectedMinutes, minutesDocumentId, advisorView]);
  const signing = useDrlRead(load, true, revision);
  useScopeCheck(signing.error, () => (faculty ?? advisor)?.lost());
  const view = signing.data?.data;
  const fingerprint = signing.data && documentKey(signing.data);
  const pending = pendingIntent?.documentId === activeDocumentId ? pendingIntent : undefined;
  const ownSlot = (slot:Slot) => faculty ? slot.signerRole==='khoa' : slot.signerRole===classSigner(advisor.item);
  const assigned = view?.signingSlots.find(slot => ownSlot(slot) && (slot.allowedActions.length > 0 || slot.slotId === pending?.slotId));

  useEffect(() => {
    setActiveDocumentId(initial);
    setViewedMinutes(undefined);
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setBusySlot(undefined);
    setNotice(undefined);
    setWriteError(undefined);
    setPendingIntent(undefined);
    return () => { writing.current = null; };
  }, [initial, client]);

  useEffect(() => {
    if (pending && view?.signingSlots.some(slot => slot.slotId === pending.slotId && (slot.state === 'SIGNED'
        || (!pending.attemptId && slot.allowedActions.includes('retrySave'))))) {
      setPendingIntent(undefined);
      setWriteError(undefined);
    }
  }, [pending, view]);

  const reload = useCallback(() => {
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setRevision(value => value + 1);
  }, []);

  useRefreshOnReturn(() => {
    if (!writing.current) reload();
  });

  function switchDocument(id: string) {
    if (id === minutesDocumentId) setViewedMinutes(undefined);
    setActiveDocumentId(id);
    setViewedKey(undefined);
    setConfirmSlot(undefined);
    setNotice(undefined);
    setWriteError(undefined);
  }

  function canSubmit(slot: Slot) {
    if (!ownSlot(slot) || advisor?.item.roundStatus==='PUBLISHED') return false;
    if (faculty && (faculty.archived || faculty.row.facultySignedAt || slot.signerRole !== 'khoa')) return false;
    if (busySlot || view?.provider !== 'REAL' || slot.state === 'SIGNED') {
      return false;
    }
    const active = view.activeAttempt;
    if (pending && (pending.slotId !== slot.slotId || pending.revision === revision)) return false;
    if (slot.allowedActions.includes('retrySave')) {
      return !!active && (!pending || active.attemptId === pending.attemptId);
    }
    if (pending?.attemptId || !fingerprint || viewedKey !== fingerprint) return false;
    if (slot.signerRole === 'khoa' && !signing.data?.minutesVerified) return false;
    if (pending && active) return active.slotId === slot.slotId && active.state !== 'IN_PROGRESS';
    return !active && !!view.signingEmail && slot.allowedActions.includes('sign');
  }

  async function submit(slot: Slot) {
    if (!view || !signing.data || writing.current || !canSubmit(slot)) return;
    const intent = pending ?? {
      documentId: activeDocumentId, slotId: slot.slotId, key: createIdempotencyKey(), tag: signing.data.etag, revision,
      attemptId: slot.allowedActions.includes('retrySave') ? view.activeAttempt?.attemptId : undefined,
    };
    (faculty ?? advisor)?.busy(true);
    writing.current = intent;
    setBusySlot(slot.slotId);
    setNotice(undefined);
    setWriteError(undefined);
    try {
      const result = intent.attemptId
        ? await retrySigningSave(client, intent.documentId, intent.slotId, intent.attemptId, intent.tag, intent.key)
        : await signSlot(client, intent.documentId, intent.slotId, intent.tag, intent.key);
      if (writing.current !== intent) return;
      setNotice(resultMessage(result.data.state, !!intent.attemptId));
      setPendingIntent(undefined);
      setViewedMinutes(undefined);
      reload();
    } catch (error) {
      if (writing.current !== intent) return;
      if (error instanceof ApiError && (error.status >= 400 && error.status < 500 || error.code === 'DEPENDENCY_UNAVAILABLE')
          && error.code !== 'IDEMPOTENCY_IN_PROGRESS') {
        setPendingIntent(undefined);
        setWriteError(signingFailure(error));
        setViewedMinutes(undefined);
        reload();
      } else {
        setPendingIntent({ ...intent, revision });
        setWriteError(intent.attemptId ? 'Chưa xác định được kết quả lưu. Hãy đọc lại văn bản để kiểm tra.'
          : 'Chưa xác định được kết quả ký. Hãy đọc lại văn bản trước khi đối chiếu lệnh đã gửi.');
      }
    } finally {
      if (writing.current === intent) {
        writing.current = null;
        setConfirmSlot(undefined);
        (faculty ?? advisor)?.busy(false);
        setBusySlot(undefined);
      }
    }
  }

  const messages = <>
    {signing.loading && <StatePanel loading />}
    {signing.error && <div role="alert">{classFailure(signing.error)} <button type="button" className={kit.btn} onClick={signing.retry}>Đọc lại văn bản</button></div>}
    {notice && <p role="status" className={pageStyles.message}>{notice}</p>}
    {view && <>
      {advisor && advisor.item.handover?.submittedAt && view.signingSlots.some(slot=>slot.signerRole==='khoa' && slot.allowedActions.length) &&
        <button className={kit.btn} disabled={!!busySlot} onClick={()=>advisor.onNavigate('/don-vi/drl?classRoundId='+classRoundId)}>Xem tại Đơn vị →</button>}
      {assigned?.signerRole === 'khoa' && !assigned.allowedActions.includes('retrySave') && !signing.data?.minutesVerified &&
        <p role="status">Khoa cần mở và kiểm tra cả biên bản lẫn bảng tổng hợp trước khi ký.</p>}
      {(writeError || pending || view.activeAttempt) && <div role={writeError ? 'alert' : 'status'} className={pageStyles.message}>
        <span>{writeError ?? (view.activeAttempt ? 'Văn bản đang có lượt ký chưa hoàn tất.' : 'Hãy đọc lại trước khi đối chiếu lệnh đã gửi.')}</span>{' '}
        <button type="button" className={kit.btn} disabled={!!busySlot} onClick={reload}>Đọc lại văn bản</button>
      </div>}
    </>}
  </>;
  const pdf = view && {
        showDownload:view.allowedActions.includes('downloadPdf') && view.file.allowedActions.includes('downloadPdf'),
        client, fileId: view.file.fileId, title: view.title, fileName: view.file.fileName,
        initialPage: assigned?.page ?? undefined, expectedSha256: view.file.sha256,
        onReady: () => {
          if (fingerprint) {
            setViewedKey(fingerprint);
            if (isMinutes) setViewedMinutes(fingerprint);
          }
        },
  };
  const sidebar = view && <>
        {view.provider === 'STUB' && <p>Đây là bản mô phỏng, chưa xác minh chữ ký số thực.</p>}
        {(advisor ? [...view.signingSlots].sort((a,b)=>Number(ownSlot(b))-Number(ownSlot(a))) : view.signingSlots).map(slot => {
          const replay = pending?.slotId === slot.slotId;
          const saving = slot.allowedActions.includes('retrySave') || !!(replay && pending?.attemptId);
          const busy = busySlot === slot.slotId;
          const info = <>
            <div className={styles.readerHeader}>
              <strong>{roles[slot.signerRole]}</strong>
              <StatusTag tone={slot.state === 'SIGNED' ? 'ok' : 'warn'} label={slot.state ? states[slot.state] : 'Chưa có thông tin'} />
            </div>
            <p>Người được giao · {slot.assignedName ?? 'Chưa phân công'}</p>
            {!pending && !view.signingEmail && slot.allowedActions.includes('sign') && writeError !== identityWarning &&
              <p role="status">{identityWarning}</p>}
            {slot.signedBy && <p>Người ký · <strong>{slot.signedBy}</strong></p>}
            {slot.signedAt && <time dateTime={slot.signedAt}>{classDate(slot.signedAt)}</time>}
          </>;
          return <section className={styles.section} key={slot.slotId} data-primary-slot={advisor && ownSlot(slot)}>
            {!ownSlot(slot) ? <details><summary>{roles[slot.signerRole]} · {slot.state && states[slot.state]}</summary>{info}</details> : info}
            {ownSlot(slot) && advisor?.item.roundStatus!=='PUBLISHED' && (!faculty || !faculty.archived && !faculty.row.facultySignedAt) &&
              slot.state !== 'SIGNED' && (slot.allowedActions.length > 0 || replay) &&
              <div className={styles.actions}>
                <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canSubmit(slot)}
                  onClick={() => saving ? void submit(slot) : setConfirmSlot(slot)}>
                  {busy ? (saving ? 'Đang lưu…' : 'Đang ký…') : replay ? 'Đối chiếu lệnh đã gửi' : saving ? 'Thử lưu lại' : advisor && isMinutes ? 'Ký biên bản' : 'Ký bảng tổng hợp'}
                </button>
              </div>}
          </section>;
        })}
  </>;
  return <section>
    {advisor ? <AdvisorReader context={advisor} client={client} pdf={pdf} messages={messages} isMinutes={isMinutes}
      busy={!!busySlot || !!pending} sidebar={sidebar} fingerprint={fingerprint}
      current={view?.signingSlots.find(ownSlot)?.state}
      change={minutes=>switchDocument(minutes ? minutesDocumentId! : documentId)}/> :
      <FacultyReader context={faculty} client={client} onBack={onBack} pdf={pdf} messages={messages}
      isMinutes={isMinutes} busy={!!busySlot} sidebar={sidebar} fingerprint={fingerprint}
      openedMinutes={isMinutes ? !!viewedMinutes : !!signing.data?.minutesVerified}
      signed={!!view?.signingSlots.some(slot=>slot.signerRole==='khoa' && slot.state==='SIGNED')}
      change={minutes=>switchDocument(minutes ? minutesDocumentId! : documentId)}/>}
    {view && <>
      {confirmSlot && <ModalDialog title="Xác nhận ký văn bản" busy={!!busySlot} onClose={() => setConfirmSlot(undefined)} footer={<>
        <button type="button" className={kit.btn} disabled={!!busySlot} onClick={() => setConfirmSlot(undefined)}>Hủy</button>
        <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={!canSubmit(confirmSlot)} onClick={() => void submit(confirmSlot)}>Xác nhận ký</button>
      </>}>
        {advisor && <p>Lớp {advisorIdentity(advisor.item)} · {confirmSlot.assignedName}</p>}
        {faculty && <p>Lớp {progressClassLabel(faculty.row)} · {faculty.semester}</p>}
        <p>{view.title} · {roles[confirmSlot.signerRole]}</p>
        {faculty && !pending && <p>{confirmSlot.assignedName} · Sau khi ký thành công, hồ sơ sẽ tự động chuyển đến Phòng CTSV.</p>}
        {!pending && <p>Email ký số · <strong>{view.signingEmail}</strong></p>}
        <p>{pending ? 'Đối chiếu lệnh đã gửi với cùng mã yêu cầu và phiên bản PDF ban đầu.' : 'Hãy kiểm tra đúng bản PDF và vị trí được giao trước khi xác nhận.'}</p>
      </ModalDialog>}
    </>}
  </section>;
}
