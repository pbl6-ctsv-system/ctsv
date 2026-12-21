import sourceForm from './form.json';

export const form = sourceForm;
export const criteria = form.groups.flatMap(group => group.criteria);
export type Scores = Record<string, string>;
export type ScoreError = { criterionId?: string; groupId?: string; message: string };
export const EMPTY_SCORES: Scores = Object.fromEntries(criteria.map(row => [row.id, '']));

export function parseScore(raw: string, max: number): { tenths: number; error?: string } {
  const source = raw.replace(',', '.');
  if (!/^[0-9]+(?:\.[0-9]{1,2})?$/.test(source)) {
    return { tenths: 0, error: 'Nhập số không âm, tối đa 2 chữ số sau dấu phẩy.' };
  }
  const [whole, fraction = ''] = source.split('.');
  const hundredths = Number(whole) * 100 + Number(fraction.padEnd(2, '0'));
  const tenths = Math.floor((hundredths + 5) / 10);
  if (!Number.isSafeInteger(hundredths) || hundredths > Math.round(max * 100) || tenths * 10 > Math.round(max * 100)) {
    return { tenths, error: `Điểm phải từ 0 đến ${formatScore(max)} và không vượt trần sau làm tròn.` };
  }
  return { tenths };
}

export function validateScores(scores: Scores, template = form) {
  const errors: ScoreError[] = [];
  const groups: Record<string, { tenths: number; count: number; valid: boolean }> = {};
  let total = 0;
  for (const group of template.groups) {
    let sum = 0, count = 0;
    let valid = true;
    for (const row of group.criteria) {
      const raw = scores[row.id] ?? '';
      if (!raw) continue;
      count++;
      const parsed = parseScore(raw, row.max);
      if (parsed.error) {
        errors.push({ criterionId: row.id, groupId: group.id, message: parsed.error });
        valid = false;
      } else sum += parsed.tenths;
    }
    if (valid && sum * 10 > Math.round(group.max * 100)) {
      errors.push({ groupId: group.id, message: `Tổng nhóm ${group.roman} vượt ${formatScore(group.max)} điểm.` });
      valid = false;
    }
    groups[group.id] = { tenths: sum, count, valid };
    total += sum;
  }
  if (!errors.length && total * 10 > Math.round(template.max * 100)) errors.push({ message: 'Tổng điểm vượt trần toàn phiếu.' });
  return { errors, groups, total: total / 10, valid: errors.length === 0 };
}

export function normalizeScores(scores: Scores, fillEmpty: boolean): Scores {
  return Object.fromEntries(criteria.map(row => {
    const raw = scores[row.id] ?? '';
    return [row.id, raw ? (parseScore(raw, row.max).tenths / 10).toFixed(1) : fillEmpty ? '0.0' : ''];
  }));
}

export function formatScore(value: number) {
  return value.toFixed(1).replace('.', ',');
}

// Synthetic scores only. Wording and limits come from the frozen project CSV.
export function exampleScores(ratio = 0.7): Scores {
  const scores: Scores = { ...EMPTY_SCORES };
  for (const group of form.groups) {
    let remaining = group.max * 10;
    for (const row of group.criteria) {
      const tenths = group.roman === 'V' ? 0 : Math.min(remaining, Math.floor(row.max * ratio) * 10);
      scores[row.id] = (tenths / 10).toFixed(1);
      remaining -= tenths;
    }
  }
  return scores;
}

export type Student = {
  id: string; code: string; name: string; confirmed: boolean; saved: boolean;
  expired: boolean; selfScores: Scores; classScores: Scores;
  lockedTotal?: number; source?: 'LT_CHAM' | 'KHONG_TU_DANH_GIA';
};

export function initialStudents(): Student[] {
  return [
    { id: 'sv001', code: '00010001', name: 'Nguyễn Minh An', confirmed: false, saved: false, expired: false },
    { id: 'sv002', code: '00010002', name: 'Trần Hoàng Bảo Ngọc', confirmed: true, saved: false, expired: false },
    { id: 'sv003', code: '00010003', name: 'Lê Nguyễn Phương Thảo', confirmed: true, saved: true, expired: false },
    { id: 'sv004', code: '00010004', name: 'Phạm Quốc Huy', confirmed: true, saved: true, expired: false },
    { id: 'sv005', code: '00010005', name: 'Võ Thị Thanh Trúc', confirmed: false, saved: false, expired: true },
    { id: 'sv006', code: '00010006', name: 'Đặng Gia Khánh', confirmed: false, saved: false, expired: true },
  ].map((student, index) => ({ ...student,
    selfScores: student.confirmed ? (index === 3 ? normalizeScores(EMPTY_SCORES, true) : exampleScores()) : { ...EMPTY_SCORES },
    classScores: student.saved ? (index === 3 ? normalizeScores(EMPTY_SCORES, true) : exampleScores(0.85)) : { ...EMPTY_SCORES },
  }));
}

export const scenarios = [
  ['ready', 'Mặc định'], ['not-saved', 'SV · Chưa lưu'], ['blank-saved', 'SV · Nháp đã lưu toàn ô trống'],
  ['before', 'Chưa đến khung chấm'], ['expired', 'Đã hết hạn nhập điểm'], ['extended', 'SV · Có hạn bổ sung'],
  ['confirmed', 'SV · Đã xác nhận'], ['class-scored', 'SV · Điểm lớp đã lưu'], ['deadline-change', 'Đang nhập → Hết hạn / Gia hạn / Thu hồi'],
  ['readonly', 'Chỉ có quyền đọc'], ['locked', 'Lớp đã chốt'],
  ['published', 'Đợt đã công bố'], ['class-ready', 'Lớp · Đủ điều kiện chốt'],
  ['loading', 'Đang tải'], ['empty', 'Không có dữ liệu'], ['error', 'Lỗi tải dữ liệu'],
  ['forbidden', 'Không có quyền đọc'], ['revoked', 'Quyền bị thu hồi'],
  ['write-error', 'Lỗi khi lưu — giữ nội dung'], ['reload-error', 'Đã ghi — lỗi đọc lại'],
  ['timeout', 'Mất phản hồi khi ghi'],
] as const;
export type Scenario = typeof scenarios[number][0];

export type Screen = 'self-list' | 'self-ballot' | 'class-list' | 'class-overview' | 'class-ballot' | 'reference';
export const screenNames: Record<Screen, string> = {
  'self-list': 'Danh sách phiếu cá nhân', 'self-ballot': 'Phiếu tự đánh giá',
  'class-list': 'Danh sách lớp được giao', 'class-overview': 'Tổng quan lớp–đợt',
  'class-ballot': 'Phiếu chấm điểm lớp', reference: 'Bản đối chiếu thiết kế',
};
