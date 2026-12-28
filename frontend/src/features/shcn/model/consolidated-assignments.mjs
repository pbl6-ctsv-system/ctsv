export const statusLabels = Object.freeze({
  NHAP: 'Nháp',
  CHO_PHO_PHONG_XAC_NHAN: 'Chờ Phó phòng xác nhận',
  BI_TRA_LAI: 'Bị trả lại',
  CHO_BGH_KY: 'Chờ BGH ký',
  CO_HIEU_LUC: 'Có hiệu lực',
  DA_THAY_THE: 'Đã thay thế',
});
export const statusTones = Object.freeze({
  NHAP: 'neutral',
  CHO_PHO_PHONG_XAC_NHAN: 'warning',
  BI_TRA_LAI: 'danger',
  CHO_BGH_KY: 'warning',
  CO_HIEU_LUC: 'success',
  DA_THAY_THE: 'history',
});
export function submissionReadiness(detail) {
  const missingClasses = detail?.cacLopThieu ?? [],
    missingFaculties = detail?.cacKhoaThieu ?? [];
  const stale = (detail?.nguonKhoa ?? []).some(
    source => source.trangThai !== 'DA_GUI_CHUYEN_VIEN' || source.coBanMoiHon === true
  );
  const complete =
    detail?.tongSoLopToanTruong > 0 &&
    detail.soLopDaPhanCong === detail.tongSoLopToanTruong &&
    detail.soKhoaDaGom === detail.tongSoKhoaCoLop &&
    !missingClasses.length &&
    !missingFaculties.length;
  const ready =
    detail?.trangThai === 'NHAP' &&
    detail.canSubmit === true &&
    detail.duDieuKienTrinh === true &&
    complete &&
    !stale;
  const reason = stale
    ? 'Có bản khoa đã thay thế hoặc có bản mới hơn. Hãy đồng bộ nguồn khoa trước khi trình.'
    : !complete || detail?.duDieuKienTrinh !== true
      ? 'Cần đủ bản khoa hiện hành và phân công 100% lớp trong học kỳ hoặc năm học đang chọn.'
      : detail?.canSubmit !== true
        ? 'Tài khoản hiện tại chưa có quyền trình bản tổng hợp.'
        : 'Đủ điều kiện trình Phó phòng xác nhận.';
  return { ready, stale, missingClasses, missingFaculties, reason };
}

export function detailActions(detail, { busy = false, blocked = false } = {}) {
  const draft = detail?.trangThai === 'NHAP' && !busy && !blocked;
  return {
    edit: !!draft && detail.canEdit === true,
    remove: !!draft && detail.canDelete === true,
    sync: !!draft && detail.canEdit === true,
    submit: !!draft && submissionReadiness(detail).ready,
  };
}
/** @returns {'specialist'|'deputy'|'bgh'|'reader'} */
export function consolidatedRole(capabilities) {
  return capabilities?.canPrepare === true
    ? 'specialist'
    : capabilities?.canConfirm === true
      ? 'deputy'
      : capabilities?.canSign === true
        ? 'bgh'
        : 'reader';
}

export function initialConsolidatedStatus(capabilities) {
  const role = consolidatedRole(capabilities);
  return role === 'bgh' ? 'CHO_BGH_KY' : role === 'deputy' ? 'CHO_PHO_PHONG_XAC_NHAN' : '';
}

export function latestAcademicYear(years) {
  return [...years].sort((a, b) => b.localeCompare(a, 'vi', { numeric: true }))[0] ?? '';
}

export function reviewFilters(role) {
  return role === 'deputy'
    ? [
        { id: 'CHO_PHO_PHONG_XAC_NHAN', label: 'Chờ xác nhận' },
        { id: 'CHO_BGH_KY,CO_HIEU_LUC,DA_THAY_THE', label: 'Đã chuyển BGH / Có hiệu lực' },
        { id: 'BI_TRA_LAI', label: 'Đã trả lại' },
      ]
    : role === 'bgh'
      ? [
          { id: 'CHO_BGH_KY', label: 'Chờ BGH ký' },
          { id: 'CO_HIEU_LUC,DA_THAY_THE', label: 'Có hiệu lực / Đã thay thế' },
        ]
      : [];
}

