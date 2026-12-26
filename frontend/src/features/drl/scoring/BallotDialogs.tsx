import { ModalDialog, kitStyles as kit } from '../../../shared/ui/kit';
import type { PinnedForm } from '../api/personal';
import type { Scores } from './scoreModel';
import styles from './Ballot.module.css';

export function ScoreConflict({ form, scores, baseline, restore }: {
  form: PinnedForm; scores: Scores; baseline: Scores; restore: () => void;
}) {
  return <details className={styles.message}>
    <summary>Bản lưu đã thay đổi ở phiên khác. Đối chiếu với phần đang nhập</summary>
    <dl>
      {form.groups.flatMap(group => group.criteria.filter(row => row.kind === 'SCORING' && scores[row.criterionId] !== baseline[row.criterionId])
        .map(row => <div key={row.criterionId}>
          <dt>{row.content}</dt>
          <dd>Đang nhập {scores[row.criterionId] || '—'} · Đã lưu {baseline[row.criterionId] || '—'}</dd>
        </div>))}
    </dl>
    <button
      type="button"
      className={`${kit.btn} ${kit.btnSecondary}`}
      onClick={restore}>Dùng bản đã lưu</button>
  </details>;
}

export function LeaveBallot({ onClose, onLeave }: { onClose: () => void; onLeave: () => void }) {
  return <ModalDialog
    title="Rời phiếu?"
    onClose={onClose}
    footer={<>
      <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={onClose}>Tiếp tục chỉnh sửa</button>
      <button type="button" className={`${kit.btn} ${kit.btnPrimary}`} onClick={() => {
        onClose();
        onLeave();
      }}>Bỏ thay đổi và rời</button>
    </>}>
    <p>Các thay đổi chưa lưu sẽ bị bỏ.</p>
  </ModalDialog>;
}
