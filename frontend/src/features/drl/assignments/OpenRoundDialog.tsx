import { ModalDialog, NoticeBanner, kitStyles as kit } from '../../../shared/ui/kit';
import type { AssignmentOverview } from '../api/assignments';
import { semesterLabel } from '../rounds/roundPresentation';
import { formatVnDateTime } from '../shared/roundTime';
import styles from './Assignments.module.css';

interface Props {
  overview: AssignmentOverview;
  busy: boolean;
  error?: string;
  onCancel: () => void;
  onConfirm: () => void;
}

export function OpenRoundDialog({ overview, busy, error, onCancel, onConfirm }: Props) {
  const { opening, ballotCount, classScopes, facultyScopes } = overview;
  if (!opening) return null;
  const { schedule } = opening;
  const span = (start: string, end: string) => `${formatVnDateTime(start)} → ${formatVnDateTime(end)}`;
  return (
    <ModalDialog title="Xác nhận mở đợt" busy={busy} onClose={onCancel}
      footer={<>
        <button type="button" className={`${kit.btn} ${kit.btnSecondary}`} disabled={busy} onClick={onCancel}>Hủy</button>
        <button type="button" className={`${kit.btn} ${kit.btnPrimary}`}
          disabled={busy || opening.expired || !overview.allowedActions.includes('open')} onClick={onConfirm}>
          {busy ? 'Đang mở đợt…' : 'Xác nhận mở đợt'}
        </button>
      </>}>
      <h3 className={styles.title}>{opening.title}</h3>
      <dl className={styles.facts}>
        <dt>Học kỳ</dt><dd>{semesterLabel(opening)}</dd>
        <dt>Biểu mẫu</dt><dd>{opening.formCode} · Phiên bản {opening.formVersion}</dd>
        <dt>Phạm vi xét</dt><dd>{ballotCount.toLocaleString('vi-VN')} SV · {classScopes.length} lớp · {facultyScopes.length} Khoa</dd>
        <dt>Sinh viên</dt><dd>{span(schedule.selfStartAt, schedule.commonSelfDeadline)}</dd>
        <dt>Cấp lớp</dt><dd>{span(schedule.classStartAt, schedule.classDeadline)}</dd>
      </dl>
      <NoticeBanner tone="warn">
        {opening.started && 'Khung sinh viên đã bắt đầu. Hạn kết thúc vẫn giữ nguyên. '}
        Sau khi mở đợt, bạn không thể loại sinh viên khỏi danh sách xét.
      </NoticeBanner>
      {error && <NoticeBanner tone="err">{error}</NoticeBanner>}
    </ModalDialog>
  );
}