export function initialConsolidatedTab(detail) {
  return ['CHO_BGH_KY', 'CO_HIEU_LUC', 'DA_THAY_THE'].includes(detail?.trangThai) ||
    (detail?.trangThai === 'CHO_PHO_PHONG_XAC_NHAN' &&
      (detail.canConfirm === true || detail.canReturn === true))
    ? 'pdf'
    : 'overview';
}

export function withConsolidatedCapabilities(detail, capabilities) {
  return {
    ...detail,
    canEdit: detail.canEdit === true && capabilities?.canPrepare === true,
    canDelete: detail.canDelete === true && capabilities?.canPrepare === true,
    canSubmit: detail.canSubmit === true && capabilities?.canSubmit === true,
    canConfirm: detail.canConfirm === true && capabilities?.canConfirm === true,
    canReturn: detail.canReturn === true && capabilities?.canConfirm === true,
    canSign: detail.canSign === true && capabilities?.canSign === true,
  };
}

export function deputyActions(detail, { busy = false, blocked = false } = {}) {
  const waiting = detail?.trangThai === 'CHO_PHO_PHONG_XAC_NHAN';
  return {
    visible: waiting && (detail.canConfirm === true || detail.canReturn === true),
    confirm: waiting && detail.canConfirm === true && detail.tepGoc?.ready === true && !busy && !blocked,
    return: waiting && detail.canReturn === true && !busy && !blocked,
  };
}

export function deputyBody(detail, action, input) {
  const actions = deputyActions(detail);
  if (!['confirm', 'return'].includes(action) || !actions[action])
    throw new Error('Bản tổng hợp không còn cho phép thao tác này. Hãy đọc lại dữ liệu mới nhất.');
  if (input.length > 4000) throw new Error('Nội dung không được vượt quá 4000 ký tự.');
  if (action === 'return') {
    if (!input.trim()) throw new Error('Hãy nhập lý do trả lại Chuyên viên.');
    return { expectedVersion: detail.version, lyDoTraLai: input };
  }
  return { expectedVersion: detail.version, ghiChu: input || null };
}

export function canCreate(capabilities, draft, coverage) {
  return (
    capabilities?.canRead === true &&
    capabilities.canPrepare === true &&
    !draft &&
    (!coverage || (coverage.duDieuKienTaoMoi === true && !coverage.banDangXuLy))
  );
}

