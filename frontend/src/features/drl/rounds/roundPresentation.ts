import type { RoundItem, RoundSchedule } from '../api/rounds';
import { formatVnDateTime, validateScheduleDraft, type ScheduleDraft } from '../shared/roundTime';
import type { WorkspaceTab } from './RoundsPage';

export function roundShortcut(row: RoundItem, canManage: boolean, now = Date.now()): {
  label: string; tab: WorkspaceTab; check?: boolean;
} {
  if (!canManage) return { label: 'Tra cứu', tab: 'lich' };
  if (row.status === 'PUBLISHED') return { label: 'Tra cứu', tab: 'danh-sach-xet' };
  if (row.status === 'OPEN') return { label: 'Quản lý', tab: 'danh-sach-xet' };
  if (row.scope?.studentCount === 0) return { label: 'Chọn sinh viên', tab: 'danh-sach-xet' };
  if (row.scope?.missingCount) return { label: `Phân công (${row.scope.missingCount})`, tab: 'phan-cong' };
  if (row.schedule && Date.parse(row.schedule.commonSelfDeadline) <= now) {
    return { label: 'Điều chỉnh lịch', tab: 'lich' };
  }
  return { label: 'Kiểm tra mở đợt', tab: 'phan-cong', check: true };
}

export function semesterLabel(term: Pick<RoundItem, 'semesterCode' | 'semesterName'>): string {
  const match = /^(\d{2})([12])0$/.exec(term.semesterCode ?? '');
  if (!match) return term.semesterName || term.semesterCode || '—';
  const year = 2000 + Number(match[1]);
  return `Học kỳ ${match[2] === '1' ? 'I' : 'II'} · ${year}–${year + 1}`;
}

export function formatEntry(value: string) {
  return value.replace(/^(\d\d)(\d\d)(\d{4})(\d\d)(\d\d)$/, '$1/$2/$3 $4:$5');
}

export function localInput(value: string): string {
  const match = /^(\d{1,2})\/(\d{1,2})\/(\d{4})\s+(\d{1,2}):(\d{2})(:\d{2})?$/.exec(formatEntry(value.trim()));
  if (!match || Number(match[3]) < 1000) return '';
  const [, day, month, year, hour, minute, seconds = ''] = match;
  return `${year}-${month.padStart(2, '0')}-${day.padStart(2, '0')}T${hour.padStart(2, '0')}:${minute}${seconds}`;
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
  if (!original && result.utc && Date.parse(result.utc.selfStartAt) <= now) {
    return { utc: null, errors: { 'schedule.selfStartAt': 'Chọn thời điểm sau giờ hiện tại.' } };
  }
  return result;
}
