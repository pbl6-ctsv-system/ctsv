export const scheduleModes = Object.freeze({
  TAT_CA: 'Tất cả',
  DANG_PHU_TRACH: 'Đang phụ trách',
  LICH_SU_DA_PHU_TRACH: 'Lịch sử đã phụ trách',
  HO_SO_BAN_GIAO: 'Hồ sơ bàn giao',
});
export function handoverLabel(row) {
  if (row.loaiHienThiGvcn === 'LICH_SU_DA_PHU_TRACH') return 'Lịch sử đã phụ trách (chỉ đọc)';
  if (row.loaiHienThiGvcn === 'HO_SO_BAN_GIAO')
    return 'Hồ sơ bàn giao (chỉ đọc) · GVCN đợt này: ' + row.tenGiaoVien;
  return row.loaiHienThiGvcn === 'DANG_PHU_TRACH' ? 'Đang phụ trách' : '';
}

export function minutesHref(row, permissions) {
  return permissions?.bienBanLop === true &&
    row.trangThaiDot === 'DA_PHAT_HANH' &&
    (row.laLopTruong === true || (permissions.vaiTro === 'GVCN' && !!row.loaiHienThiGvcn))
    ? '/shcn/bien-ban-lop?lichHop=' + encodeURIComponent(row.lichHopId)
    : null;
}

export function scheduleLocation(row) {
  return row.hinhThuc === 'ONLINE' ? 'Trực tuyến / Ms Teams' : row.phongHienThi || row.maPhong || '—';
}
