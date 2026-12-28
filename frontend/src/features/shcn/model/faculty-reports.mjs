export const reportStatuses = Object.freeze({
  DANG_SOAN: 'Đang soạn',
  CHO_THU_KY_KHOA_KY: 'Đang chờ Thư ký khoa ký',
  CHO_TRUONG_KHOA_KY: 'Chờ Trưởng khoa ký',
  HOAN_TAT_DA_GUI_CTSV: 'Hoàn tất, đã gửi CTSV',
});
export function reportPresented(detail) {
  return !!detail && ['CHO_TRUONG_KHOA_KY', 'HOAN_TAT_DA_GUI_CTSV'].includes(detail.trangThai);
}
/** @type {readonly {key:import('../types/faculty-reports').ReportSectionKey,label:string,required:boolean}[]} */
export const reportSections = Object.freeze([
  {
    key: 'tinhHinhThucHien',
    label: '1. Tình hình thực hiện nội dung sinh hoạt lớp theo thông báo',
    required: true,
  },
  { key: 'yKienSvVoiKhoa', label: '2. Tổng hợp các ý kiến của sinh viên đối với Khoa', required: false },
  { key: 'yKienSvVoiTruong', label: '3. Tổng hợp các ý kiến của sinh viên đối với Trường', required: false },
  {
    key: 'kienNghiGvcn',
    label: '4. Tổng hợp các đề xuất, kiến nghị của GVCN đối với Khoa/Trường',
    required: false,
  },
  {
    key: 'kienNghiKhoaVoiTruong',
    label: '5. Tổng hợp các đề xuất, kiến nghị của Khoa đối với Trường',
    required: false,
  },
  { key: 'ketLuanChung', label: '6. Kết luận chung', required: true },
]);
export function canCreateFacultyReport(progress, access) {
  return (
    access?.canPrepare === true &&
    progress?.duDieuKienLapBaoCao === true &&
    progress.tongSoLop > 0 &&
    progress.soLopHoanTat === progress.tongSoLop
  );
}

export function reportDraft(detail) {
  return Object.fromEntries(reportSections.map(({ key }) => [key, detail.mucIiNoiDung?.[key] ?? null]));
}

export function validateReportDraft(draft) {
  return Object.fromEntries(
    reportSections
      .filter(s => s.required && !draft?.[s.key]?.trim())
      .map(s => [s.key, 'Nhập nội dung bắt buộc trước khi tạo PDF và ký số.'])
  );
}

export function copyReportRecommendation(draft, row, target) {
  if (!['yKienSvVoiKhoa', 'yKienSvVoiTruong', 'kienNghiGvcn'].includes(target))
    throw new Error('Chọn mục 2, 3 hoặc 4 để chép kiến nghị.');
  const old = draft[target] ?? '',
    line = `- [${row.tenLop || row.maLop}] ${row.noiDung}`;
  return { ...draft, [target]: old ? `${old.replace(/\s+$/, '')}\n${line}` : line };
}

export function reportPdfOutdated(saved, draft) {
  return reportSections.some(({ key }) => (saved?.[key] ?? '') !== (draft?.[key] ?? ''));
}

export function reportRefreshConflict(previous, next) {
  const text =
    previous.textDirty &&
    (!next.detail ||
      next.detail.trangThai !== 'DANG_SOAN' ||
      reportPdfOutdated(previous.detail?.mucIiNoiDung, next.detail.mucIiNoiDung));
  return !!text;
}

export function reportFile(d) {
  return !d ? null : d.trangThai === 'HOAN_TAT_DA_GUI_CTSV' ? d.tepHoanTat : (d.tepSauBuoc1 ?? d.tepGoc);
}

export function reportSignStep(d, access = { canSignThuKy: true, canSignTruongKhoa: true }) {
  if (!d || ['queued', 'signing', 'unknown'].includes(d.trangThaiKy)) return 0;
  if (access.canSignThuKy && d.trangThai === 'DANG_SOAN' && d.choPhepKyThuKy && d.tepGoc?.ready) return 1;
  if (
    access.canSignTruongKhoa &&
    d.trangThai === 'CHO_TRUONG_KHOA_KY' &&
    d.choPhepKyTruongKhoa &&
    d.tepSauBuoc1?.ready
  )
    return 2;
  return 0;
}

