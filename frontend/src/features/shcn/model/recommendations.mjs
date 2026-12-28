export const MAX_ASSIGNED_UNITS = 10;

export const recommendationStatuses = Object.freeze({
  CHUA_PHAN_LOAI: 'Chưa phân loại',
  DA_GAN_DON_VI: 'Đã gán đơn vị',
  DA_GOP: 'Đã gộp',
});
const fold = value =>
  String(value ?? '')
    .normalize('NFD')
    .replace(/[\u0300-\u036f]/g, '')
    .replace(/[đĐ]/g, 'd')
    .toLocaleLowerCase('vi')
    .trim();
export function unitGroups(units, query = '') {
  const q = fold(query);
  return [
    { id: 'PHONG_BAN', label: 'Phòng / Ban / Trung tâm ĐHBK' },
    { id: 'KHOA', label: 'Khoa ĐHBK' },
  ].map(group => ({
    ...group,
    items: units.filter(u => u.nhom === group.id && fold(u.ma + ' ' + u.ten).includes(q)),
  }));
}

export function selectionRows(rows, selected) {
  const ids = new Set(selected);
  return rows.filter(r => ids.has(r.id));
}

export function canAssign(rows, access) {
  return (
    access?.read === true &&
    access?.canManage === true &&
    rows.length > 0 &&
    rows.every(r => r.trangThaiPhanLoai !== 'DA_GOP')
  );
}

export function canMerge(rows, access) {
  return (
    canAssign(rows, access) &&
    rows.length >= 2 &&
    new Set(rows.map(r => r.id)).size === rows.length &&
    rows.every(r => r.loaiBanGhi === 'GOC' && !r.maKienNghiTongHop)
  );
}

export function exportQuery(filters = {}) {
  return filters.maDonVi ? '?' + new URLSearchParams({ maDonVi: filters.maDonVi }) : '';
}

export function recommendationError(error) {
  if (error?.status === 401) return 'Phiên đăng nhập đã kết thúc. Đăng nhập lại để tiếp tục.';
  if (error?.status === 403) return 'Bạn không còn quyền thực hiện thao tác này. Tải lại quyền truy cập.';
  if (error?.status === 404) return 'Không tìm thấy dữ liệu trong phạm vi được xem. Tải lại danh sách.';
  if (error?.code === 'SHCN_DON_VI_XU_LY_KHONG_HOP_LE')
    return 'Đơn vị đã chọn không còn hợp lệ. Tải lại danh mục đơn vị rồi chọn lại.';
  if (error?.code === 'SHCN_EXCEL_VUOT_GIOI_HAN')
    return 'Nội dung vượt giới hạn của Excel. Lọc theo đơn vị hoặc báo CTSV kiểm tra nội dung dài.';
  if (error?.status === 409)
    return 'Kiến nghị đã thay đổi hoặc được gộp ở phiên khác. Danh sách đã được cập nhật; kiểm tra lại trước khi thao tác.';
  if (error?.status === 400 || error?.status === 413)
    return 'Kiểm tra nội dung tổng hợp và danh sách đơn vị (tối đa 10 đơn vị).';
  return 'Chưa hoàn tất thao tác. Kiểm tra dữ liệu mới nhất trước khi thử lại.';
}

export function recommendationSnapshot(rows) {
  return JSON.stringify(
    rows.map(r => [r.id, r.noiDung, r.trangThaiPhanLoai, r.dsMaDonVi, r.maKienNghiTongHop])
  );
}

export function inlineAssignmentBody(row, codes, units, access, snapshot) {
  if (!row || !canAssign([row], access))
    throw Object.assign(new Error('Bạn không còn quyền gán đơn vị cho kiến nghị này.'), { status: 403 });
  if (snapshot && snapshot !== recommendationSnapshot([row]))
    throw Object.assign(new Error('Kiến nghị đã thay đổi. Đọc lại để đối chiếu trước khi áp dụng.'), {
      status: 409,
    });
  if (
    !Array.isArray(codes) ||
    codes.length > MAX_ASSIGNED_UNITS ||
    new Set(codes).size !== codes.length ||
    codes.some(code => !units.some(unit => unit.ma === code))
  )
    throw Object.assign(new Error('Chọn tối đa 10 đơn vị hợp lệ từ danh mục.'), { status: 400 });
  return { kienNghiIds: [row.id], dsMaDonVi: [...codes] };
}