export function facultyState(row) {
  return !row.daGui
    ? { label: 'Chưa gửi', tone: 'danger', group: 'missing', needsUpdate: false }
    : {
        label: 'Đã gửi',
        tone: 'success',
        group: 'sent',
        needsUpdate: row.soLopDaPhanCong < row.soLopHoatDong,
      };
}
// Owner decision: display only classes with a valid managing faculty. Keep server submission flags intact.
/** @param {import('../types/consolidated-assignments').ConsolidatedCoverage} coverage @param {import('../types/consolidated-assignments').ConsolidatedDetail|null} [detail] */
export function managedFacultyView(coverage, detail = null) {
  const faculties = (coverage?.cacKhoa ?? []).filter(
    row => typeof row.maKhoa === 'string' && row.maKhoa.trim().length > 0
  );
  const facultyCodes = new Set(faculties.map(row => row.maKhoa));
  const excluded = (coverage?.cacKhoa ?? []).filter(row => !facultyCodes.has(row.maKhoa));
  const excludedClasses = new Set(excluded.flatMap(row => row.cacLopThieu ?? []));
  const total = faculties.reduce((sum, row) => sum + row.soLopHoatDong, 0),
    assigned = faculties.reduce((sum, row) => sum + row.soLopDaPhanCong, 0);
  const coverageComplete = total > 0 && total === assigned && faculties.every(row => row.daGui === true);
  const projectedCoverage = {
    ...coverage,
    cacKhoa: faculties,
    tongSoKhoaCoLop: faculties.length,
    soKhoaDaGui: faculties.filter(row => row.daGui === true).length,
    tongSoLopToanTruong: total,
    soLopDaPhanCong: assigned,
    duDieuKienTrinh: coverageComplete,
  };
  const sources = (detail?.nguonKhoa ?? []).filter(row => facultyCodes.has(row.maKhoa));
  const missingClasses = (detail?.cacLopThieu ?? []).filter(code => !excludedClasses.has(code));
  const missingFaculties = (detail?.cacKhoaThieu ?? []).filter(code => facultyCodes.has(code));
  const detailComplete =
    !!detail &&
    total > 0 &&
    detail.soLopDaPhanCong === total &&
    !missingClasses.length &&
    !missingFaculties.length &&
    sources.length === faculties.length &&
    sources.every(row => row.trangThai === 'DA_GUI_CHUYEN_VIEN' && !row.coBanMoiHon);
  const projectedDetail = detail
    ? {
        ...detail,
        tongSoKhoaCoLop: faculties.length,
        soKhoaDaGom: sources.length,
        tongSoLopToanTruong: total,
        cacLopThieu: missingClasses,
        cacKhoaThieu: missingFaculties,
        nguonKhoa: sources,
      }
    : null;
  return {
    coverage: projectedCoverage,
    detail: projectedDetail,
    complete: detail ? detailComplete : coverageComplete,
    hasExcludedClasses: excluded.length > 0,
  };
}

export function requiresReadBack(error) {
  const status = error?.status;
  return !status || status >= 500 || [401, 403, 404, 409].includes(status);
}

export function inheritable(row, year) {
  return row?.namHoc === year && ['BI_TRA_LAI', 'CO_HIEU_LUC', 'DA_THAY_THE'].includes(row.trangThai);
}
/** @param {{year:string,semester?:string,source?:{id:string,namHoc:string,trangThai:string}|null,note?:string}} input */
export function createBody({ year, semester = '', source = null, note = '' }) {
  if (!year || year.length > 20) throw new Error('Hãy chọn năm học từ danh mục.');
  if (note.length > 4000) throw new Error('Ghi chú không được vượt quá 4000 ký tự.');
  if (source && !inheritable(source, year))
    throw new Error('Chỉ kế thừa bản đã trả lại, có hiệu lực hoặc đã thay thế trong cùng năm học.');
  return {
    namHoc: year,
    maHocKy: semester || null,
    maDanhSachTruoc: source?.id ?? null,
    ghiChu: note || null,
  };
}

export function saveBody(detail, { semester = '', note = '' }) {
  if (note.length > 4000) throw new Error('Ghi chú không được vượt quá 4000 ký tự.');
  return { expectedVersion: detail.version, maHocKy: semester || null, ghiChu: note || null };
}
// One complete read-back is published by the caller; a partial refresh never masquerades as success.
export async function readConsolidatedSnapshot(api, selection, signal) {
  const detail = selection.id ? await api.detail(selection.id, signal) : null,
    year = detail?.namHoc ?? selection.year;
  const list = await api.list(
    { namHoc: year, trangThai: selection.status || undefined, page: selection.page, size: 25 },
    signal
  );
  if (list.capabilities?.canRead !== true)
    throw Object.assign(new Error('FORBIDDEN'), { status: 403, code: 'FORBIDDEN' });
  if (!list.capabilities.canPrepare) return { detail, list, draft: null, coverage: null };
  const [drafts, coverage] = await Promise.all([
    api.list({ namHoc: year, trangThai: 'NHAP', page: 0, size: 1 }, signal),
    api.coverage(year, signal, detail?.maHocKy ?? undefined),
  ]);
  if (drafts.capabilities?.canRead !== true)
    throw Object.assign(new Error('FORBIDDEN'), { status: 403, code: 'FORBIDDEN' });
  return { detail, list, draft: drafts.items[0] ?? null, coverage };
}