export function reportSelectionKey(d) {
  const f = reportFile(d);
  return JSON.stringify([
    d?.id,
    d?.version,
    d?.trangThai,
    f?.id,
    f?.sha256,
    f?.ready,
    d?.yeuCauKyId,
    d?.trangThaiKy,
    d?.choPhepKyThuKy,
    d?.choPhepKyTruongKhoa,
  ]);
}

export function reportSignBody(d, box, key, step) {
  if (key !== reportSelectionKey(d) || reportSignStep(d) !== step || !step)
    throw new Error('Hồ sơ hoặc PDF đã thay đổi. Đọc lại trạng thái và chọn lại vùng ký.');
  if (
    !box ||
    !Number.isInteger(box.page) ||
    box.page < 1 ||
    !['x', 'y', 'width', 'height'].every(k => Number.isFinite(box[k])) ||
    box.x < 0 ||
    box.y < 0 ||
    box.width <= 0 ||
    box.height <= 0
  )
    throw new Error('Chọn một vùng ký hợp lệ trên PDF.');
  return { version: d.version, soTrang: box.page, x: box.x, y: box.y, width: box.width, height: box.height };
}
const messages = {
  SIGNING_INTERNAL_ERROR:
    'Phiên ký gặp lỗi xử lý. Chọn Đối soát phiên ký để kiểm tra và tiếp tục phiên hiện tại.',
  VERSION_CONFLICT: 'Báo cáo đã thay đổi ở phiên khác. Tải lại để đối chiếu trước khi tiếp tục.',
  SHCN_BAO_CAO_KHOA_DA_KHOA: 'Báo cáo đã khóa nội dung. Tải lại trạng thái mới nhất.',
  SHCN_BAO_CAO_KHOA_DA_TON_TAI: 'Đợt này đã có báo cáo Khoa. Tải lại để tiếp tục báo cáo hiện có.',
  SHCN_CHUA_DU_100_PHAN_TRAM_BIEN_BAN: 'Chưa đủ 100% lớp hoàn tất biên bản để lập báo cáo.',
  SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF: 'Nội dung đã thay đổi. Lưu và tạo lại PDF trước khi ký.',
  SIGNING_NOT_READY: 'Hồ sơ chưa ở bước có thể ký. Đọc lại trạng thái.',
  RECONCILIATION_UNAVAILABLE: 'Phiên hiện tại chưa cho phép đối soát. Đọc lại trạng thái.',
  CA_SIGNERS_NOT_DISTINCT:
    'Chứng thư Trưởng khoa phải khác chứng thư Thư ký khoa. Liên hệ quản trị dịch vụ ký số.',
  CA_GEOMETRY_OVERLAP: 'Vùng ký chồng lên chữ ký Thư ký khoa. Chọn lại vùng ký bên cột Trưởng khoa.',
  CA_GEOMETRY_INVALID: 'Vùng ký chưa hợp lệ. Chọn lại trên PDF.',
  VALIDATION_ERROR: 'Kiểm tra nội dung báo cáo được đánh dấu.',
  SIGNING_CONFIGURATION_REQUIRED: 'Dịch vụ ký số chưa sẵn sàng. Liên hệ quản trị và đọc lại trạng thái.',
  FORBIDDEN: 'Bạn không còn quyền thực hiện thao tác này.',
  NOT_FOUND: 'Không tìm thấy báo cáo trong phạm vi được xem.',
  DEPENDENCY_UNAVAILABLE: 'Dịch vụ tạm thời gián đoạn. Đọc lại trạng thái trước khi tiếp tục.',
};
export function reportError(error) {
  if (error?.name === 'TimeoutError')
    return 'Quá thời gian chờ phản hồi. Đọc lại trạng thái mới nhất trước khi tiếp tục.';
  return (
    messages[error?.code] ??
    (error instanceof Error && !error?.status && !(error instanceof TypeError)
      ? error.message
      : 'Chưa xác định kết quả thao tác. Đọc lại trạng thái hoặc đối soát phiên hiện tại trước khi tiếp tục.')
  );
}

/** Owns one dossier, one read and one command at a time. Commands are never replayed.
 * @param {{api:import('../api/faculty-reports').FacultyReportsApi,id:string,onChange?:(s:import('../types/faculty-reports').ReportSigningState)=>void,onRefresh?:()=>Promise<unknown>,setTimer?:(fn:()=>unknown,ms:number)=>any,clearTimer?:(id:any)=>void}} options */
