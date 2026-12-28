import type { Recommendation } from '../../types/recommendations';
import { Button, Modal } from '../../ui';
import { RecommendationDialogError } from './RecommendationDialogError';
export function UnmergeRecommendationDialog({
  row,
  busy,
  error,
  valid,
  onClose,
  onSave,
}: {
  row: Recommendation;
  busy: boolean;
  error: string;
  valid: boolean;
  onClose: () => void;
  onSave: () => void;
}) {
  return (
    <Modal
      open
      title="Tách gộp kiến nghị"
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            Đóng
          </Button>
          <Button variant="danger" loading={busy} disabled={!valid} onClick={onSave}>
            Xác nhận tách gộp
          </Button>
        </>
      }
    >
      <RecommendationDialogError error={error} />
      <p>
        {row.nguon.length} kiến nghị gốc sẽ trở về trạng thái Chưa phân loại. Nội dung gốc được giữ nguyên;
        bản tổng hợp và đơn vị đã gán trên bản tổng hợp sẽ được gỡ.
      </p>
    </Modal>
  );
}