export function consolidatedError(error) {
  if (error?.code === 'SHCN_DA_CO_BAN_DANG_XU_LY')
    return 'Năm học đang có bản nháp, chờ Phó phòng xác nhận hoặc chờ BGH ký. Hãy mở bản đang xử lý để tiếp tục.';
  if (error?.code === 'SHCN_KHONG_CO_THAY_DOI_TU_CAC_KHOA')
    return 'Các Khoa chưa gửi bản mới so với bản đang có hiệu lực. Chỉ tạo phiên bản mới khi có thay đổi hoặc kế thừa bản bị trả lại.';
  if (error?.code === 'SIGNING_CONFIGURATION_REQUIRED')
    return 'Dịch vụ ký số chưa được cấu hình trên môi trường này. Bản tổng hợp vẫn chờ Phó phòng xác nhận. Vui lòng liên hệ quản trị, sau đó đọc lại dữ liệu trước khi thử lại.';
  const messages = {
    SHCN_CAN_XEM_TRUOC_PDF: 'Cần tạo và xem lại PDF theo dữ liệu mới nhất trước khi gửi Phó phòng.',
    VERSION_CONFLICT: 'Dữ liệu đã thay đổi ở phiên khác. Hãy đọc lại dữ liệu mới nhất để đối chiếu.',
    SHCN_NGUON_KHOA_DA_THAY_THE:
      'Có bản phân công khoa đã được thay thế. Hãy đọc lại và đồng bộ nguồn khoa mới nhất.',
    SHCN_CHUA_DU_100_PHAN_TRAM_LOP_TOAN_TRUONG:
      'Chưa phân công đủ các lớp trong học kỳ hoặc năm học đã chọn. Hãy xem danh sách lớp còn thiếu.',
    SHCN_DA_CO_BAN_NHAP: 'Năm học này đã có bản nháp. Hãy mở bản đó để tiếp tục.',
    SHCN_TRANG_THAI_KHONG_HOP_LE: 'Trạng thái bản tổng hợp đã thay đổi. Hãy đọc lại dữ liệu mới nhất.',
    SHCN_NGUON_KE_THUA_KHONG_HOP_LE: 'Bản nguồn không còn đủ điều kiện kế thừa trong năm học này.',
    SHCN_THAM_CHIEU_KHONG_CON_HOP_LE:
      'Có thông tin lớp hoặc GVCN cần kiểm tra lại. Hãy đề nghị khoa rà soát phân công.',
    FILE_NOT_READY: 'Tài liệu PDF chưa sẵn sàng. Hãy đọc lại để kiểm tra.',
    FORBIDDEN: 'Bạn không còn quyền thực hiện thao tác này.',
    NOT_FOUND: 'Không tìm thấy bản tổng hợp hoặc bạn không có quyền truy cập.',
    UNAUTHENTICATED: 'Phiên đăng nhập đã hết hiệu lực. Vui lòng đăng nhập lại.',
    TOKEN_REVOKED: 'Phiên đăng nhập đã bị thu hồi. Vui lòng đăng nhập lại.',
    VALIDATION_ERROR: 'Có thông tin chưa hợp lệ. Hãy kiểm tra các trường được đánh dấu.',
    DEPENDENCY_UNAVAILABLE: 'Nguồn dữ liệu tạm thời chưa sẵn sàng. Hãy thử đọc lại sau.',
    STORAGE_UNAVAILABLE: 'Chưa lưu được tài liệu PDF. Hãy đọc lại trạng thái trước khi trình tiếp.',
    PAYLOAD_TOO_LARGE: 'Nội dung gửi vượt giới hạn cho phép.',
    INTERNAL_ERROR: 'Chưa xác nhận được kết quả xử lý. Hãy đọc lại trước khi tiếp tục.',
  };
  return error?.code
    ? (messages[error.code] ?? 'Chưa xử lý được yêu cầu. Hãy đọc lại dữ liệu để kiểm tra.')
    : (error?.message ?? 'Kết nối bị gián đoạn. Hãy đọc lại trạng thái trước khi tiếp tục.');
}
