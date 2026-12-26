import { useId } from 'react';
import { Icon } from '../../../shared/ui/Icon';
import { ModalDialog, kitStyles as kit } from '../../../shared/ui/kit';
import { tabLabels, type DirtyTabs, type OpeningIssue } from './roundWorkflow';
import styles from './OpeningIssuesDialog.module.css';

interface Props {
  issues: OpeningIssue[];
  dirty: DirtyTabs;
  onResolve: (issue: OpeningIssue) => void;
  onClose: () => void;
}

const actions: Partial<Record<OpeningIssue['tab'], string>> = {
  'danh-sach-xet': 'Chọn sinh viên',
  'phan-cong': 'Hoàn thiện',
  lich: 'Điều chỉnh lịch',
};

export function OpeningIssuesDialog({ issues, dirty, onResolve, onClose }: Props) {
  const id = useId();
  return (
    <ModalDialog title="Chưa thể mở đợt" onClose={onClose}
      footer={<button type="button" className={`${kit.btn} ${kit.btnSecondary}`} onClick={onClose}>Đóng</button>}>
      {issues.map(issue => (
        <div key={issue.tab} className={styles.issue}>
          <div id={id + issue.tab}>
            <strong>{tabLabels[issue.tab]}</strong>
            <p>{issue.message}</p>
          </div>
          <button type="button" aria-describedby={id + issue.tab} className={kit.btn} onClick={() => onResolve(issue)}>
            {dirty[issue.tab] ? 'Tiếp tục chỉnh sửa' : actions[issue.tab] ?? 'Xử lý'}
            <Icon name="arrow" size={15} />
          </button>
        </div>
      ))}
    </ModalDialog>
  );
}
