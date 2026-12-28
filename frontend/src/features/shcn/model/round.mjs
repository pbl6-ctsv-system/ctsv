export const roundStates = {
  NHAP: 'Nháp',
  CHO_PHO_PHONG_DUYET_KY: 'Chờ Phó phòng duyệt ký',
  BI_TRA_LAI: 'Bị trả lại',
  DA_DUYET_KY: 'Đã duyệt ký',
  DA_PHAT_HANH: 'Đã phát hành',
};
export function roundTone(state) {
  return state === 'NHAP'
    ? 'neutral'
    : state === 'BI_TRA_LAI'
      ? 'danger'
      : state === 'DA_PHAT_HANH' || state === 'DA_DUYET_KY'
        ? 'success'
        : 'warning';
}

export function roundInput(d) {
  return {
    maHocKy: d?.maHocKy ?? '',
    tenDot: d?.tenDot ?? '',
    tietUuTienDau: d?.tietUuTienDau ?? 11,
    tietUuTienCuoi: d?.tietUuTienCuoi ?? 12,
    doiTuongApDung: (d?.doiTuongApDung ?? []).map(g => ({
      loaiDoiTuong: g.loaiDoiTuong,
      maDoiTuong: g.maDoiTuong,
      hinhThuc: g.hinhThuc,
      tuNgay: g.tuNgay,
      denNgay: g.denNgay,
    })),
  };
}

export const roundEditorInput = roundInput;
export function roundWritable(d) {
  return ['NHAP', 'BI_TRA_LAI'].includes(d.trangThai) && d.trangThaiXepLichTongHop !== 'DANG_XEP_LICH';
}

export function validateRound(d) {
  if (!d.maHocKy || d.maHocKy.length > 32 || /\s/u.test(d.maHocKy))
    throw new Error('Hãy chọn học kỳ hợp lệ.');
  if (!d.tenDot?.trim() || d.tenDot.length > 200 || d.tenDot.trim() !== d.tenDot)
    throw new Error('Tên đợt cần có nội dung, tối đa 200 ký tự và không có khoảng trắng đầu/cuối.');
  if (
    !Number.isInteger(d.tietUuTienDau) ||
    !Number.isInteger(d.tietUuTienCuoi) ||
    d.tietUuTienDau < 1 ||
    d.tietUuTienCuoi > 16 ||
    d.tietUuTienDau > d.tietUuTienCuoi
  )
    throw new Error('Tiết ưu tiên phải là số nguyên từ 1 đến 16; tiết kết thúc không trước tiết bắt đầu.');
  if (!Array.isArray(d.doiTuongApDung) || !d.doiTuongApDung.length || d.doiTuongApDung.length > 1000)
    throw new Error('Hãy chọn ít nhất một khóa hoặc lớp trễ tiến độ trước khi lưu.');
  const keys = new Set();
  for (const g of d.doiTuongApDung) {
    const key = g.loaiDoiTuong + ':' + g.maDoiTuong;
    if (
      !['KHOA_HOC', 'LOP'].includes(g.loaiDoiTuong) ||
      !g.maDoiTuong ||
      g.maDoiTuong.length > 32 ||
      keys.has(key)
    )
      throw new Error('Đối tượng áp dụng bị trùng hoặc không hợp lệ.');
    keys.add(key);
    if (!audienceConfigurationReady(g))
      throw new Error(
        'Nhập đủ từ ngày, đến ngày hợp lệ và hình thức cho từng đối tượng; đến ngày không trước từ ngày.'
      );
  }
  return roundInput(d);
}

export function sameRound(a, b) {
  return JSON.stringify(roundInput(a)) === JSON.stringify(roundInput(b));
}

export function roundDate(v) {
  return v
    ? new Intl.DateTimeFormat('vi-VN', { timeZone: 'UTC' }).format(new Date(v + 'T00:00:00Z'))
    : 'Chưa xác định';
}
function validAudienceDate(v) {
  if (typeof v !== 'string' || !/^\d{4}-\d{2}-\d{2}$/u.test(v) || v < '0001-01-01') return false;
  const d = new Date(v + 'T00:00:00Z');
  return Number.isFinite(d.getTime()) && d.toISOString().slice(0, 10) === v;
}

