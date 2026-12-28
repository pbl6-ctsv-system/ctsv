import { useEffect, useId, useRef, useState } from 'react';
import type { FormEvent } from 'react';
import type { ConsolidatedDetail } from '../../types/consolidated-assignments';
import { deputyActions, deputyBody } from '../../model/consolidated-assignments.mjs';
import { formatTime } from '../Controls';
import { Banner, Button, Card, Modal, ReasonField, Textarea } from '../../ui';
import styles from '../../pages/ConsolidatedAssignments.module.css';

type ReviewKind = 'confirm' | 'return';
type ReviewBody = { expectedVersion: string; ghiChu?: string | null; lyDoTraLai?: string };
type DialogState = { kind: ReviewKind; detail: ConsolidatedDetail };
type Feedback = { busy: boolean; blocked: boolean; error: string; errorCode?: string; fields: string[] };
type Props = Feedback & {
  detail: ConsolidatedDetail;
  onReview: (kind: ReviewKind, body: ReviewBody) => Promise<boolean>;
  onReadLatest: () => void;
  onDialogChange: (open: boolean) => void;
};

function ReviewScope({ detail }: { detail: ConsolidatedDetail }) {
  return (
    <dl className={styles.pinned}>
      <div>
        <dt>Năm học</dt>
        <dd>{detail.namHoc}</dd>
      </div>
      <div>
        <dt>Phiên bản</dt>
        <dd>{detail.phienBan}</dd>
      </div>
      <div>
        <dt>Số Khoa</dt>
        <dd>
          {detail.soKhoaDaGom}/{detail.tongSoKhoaCoLop}
        </dd>
      </div>
      <div>
        <dt>Số lớp</dt>
        <dd>
          {detail.soLopDaPhanCong}/{detail.tongSoLopToanTruong}
        </dd>
      </div>
      <div>
        <dt>Người trình</dt>
        <dd>{detail.maNguoiTongHop || 'Chưa có thông tin'}</dd>
      </div>
      <div>
        <dt>Thời điểm Chuyên viên gửi</dt>
        <dd>{formatTime(detail.ngayCapNhat)}</dd>
      </div>
    </dl>
  );
}

// Presentational dialog is also used by Node/SSR tests; no simulated browser or HTTP claim.
export function DeputyApprovalDialog({
  dialog,
  current,
  content,
  onContent,
  busy,
  blocked,
  error,
  errorCode,
  fields,
  validation,
  onClose,
  onSubmit,
  onReadLatest,
}: {
  dialog: DialogState;
  current: ConsolidatedDetail;
  content: string;
  onContent: (value: string) => void;
  validation: string;
  onClose: () => void;
  onSubmit: (event: FormEvent) => void;
  onReadLatest: () => void;
} & Feedback) {
  const formId = useId(),
    returning = dialog.kind === 'return';
  const stale =
    dialog.detail.id !== current.id ||
    dialog.detail.version !== current.version ||
    dialog.detail.tepGoc?.id !== current.tepGoc?.id;
  const actions = deputyActions(current, { busy, blocked: blocked || stale });
  const inputError =
    validation ||
    (fields.includes(returning ? 'lyDoTraLai' : 'ghiChu')
      ? 'Nội dung chưa hợp lệ. Hãy kiểm tra lại trước khi gửi.'
      : '');
  const allowed = returning ? actions.return : actions.confirm;
  const submitDisabled = !allowed || content.length > 4000 || (returning && !content.trim());
  return (
    <Modal
      open
      title={returning ? 'Trả lại Chuyên viên' : 'Xác nhận trình BGH ký'}
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            Hủy
          </Button>
          {blocked || stale ? (
            <Button disabled={busy} onClick={onReadLatest}>
              Đọc lại dữ liệu mới nhất
            </Button>
          ) : (
            <Button
              type="submit"
              form={formId}
              variant={returning ? 'danger' : 'primary'}
              icon={returning ? 'undo-2' : 'circle-check'}
              loading={busy}
              disabled={submitDisabled}
            >
              {returning ? 'Trả lại Chuyên viên' : 'Xác nhận trình BGH ký'}
            </Button>
          )}
        </>
      }
    >
      <ReviewScope detail={dialog.detail} />
      <p>
        {returning
          ? 'Nêu rõ nội dung cần Chuyên viên kiểm tra. Bản này sẽ được giữ làm lịch sử; Chuyên viên lập phiên bản mới để trình lại.'
          : 'Xác nhận nội dung phân công và chuyển bản PDF đang xem cho Ban Giám hiệu ký số.'}
      </p>
      {stale && (
        <Banner tone="warning" title="Bản tổng hợp đã thay đổi">
          Đọc lại dữ liệu mới nhất, kiểm tra PDF rồi mở lại thao tác.
        </Banner>
      )}
      {error && (
        <Banner
          tone={errorCode === 'SIGNING_CONFIGURATION_REQUIRED' ? 'danger' : blocked ? 'warning' : 'danger'}
          title={
            errorCode === 'SIGNING_CONFIGURATION_REQUIRED'
              ? 'Chưa cấu hình dịch vụ ký số'
              : 'Chưa hoàn tất thao tác'
          }
        >
          {error}
        </Banner>
      )}
      <form id={formId} onSubmit={onSubmit} className={styles.stack}>
        {returning ? (
          <ReasonField
            label="Lý do trả lại Chuyên viên"
            required
            value={content}
            onChange={onContent}
            disabled={busy || blocked || stale}
            error={inputError}
          />
        ) : (
          <Textarea
            label="Ghi chú xác nhận"
            value={content}
            maxLength={4000}
            disabled={busy || blocked || stale}
            onChange={e => onContent(e.target.value)}
            hint={`${content.length}/4000 ký tự · Không bắt buộc`}
            error={inputError}
          />
        )}
      </form>
    </Modal>
  );
}

