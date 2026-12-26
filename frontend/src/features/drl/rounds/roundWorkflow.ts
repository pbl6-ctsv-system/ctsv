import type { TaggedAssignmentOverview } from '../api/assignments';
import type { RosterReceipt } from '../api/roster';
import type { RoundStatus } from '../api/rounds';
import type { WorkspaceTab } from './RoundsPage';

export const tabLabels: Record<WorkspaceTab, string> = {
  'cong-bo': 'Tiến độ', 'danh-sach-xet': 'Danh sách xét', 'phan-cong': 'Phân công',
  'ban-giao': 'Hồ sơ lớp', 'dieu-chinh': 'Điều chỉnh điểm', lich: 'Thiết lập',
};

interface TabPermissions {
  canManage?: boolean;
  canReview?: boolean;
  canAdjust?: boolean;
  canReadRound?: boolean;
  canApprove?: boolean;
}

export function canViewAssignments(rights: TabPermissions) {
  return !!(rights.canManage || (rights.canReadRound && rights.canApprove));
}

export function workspaceLabels(status: RoundStatus, rights: TabPermissions): Record<WorkspaceTab, string> {
  if (status === 'PUBLISHED') return { ...tabLabels, lich: 'Thông tin đợt', 'dieu-chinh': 'Kết quả đợt' };
  return {
    ...tabLabels,
    lich: rights.canManage || !rights.canReadRound ? 'Thiết lập' : 'Thông tin đợt',
    'cong-bo': rights.canReadRound ? 'Tiến độ' : 'Điều kiện công bố',
    'dieu-chinh': rights.canAdjust ? 'Điều chỉnh điểm' : 'Rà soát điểm',
  };
}

export function workspaceTabs(status: RoundStatus, rights: TabPermissions): WorkspaceTab[] {
  const tabs: WorkspaceTab[] = [];
  const saved = canViewAssignments(rights);
  const showInfo = !rights.canApprove || rights.canManage;
  const showRecords = rights.canReview || rights.canApprove;
  const showScores = rights.canAdjust || rights.canApprove;
  if (status === 'PUBLISHED') {
    if (showScores) tabs.push('dieu-chinh');
    else if (saved) tabs.push('danh-sach-xet');
    if (showRecords) tabs.push('ban-giao');
    if (saved) tabs.push('phan-cong');
    if (rights.canReadRound && !showRecords) tabs.push('cong-bo');
    if (showInfo) tabs.push('lich');
    return tabs;
  }
  if (saved) tabs.push('danh-sach-xet', 'phan-cong');
  if (status !== 'DRAFT') {
    if (showRecords) tabs.push('ban-giao');
    if (showScores) tabs.push('dieu-chinh');
    if (rights.canReadRound || rights.canApprove) tabs.unshift('cong-bo');
  }
  if (showInfo) tabs.push('lich');
  return tabs;
}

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