export function createFacultyReportSigningSession({
  api,
  id,
  onChange = () => {},
  onRefresh = async () => {},
  setTimer = (fn, ms) => setTimeout(fn, ms),
  clearTimer = id => clearTimeout(id),
}) {
  /** @type {import('../types/faculty-reports').ReportSigningState} */
  let state = { dossier: null, reading: false, busy: false, blocked: false, error: '' };
  let disposed = false,
    writing = false,
    sequence = 0,
    controller = null,
    timer = null;
  const emit = patch => {
    if (!disposed) {
      state = { ...state, ...patch };
      onChange(state);
    }
  };
  const stop = () => {
    if (timer !== null) {
      clearTimer(timer);
      timer = null;
    }
  };
  const invalidate = () => {
    stop();
    controller?.abort();
    controller = null;
    return ++sequence;
  };
  const active = seq => !disposed && seq === sequence;
  const checked = value => {
    if (!value || value.id !== id || !value.version) throw new Error('Chưa đọc được hồ sơ ký hợp lệ.');
    return value;
  };
  function schedule() {
    stop();
    if (!disposed && !writing && !state.blocked && ['queued', 'signing'].includes(state.dossier?.trangThaiKy))
      timer = setTimer(() => {
        timer = null;
        return read(false);
      }, 2200);
  }
  async function read(manual) {
    if (disposed || writing || state.reading) return false;
    const seq = invalidate(),
      abort = new AbortController();
    controller = abort;
    emit({ reading: true, error: '', errorStatus: undefined });
    try {
      const value = checked(await api.dossier(id, abort.signal));
      if (!active(seq)) return false;
      if (manual || (state.dossier && reportSelectionKey(value) !== reportSelectionKey(state.dossier)))
        await onRefresh();
      if (!active(seq)) return false;
      emit({ dossier: value, reading: false, blocked: false });
      schedule();
      return true;
    } catch (error) {
      if (active(seq))
        emit({
          reading: false,
          blocked: true,
          error: reportError(error),
          errorStatus: error?.status,
          ...([401, 403, 404].includes(error?.status) ? { dossier: null } : {}),
        });
      return false;
    } finally {
      if (controller === abort) controller = null;
    }
  }
  async function write(build, send) {
    if (disposed || writing || state.busy || state.reading || state.blocked) return false;
    let body;
    try {
      body = build();
    } catch (error) {
      emit({ error: reportError(error) });
      return false;
    }
    writing = true;
    const seq = invalidate();
    emit({ busy: true, error: '', errorStatus: undefined });
    let accepted = false;
    try {
      const value = checked(await send(body));
      if (!active(seq)) return false;
      accepted = true;
      emit({ dossier: value });
      await onRefresh();
      if (!active(seq)) return false;
      emit({ busy: false, blocked: false });
      writing = false;
      schedule();
      return true;
    } catch (error) {
      if (active(seq))
        emit({
          busy: false,
          blocked:
            accepted || !error?.status || error.status >= 500 || [401, 403, 404, 409].includes(error.status),
          error: accepted
            ? 'Yêu cầu đã được tiếp nhận. Đọc lại trạng thái để đồng bộ kết quả.'
            : reportError(error),
          errorStatus: error?.status,
          ...([401, 403, 404].includes(error?.status) ? { dossier: null } : {}),
        });
      return false;
    } finally {
      writing = false;
    }
  }
  return {
    getState: () => state,
    start: () => read(false),
    readLatest: () => read(true),
    preview: version =>
      write(
        () => ({ version }),
        body => api.preview(id, body.version)
      ),
    sign: (step, box, key) =>
      write(
        () => reportSignBody(state.dossier, box, key, step),
        body => api.sign(id, step, body)
      ),
    reconcile: async () => {
      if (state.blocked && !(await read(true))) return false;
      if (!state.dossier?.choPhepDoiSoat) return false;
      return write(
        () => {
          if (!state.dossier?.choPhepDoiSoat)
            throw new Error('Đọc lại trạng thái để kiểm tra quyền đối soát.');
          return { version: state.dossier.version };
        },
        body => api.reconcile(id, body.version)
      );
    },
    dispose: () => {
      disposed = true;
      invalidate();
    },
  };
}
