import { mainSemester } from '../shared/semester';
import type { RoundItem, RoundSchedule } from '../api/rounds';
import { formatVnDateTime, localInput, vnInputToUtc, validateScheduleDraft, type ScheduleDraft } from '../shared/roundTime';
import type { WorkspaceTab } from './RoundsPage';

export function normalizeRoundTitle(value: string) {
  return value.trim().normalize('NFC').replace(/\s+/gu, ' ');
}

export function scopeLabel(scope: NonNullable<RoundItem['totals']>) {
  return scope.studentCount
    ? scope.studentCount.toLocaleString('vi-VN') + ' sinh viên · ' + scope.classCount + ' lớp · ' + scope.facultyCount + ' Khoa'
    : 'Chưa có sinh viên trong danh sách xét';
}

export function roundShortcut(row: RoundItem, canManage: boolean, now = Date.now(), canReadRound = false, canApprove = false): {
  label: string; tab: WorkspaceTab; check?: boolean;
} {
  if (!canManage && canReadRound && canApprove && row.status === 'DRAFT') {
    return { label: 'Xem danh sách xét', tab: 'danh-sach-xet' };
  }
  if (!canManage) return row.status === 'OPEN' ? { label: 'Xem tiến độ', tab: 'cong-bo' } : { label: 'Xem thông tin', tab: 'lich' };
  if (row.status === 'PUBLISHED') return { label: 'Tra cứu', tab: 'danh-sach-xet' };
  if (row.status === 'OPEN') return { label: 'Vào quản lý', tab: canReadRound ? 'cong-bo' : 'danh-sach-xet' };
  if (row.schedule && Date.parse(row.schedule.commonSelfDeadline) <= now) {
    return { label: 'Điều chỉnh lịch', tab: 'lich' };
  }
  if (row.scope?.studentCount === 0) return { label: 'Chọn sinh viên', tab: 'danh-sach-xet' };
  if (row.scope?.missingCount) return { label: 'Hoàn thiện phân công', tab: 'phan-cong' };
  return { label: 'Kiểm tra mở đợt', tab: 'phan-cong', check: true };
}

export function suggestRoundTitle(code?: string): string {
  const semester = mainSemester(code);
  return semester ? `Đánh giá rèn luyện học kỳ ${semester.half} năm học ${semester.years}` : '';
}

export function displaySchedule(original?: RoundSchedule): ScheduleDraft {
  return {
    selfStartAt: formatVnDateTime(original?.selfStartAt, ''),
    commonSelfDeadline: formatVnDateTime(original?.commonSelfDeadline, ''),
    classStartAt: formatVnDateTime(original?.classStartAt, ''),
    classDeadline: formatVnDateTime(original?.classDeadline, ''),
  };
}

export function checkSchedule(fields: ScheduleDraft, original?: RoundSchedule, now = Date.now()) {
  const result = validateScheduleDraft({
    selfStartAt: localInput(fields.selfStartAt),
    commonSelfDeadline: localInput(fields.commonSelfDeadline),
    classStartAt: localInput(fields.classStartAt),
    classDeadline: localInput(fields.classDeadline),
  }, original);
  const start = vnInputToUtc(localInput(fields.selfStartAt));
  if (!original && start && Date.parse(start) <= now) {
    return { utc: null, errors: { ...result.errors, 'schedule.selfStartAt': 'Chọn thời điểm sau giờ hiện tại.' } };
  }
  return result;
}
