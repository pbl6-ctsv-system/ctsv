import type { TaggedAssignmentOverview } from '../api/assignments';
import type { RosterReceipt } from '../api/roster';
import type { RoundStatus } from '../api/rounds';
import type { WorkspaceTab } from './RoundsPage';

export interface OpeningIssue { tab: WorkspaceTab; message: string }
export type DirtyTabs = Record<WorkspaceTab, boolean>;

export function openingIssues(dirty: DirtyTabs, studentCount: number, expired: boolean, missing: number): OpeningIssue[] {
  const issues: OpeningIssue[] = [];
  if (dirty.lich || expired) {
    issues.push({ tab: 'lich', message: dirty.lich ? 'Thông tin và lịch có thay đổi chưa lưu.'
      : 'Đã hết thời gian tự đánh giá. Hãy điều chỉnh lịch trước khi mở đợt.' });
  }
  if (dirty['danh-sach-xet'] || !studentCount) {
    issues.push({ tab: 'danh-sach-xet', message: dirty['danh-sach-xet']
      ? 'Danh sách xét có thay đổi chưa lưu.' : 'Chưa chọn sinh viên cho đợt này.' });
  }
  if (dirty['phan-cong'] || missing) {
    issues.push({ tab: 'phan-cong', message: dirty['phan-cong']
      ? 'Phân công đang chỉnh sửa chưa lưu.' : `Còn ${missing} vị trí cần phân công hợp lệ.` });
  }
  return issues;
}
export function canConfirmOpening(data: TaggedAssignmentOverview): boolean {
  const { detail, etag } = data;
  return Boolean(etag && detail.status === 'DRAFT' && detail.opening && !detail.opening.expired
    && detail.ballotCount > 0 && detail.allowedActions.includes('open'));
}
export function afterRosterSave(status: RoundStatus, receipt: RosterReceipt): WorkspaceTab {
  return status === 'DRAFT' && receipt.firstSave && receipt.addedCount > 0 ? 'phan-cong' : 'danh-sach-xet';
}
