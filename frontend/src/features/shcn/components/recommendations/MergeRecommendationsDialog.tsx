import type { ProcessingUnit, Recommendation } from '../../types/recommendations';
import { Button, Modal, Textarea } from '../../ui';
import { UnitMultiSelect } from './UnitMultiSelect';
import { RecommendationDialogError } from './RecommendationDialogError';
import styles from '../../pages/Recommendations.module.css';
export function MergeRecommendationsDialog({
  rows,
  units,
  value,
  text,
  onChange,
  onText,
  busy,
  error,
  valid,
  onClose,
  onSave,
  edit = false,
}: {
  rows: Recommendation[];
  units: ProcessingUnit[];
  value: string[];
  text: string;
  onChange: (codes: string[]) => void;
  onText: (text: string) => void;
  busy: boolean;
  error: string;
  valid: boolean;
  onClose: () => void;
  onSave: () => void;
  edit?: boolean;
}) {
  return (
    <Modal
      open
      size="lg"
      title={edit ? 'Sửa nội dung tổng hợp' : 'Gộp kiến nghị trùng ý'}
      busy={busy}
      onClose={onClose}
      footer={
        <>
          <Button disabled={busy} onClick={onClose}>
            Đóng
          </Button>
          <Button variant="primary" loading={busy} disabled={!valid || !text.trim()} onClick={onSave}>
            {edit ? 'Lưu nội dung tổng hợp' : 'Gộp kiến nghị'}
          </Button>
        </>
      }
    >
      <RecommendationDialogError error={error} />
      <div className={styles.sources}>
        {rows
          .flatMap(r => r.nguon)
          .map(s => (
            <blockquote key={s.kienNghiId}>
              <strong>
                {s.tenKhoa} / {s.tenLop ?? s.maLop}
              </strong>
              <p className={styles.prose}>{s.noiDung}</p>
            </blockquote>
          ))}
      </div>
      <Textarea
        label="Nội dung tổng hợp"
        value={text}
        required
        disabled={busy || !valid}
        onChange={e => onText(e.target.value)}
      />
      {!edit && <UnitMultiSelect units={units} value={value} onChange={onChange} disabled={busy || !valid} />}
      <p>Nội dung kiến nghị gốc được giữ nguyên để đối chiếu.</p>
    </Modal>
  );
}