export function DeputyApprovalActions({
  detail,
  busy,
  blocked,
  error,
  errorCode,
  fields,
  onReview,
  onReadLatest,
  onDialogChange,
}: Props) {
  const [dialog, setDialog] = useState<DialogState | null>(null),
    [note, setNote] = useState(''),
    [reason, setReason] = useState(''),
    [validation, setValidation] = useState(''),
    [submitting, setSubmitting] = useState(false);
  const writing = useRef(false),
    mounted = useRef(true);
  const actions = deputyActions(detail, { busy: busy || submitting, blocked });
  useEffect(() => {
    mounted.current = true;
    return () => {
      mounted.current = false;
      onDialogChange(false);
    };
  }, [onDialogChange]);
  useEffect(() => {
    onDialogChange(!!dialog);
  }, [dialog, onDialogChange]);
  function open(kind: ReviewKind) {
    if (writing.current || !(kind === 'confirm' ? actions.confirm : actions.return)) return;
    setValidation('');
    onDialogChange(true);
    setDialog({ kind, detail });
  }
  function close() {
    if (writing.current || busy) return;
    setDialog(null);
    setValidation('');
    onDialogChange(false);
  }
  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!dialog || writing.current || busy || blocked) return;
    if (
      dialog.detail.version !== detail.version ||
      dialog.detail.id !== detail.id ||
      dialog.detail.tepGoc?.id !== detail.tepGoc?.id
    ) {
      setValidation('Bản tổng hợp đã thay đổi. Hãy đọc lại dữ liệu mới nhất.');
      return;
    }
    let body: ReviewBody;
    try {
      body = deputyBody(detail, dialog.kind, dialog.kind === 'return' ? reason : note);
    } catch (e) {
      setValidation((e as Error).message);
      return;
    }
    writing.current = true;
    setSubmitting(true);
    setValidation('');
    try {
      if (await onReview(dialog.kind, body)) {
        if (mounted.current) {
          setDialog(null);
          setReason('');
          setNote('');
          onDialogChange(false);
        }
      }
    } catch {
      if (mounted.current)
        setValidation(
          'Chưa xác nhận được kết quả. Hãy đóng hộp thoại và đọc lại dữ liệu trước khi tiếp tục.'
        );
    } finally {
      writing.current = false;
      if (mounted.current) setSubmitting(false);
    }
  }
  if (!actions.visible) return null;
  return (
    <>
      <Card
        title="Phó phòng xác nhận"
        description="Kiểm tra PDF và phạm vi phân công trước khi chuyển Ban Giám hiệu ký số."
      >
        <ReviewScope detail={detail} />
        <div className={`${styles.padded} ${styles.stack}`}>
          {!detail.tepGoc?.ready && (
            <Banner tone="warning" title="Tài liệu PDF chưa sẵn sàng">
              Hãy đọc lại dữ liệu để kiểm tra tệp trước khi xác nhận trình BGH.
            </Banner>
          )}
          {blocked && !dialog && (
            <Banner
              tone="warning"
              title="Cần đọc lại dữ liệu"
              action={
                <Button disabled={busy} onClick={onReadLatest}>
                  Đọc lại dữ liệu mới nhất
                </Button>
              }
            >
              {error || 'Trạng thái hoặc quyền có thể đã thay đổi.'}
            </Banner>
          )}
          {detail.canConfirm && (
            <Button
              variant="primary"
              icon="circle-check"
              disabled={!actions.confirm}
              onClick={() => open('confirm')}
            >
              Xác nhận trình BGH ký
            </Button>
          )}
          {detail.canReturn && (
            <Button variant="danger" icon="undo-2" disabled={!actions.return} onClick={() => open('return')}>
              Trả lại Chuyên viên
            </Button>
          )}
        </div>
      </Card>
      {dialog && (
        <DeputyApprovalDialog
          dialog={dialog}
          current={detail}
          content={dialog.kind === 'return' ? reason : note}
          onContent={value => {
            setValidation('');
            if (dialog.kind === 'return') setReason(value);
            else setNote(value);
          }}
          busy={busy || submitting}
          blocked={blocked}
          error={error}
          errorCode={errorCode}
          fields={fields}
          validation={validation}
          onClose={close}
          onSubmit={event => void submit(event)}
          onReadLatest={() => {
            close();
            onReadLatest();
          }}
        />
      )}
    </>
  );
}
