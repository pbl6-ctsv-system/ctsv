import { useState } from 'react';
import { noticeReason } from '../../model/round-notice.mjs';
import { Modal, Button, Textarea, Banner } from '../../ui';
export function ReturnNoticeDialog({
  busy,
  error,
  stale,
  onClose,
  onConfirm,
}: {
  busy: boolean;
  error: string;
  stale: boolean;
  onClose: () => void;
  onConfirm: (reason: string) => void;
}) {
  const [reason, setReason] = useState(''),
    [validation, setValidation] = useState('');
  function confirm() {
    try {
      const text = noticeReason(reason);
      setValidation('');
      onConfirm(text);
    } catch (e) {
      setValidation((e as Error).message);
    }
  }
  return (
    <Modal
      open
      title="Trả lại Thông báo cho Chuyên viên"
      onClose={onClose}
      busy={busy}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            Đóng
          </Button>
          <Button
            variant="danger"
            disabled={busy || stale || !reason.trim()}
            loading={busy}
            onClick={confirm}
          >
            Xác nhận trả lại
          </Button>
        </>
      }
    >
      <p>Chuyên viên nhận lý do để chỉnh sửa và trình phiên bản mới.</p>
      <Textarea
        label="Lý do trả lại"
        value={reason}
        onChange={e => {
          setReason(e.target.value);
          setValidation('');
        }}
        required
        maxLength={4000}
        disabled={busy || stale}
        error={validation}
        hint={`${reason.length}/4000 ký tự`}
      />
      {(error || stale) && (
        <Banner tone="danger" title="Chưa trả lại thông báo">
          {error || 'Hồ sơ đã thay đổi. Đóng hộp thoại và kiểm tra lại dữ liệu mới.'}
        </Banner>
      )}
    </Modal>
  );
}
