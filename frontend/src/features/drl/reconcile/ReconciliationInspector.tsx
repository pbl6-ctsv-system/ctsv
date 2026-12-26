import { useState, type ReactNode } from 'react';
import { ModalDialog, NoticeBanner, SideInspector, kitStyles as kit } from '../../../shared/ui/kit';
import type { ReconciliationAction, ReconciliationDetail, ReconciliationRow } from '../api/reconciliation';
import { formatShortVnDateTime } from '../shared/format';
import { actionLabels, classLabel, documents, instructions, roles, states } from './reconciliationModel';
import styles from './ReconciliationPage.module.css';

export function Situation({ row }: { row: ReconciliationRow }) {
  return <span className={row.phase === 'SAVE' ? styles.save : styles.wait}>{states[row.phase]}</span>;
}

function waiting(detail: ReconciliationDetail) {
  if (detail.phase === 'SAVE') return 'Hiện chưa thể thử lưu bản ký. Hãy kiểm tra lại sau.';
  const cause = detail.recoveryStatus === 'SUMMARY_ONLY' ? 'CA chỉ trả về lịch sử tóm tắt.'
    : detail.recoveryStatus === 'UNAVAILABLE' ? 'Chưa thể tra cứu lịch sử ký từ CA.'
    : detail.phase === 'UPLOAD' ? 'Chưa xác minh được tài liệu tải lên.' : '';
  return cause + ' Chưa có đủ căn cứ để kết luận. Giữ nguyên lượt #' + detail.attemptId + ' và liên hệ đầu mối CA để xác minh.';
}

interface Props {
  id: string;
  detail?: ReconciliationDetail;
  busy: boolean;
  reason: string;
  onReason: (value: string) => void;
  onClose: () => void;
  onRead: () => void;
  onDecide: (action: ReconciliationAction) => void;
  children: ReactNode;
}

export function ReconciliationInspector({ id, detail, busy, reason, onReason, onClose, onRead, onDecide, children }: Props) {
  const [confirm, setConfirm] = useState(false);
  const [touched, setTouched] = useState(false);
  const action = detail?.allowedActions[0];
  const count = reason.trim().length;
  const invalid = count < 5 || count > 500;
  const title = 'Kiểm tra lượt #' + id;
  const info = detail?.context;
  const close = () => setConfirm(false);
  const facts = info && <dl className={styles.facts}>
    <dt>Đợt đánh giá</dt><dd>{info.roundCode} · {info.roundName}</dd>
    <dt>Tài liệu</dt><dd>{documents[info.documentType]}</dd>
    <dt>Vị trí ký</dt><dd>{roles[info.signingRole]}</dd>
  </dl>;
  return <SideInspector ariaLabel={title} title={title} focusKey={id} loading={!detail} onClose={onClose}
    footer={detail && <div className={styles.actions}>
      <button type="button" className={kit.btn + ' ' + kit.btnSecondary} disabled={busy} onClick={onClose}>Đóng</button>
      {action ? <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={busy || invalid}
        onClick={() => action === 'confirmNotExecuted' ? setConfirm(true) : onDecide(action)}>
        {busy ? 'Đang xử lý…' : actionLabels[action]}
      </button> : <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={busy} onClick={onRead}>Kiểm tra lại</button>}
    </div>}>
    {detail && info && <div className={styles.detail}>
      {children}
      <div><h3>{classLabel(detail)}</h3>
        <p>{[info.classCode !== info.className && info.classCode, info.facultyName || info.facultyCode].filter(Boolean).join(' · ')}</p>
      </div>
      <Situation row={detail}/>
      {facts}
      <dl className={styles.facts}>
        <dt>Bắt đầu</dt><dd>{formatShortVnDateTime(detail.startedAt)}</dd>
        <dt>Cập nhật</dt><dd>{formatShortVnDateTime(detail.updatedAt)}</dd>
      </dl>
      {detail.anomaly && <NoticeBanner tone="warn">Phát hiện sai khác. Hãy kiểm tra kỹ thông tin lượt ký.</NoticeBanner>}
      <h3 className={styles.section}>Hướng xử lý</h3>
      {action ? <>
        <p>{instructions[action]}</p>
        <label htmlFor="reconcile-reason">Lý do quyết định *</label>
        <textarea id="reconcile-reason" rows={3} value={reason} disabled={busy} maxLength={500}
          required aria-invalid={touched && invalid} aria-describedby="reason-help"
          onBlur={() => setTouched(true)} onChange={event => onReason(event.target.value)}/>
        <div id="reason-help" className={styles.help}>
          <span className={touched && invalid ? styles.danger : undefined}>Tối thiểu 5 ký tự.</span>
          <span>{count}/500</span>
          <span>Không nhập thông tin cá nhân, bí mật hoặc đường dẫn tạm.</span>
        </div>
      </> : <p role="status">{waiting(detail)}</p>}
      {confirm && action === 'confirmNotExecuted' && <ModalDialog title={'Xác nhận đóng lượt #' + id + '?'} onClose={close}
        footer={<>
          <button type="button" className={kit.btn + ' ' + kit.btnSecondary} onClick={close}>Quay lại</button>
          <button type="button" className={kit.btn + ' ' + kit.btnPrimary} disabled={busy || invalid}
            onClick={() => { close(); onDecide(action); }}>Xác nhận đóng lượt</button>
        </>}>
        <strong>{classLabel(detail)}</strong>
        {facts}
        <p>Lượt cũ sẽ đóng theo căn cứ CA đã xác minh.</p>
        <p className={styles.reason}>Lý do · {reason.trim()}</p>
      </ModalDialog>}
    </div>}
  </SideInspector>;
}
