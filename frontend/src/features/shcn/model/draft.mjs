export const statusLabels = {
  NHAP: 'Nháp',
  DA_GUI_CHUYEN_VIEN: 'Đã gửi chuyên viên',
  DA_THAY_THE: 'Đã thay thế',
};
export const statusTones = { NHAP: 'neutral', DA_GUI_CHUYEN_VIEN: 'success', DA_THAY_THE: 'history' };
export const inheritedStatuses = new Set(['DA_GUI_CHUYEN_VIEN', 'DA_THAY_THE']);
export const yearOptions = years =>
  [...new Set(years.filter(v => typeof v === 'string' && v.length > 0 && v.trim() === v))].sort((a, b) =>
    a < b ? 1 : a > b ? -1 : 0
  );
export function createBody(maKhoa, namHoc, maDanhSachTruoc, reason, years) {
  if (!years.includes(namHoc)) throw new Error('Chọn năm học có trong danh sách của hệ thống.');
  if (reason.length > 4000) throw new Error('Lý do tối đa 4000 ký tự.');
  return { maKhoa, namHoc, maDanhSachTruoc, lyDoDieuChinh: reason || null };
}

export function saveBody(draft) {
  if (draft.cacPhanCong.length > 2000) throw new Error('Danh sách vượt giới hạn 2000 phân công.');
  const seen = new Set();
  const rows = draft.cacPhanCong.map(row => {
    if (!row.maLop || !row.maGiaoVien || seen.has(row.maLop))
      throw new Error('Mỗi lớp cần đúng một GVCN; không được trùng lớp.');
    seen.add(row.maLop);
    if ((row.ghiChu?.length ?? 0) > 4000) throw new Error('Ghi chú tối đa 4000 ký tự.');
    return { maLop: row.maLop, maGiaoVien: row.maGiaoVien, ghiChu: row.ghiChu || null };
  });
  if ((draft.lyDoDieuChinh?.length ?? 0) > 4000) throw new Error('Lý do tối đa 4000 ký tự.');
  return { expectedVersion: draft.version, lyDoDieuChinh: draft.lyDoDieuChinh || null, cacPhanCong: rows };
}
// These two date helpers remain used by the separate SHCN round editor.
export function vietnamInput(iso) {
  return iso ? new Date(Date.parse(iso) + 7 * 3600000).toISOString().slice(0, 19) : '';
}

export function instant(input) {
  return input ? (input.length === 16 ? input + ':00' : input) + '+07:00' : null;
}

export function matchingContent(a, b) {
  const normalize = d => ({
    reason: d.lyDoDieuChinh || null,
    rows: d.cacPhanCong
      .map(r => [r.maLop, r.maGiaoVien, r.ghiChu || null])
      .sort((x, y) => (x[0] < y[0] ? -1 : x[0] > y[0] ? 1 : 0)),
  });
  return JSON.stringify(normalize(a)) === JSON.stringify(normalize(b));
}

export const listActionLabel = (row, faculty) =>
  row?.trangThai === 'NHAP' && faculty?.duocLapNhap ? 'Chỉnh sửa' : 'Xem chi tiết';
export function activeClassSnapshot(base) {
  const rows = (base.cacPhanCong ?? []).map(r => r.lopHienTai).filter(r => r?.coTheChon);
  return [...new Map([...rows, ...(base.lopChuaPhanCong ?? [])].map(c => [c.maLop, c])).values()];
}

export function submitReadiness(draft, base, faculty, dirty) {
  const active = activeClassSnapshot(base);
  const known = new Set(active.map(c => c.maLop));
  const selected = new Set(draft.cacPhanCong.map(r => r.maLop));
  const requiredCount = active.length;
  const missingCodes = [...known].filter(code => !selected.has(code));
  const hasValidReferences = row =>
    known.has(row.maLop) && row.lopHienTai?.coTheChon && row.giangVienHienTai?.coTheChon;
  const assignedCount = draft.cacPhanCong.filter(hasValidReferences).length;
  const hasInvalidReference = draft.cacPhanCong.some(row => !hasValidReferences(row));
  let blockingReason = '';
  if (draft.trangThai !== 'NHAP')
    blockingReason = 'Danh sách đã khóa, chỉ có thể xem hoặc kế thừa sang bản nháp mới.';
  else if (!faculty?.duocGuiChuyenVien)
    blockingReason = 'Tài khoản chưa được cấp quyền gửi chuyên viên tại Khoa này.';
  else if (dirty) blockingReason = 'Có thay đổi chưa lưu. Hãy bấm "Lưu nháp" trước khi chốt gửi.';
  else if (requiredCount === 0)
    blockingReason = 'Chưa có lớp có sinh viên đủ điều kiện SHCN trong năm học này.';
  else if (hasInvalidReference || selected.size !== draft.cacPhanCong.length)
    blockingReason = 'Còn lớp hoặc giảng viên không hợp lệ. Hãy kiểm tra và lưu lại.';
  else if (missingCodes.length || assignedCount !== requiredCount)
    blockingReason = `Đã phân công ${assignedCount} / ${requiredCount} lớp — cần bổ sung các lớp còn thiếu.`;
  return {
    ready: !blockingReason,
    assignedCount,
    requiredCount,
    missingCount: Math.max(missingCodes.length, requiredCount - assignedCount),
    missingCodes,
    hasInvalidReference,
    blockingReason,
  };
}