export function audienceDateRange(groups) {
  if (
    !groups?.length ||
    groups.some(g => !validAudienceDate(g.tuNgay) || !validAudienceDate(g.denNgay) || g.tuNgay > g.denNgay)
  )
    return { tuNgayTongQuan: '', denNgayTongQuan: '' };
  return {
    tuNgayTongQuan: groups.reduce((v, g) => (g.tuNgay < v ? g.tuNgay : v), groups[0].tuNgay),
    denNgayTongQuan: groups.reduce((v, g) => (g.denNgay > v ? g.denNgay : v), groups[0].denNgay),
  };
}

export function semesterLabel(s) {
  return s?.ten?.trim() || 'Chưa có tên học kỳ';
}

export function audienceConfigurationReady(g) {
  return (
    !!g &&
    ['OFFLINE', 'ONLINE'].includes(g.hinhThuc) &&
    validAudienceDate(g.tuNgay) &&
    validAudienceDate(g.denNgay) &&
    g.tuNgay <= g.denNgay
  );
}

export function copyAudienceConfiguration(groups, sourceKey, targetKeys) {
  const key = g => g.loaiDoiTuong + ':' + g.maDoiTuong,
    source = groups.find(g => key(g) === sourceKey),
    targets = new Set(targetKeys);
  if (!audienceConfigurationReady(source))
    throw new Error('Nhập đủ ngày và hình thức hợp lệ cho nhóm nguồn.');
  if (!targets.size || targets.has(sourceKey) || [...targets].some(k => !groups.some(g => key(g) === k)))
    throw new Error('Chọn nhóm nhận đang được áp dụng trong đợt.');
  return groups.map(g =>
    targets.has(key(g))
      ? { ...g, tuNgay: source.tuNgay, denNgay: source.denNgay, hinhThuc: source.hinhThuc }
      : g
  );
}

export function roundError(e) {
  const messages = {
    SHCN_CHUA_CO_PHAN_CONG_HIEU_LUC:
      'Năm học chưa có phân công BGH hiệu lực. Hoàn tất ký phân công trước khi tạo đợt.',
    SHCN_DOT_DANG_MO_DA_TON_TAI:
      'Học kỳ đã có đợt nháp, bị trả lại hoặc chờ Phó phòng duyệt ký. Hãy mở đợt đó để tiếp tục.',
    SHCN_PHAN_CONG_THIEU_LOP: 'Chưa đủ phân công GVCN cho các lớp đã chọn.',
    SHCN_DANG_XEP_LICH: 'Đợt đang chạy xếp lịch tự động, vui lòng đợi hoàn tất trước khi sửa đối tượng.',
    SHCN_KHONG_THE_XOA_DOT: 'Chỉ được xóa đợt ở trạng thái Nháp.',
    PRECONDITION_REQUIRED: 'Hãy đọc lại đợt trước khi xóa.',
    SOURCE_MAPPING_INCOMPLETE:
      'Chưa đủ ánh xạ dữ liệu nguồn để xác định nhóm lớp và sinh viên. Hãy kiểm tra nguồn trước khi tiếp tục.',
    TARGET_CONFIG_CONFLICT: 'Một lớp đang nhận các cấu hình khác nhau. Hãy kiểm tra lại nhóm đã chọn.',
    FORBIDDEN: 'Bạn chưa được cấp quyền SHCN phù hợp.',
    NOT_FOUND: 'Không tìm thấy đợt SHCN.',
    VERSION_CONFLICT: 'Đợt đã thay đổi ở nơi khác. Hãy đọc bản mới để đối chiếu.',
    STATE_CONFLICT: 'Đợt không còn cho phép sửa thông tin chung.',
    DEPENDENCY_UNAVAILABLE: 'Chưa kiểm tra được dữ liệu phụ thuộc.',
    VALIDATION_ERROR: 'Kiểm tra các trường đã nhập.',
    INTERNAL_ERROR: 'Chưa thể hoàn tất thao tác. Hãy đối chiếu kết quả trước khi gửi lại.',
  };
  return (
    (messages[e?.code] ?? e?.message ?? 'Chưa thể hoàn tất thao tác.') +
    (e?.missingClasses?.length ? ' · Lớp thiếu: ' + e.missingClasses.join(', ') : '') +
    (e?.fields?.length ? ' · Trường cần kiểm tra: ' + e.fields.join(', ') : '')
  );
}
