export const minutesStatuses = Object.freeze({
  CHUA_LAP: 'Chưa lập',
  DANG_SOAN: 'Đang soạn',
  CHO_LOP_TRUONG_KY: 'Chờ Lớp trưởng ký',
  CHO_GVCN_KY: 'Chờ GVCN ký',
  HOAN_TAT: 'Hoàn tất',
});
const groups = ['DIEM_DANH', 'KIEN_NGHI_SV', 'KIEN_NGHI_GV'];
/** @param {import('../types/class-minutes').MinutesDetail} detail @returns {import('../types/minutes-templates').TemplateSection[]} */
export function minutesSections(detail) {
  return [...(detail?.mauBienBan?.muc ?? [])]
    .filter(s => !groups.includes(s.maMuc) && !groups.includes(s.loaiMuc))
    .sort((a, b) => a.thuTuHienThi - b.thuTuHienThi);
}

export function canEditMinutes(detail) {
  return (
    detail?.duocSua === true &&
    !minutesReadonly(detail) &&
    ['CHUA_LAP', 'DANG_SOAN'].includes(detail.trangThai)
  );
}

export function minutesReadonly(detail) {
  return (
    detail?.cheDoBanGiao === true ||
    ['LICH_SU_DA_PHU_TRACH', 'HO_SO_BAN_GIAO'].includes(detail?.loaiHienThiGvcn)
  );
}

export function initialMinutesTab(detail) {
  return canEditMinutes(detail) ? 'content' : 'pdf';
}

export function formatSemester(tenHocKy, namHoc) {
  const term = (tenHocKy ?? '').trim(),
    year = (namHoc ?? '').trim();
  if (!term) return year;
  return !year || term.toLocaleLowerCase('vi').includes(year.toLocaleLowerCase('vi'))
    ? term
    : `${term} (${year})`;
}
/** @param {import('../types/class-minutes').MinutesDraft} draft
 * @param {'tongSoSv'|'soSvCoMat'|'soSvVangMat'} key @param {number|null} value */
export function updateMinutesAttendance(draft, key, value, absentEdited = false) {
  const next = { ...draft, [key]: value },
    valid = v => Number.isInteger(v) && v >= 0 && v <= 2147483647;
  const followedPrevious =
    valid(draft.tongSoSv) && valid(draft.soSvCoMat) && draft.soSvVangMat === draft.tongSoSv - draft.soSvCoMat;
  if (
    key !== 'soSvVangMat' &&
    (!absentEdited || followedPrevious) &&
    valid(next.tongSoSv) &&
    valid(next.soSvCoMat) &&
    next.soSvCoMat <= next.tongSoSv
  )
    next.soSvVangMat = next.tongSoSv - next.soSvCoMat;
  return next;
}

export function minutesDraft(detail) {
  const { version, tongSoSv, soSvCoMat, soSvVangMat, noiDung, kienNghiSinhVien, kienNghiGvcn } = detail;
  return structuredClone({
    version,
    tongSoSv,
    soSvCoMat,
    soSvVangMat,
    noiDung,
    kienNghiSinhVien,
    kienNghiGvcn,
  });
}

export function attendanceError(draft, complete = false) {
  const values = [draft.tongSoSv, draft.soSvCoMat, draft.soSvVangMat];
  if (values.every(v => v == null)) return complete ? 'Nhập đủ tổng số SV, số có mặt và số vắng mặt.' : '';
  if (values.some(v => v == null)) return 'Nhập đủ cả ba số điểm danh.';
  if (values.some(v => !Number.isInteger(v) || v < 0 || v > 2147483647))
    return 'Điểm danh phải là số nguyên không âm, tối đa 2.147.483.647.';
  return values[1] + values[2] === values[0] ? '' : 'Có mặt + Vắng mặt phải bằng Tổng số SV.';
}

export function validateMinutes(detail, draft, complete = false) {
  /** @type {Record<string,string>} */
  const errors = {};
  const attendance = attendanceError(draft, complete);
  if (attendance) errors.diemDanh = attendance;
  for (const section of minutesSections(detail))
    for (const field of section.cauHinhTruong) {
      if (field.nguonDien === 'HE_THONG') continue;
      const value = draft.noiDung[section.maMuc]?.[field.maTruong],
        key = section.maMuc + '.' + field.maTruong;
      const empty = value == null || (typeof value === 'string' && !value.trim());
      if (empty && complete && field.batBuoc) {
        errors[key] = 'Nhập thông tin bắt buộc.';
        continue;
      }
      if (value == null || (empty && ['CHUOI', 'VAN_BAN'].includes(field.kieuDuLieu))) continue;
      if (['CHUOI', 'VAN_BAN'].includes(field.kieuDuLieu) && typeof value !== 'string')
        errors[key] = 'Nhập nội dung văn bản.';
      if (
        field.kieuDuLieu === 'SO_NGUYEN' &&
        (!Number.isInteger(value) || value < -2147483648 || value > 2147483647)
      )
        errors[key] = 'Nhập số nguyên hợp lệ.';
      if (field.kieuDuLieu === 'BOOLEAN' && typeof value !== 'boolean') errors[key] = 'Chọn Có hoặc Không.';
      if (
        field.kieuDuLieu === 'NGAY' &&
        (typeof value !== 'string' ||
          !/^\d{4}-\d{2}-\d{2}$/.test(value) ||
          !Number.isFinite(Date.parse(value)) ||
          new Date(value).toISOString().slice(0, 10) !== value)
      )
        errors[key] = 'Nhập ngày hợp lệ.';
    }
  for (const group of ['kienNghiSinhVien', 'kienNghiGvcn'])
    draft[group].forEach((item, index) => {
      if (!item.noiDung.trim() || item.noiDung.length > 4000)
        errors[group + '.' + index] = 'Kiến nghị cần có nội dung, tối đa 4000 ký tự.';
    });
  return errors;
}

export function minutesFile(dossier) {
  if (!dossier) return null;
  return dossier.trangThai === 'HOAN_TAT' ? dossier.tepHoanTat : (dossier.tepSauBuoc1 ?? dossier.tepGoc);
}

export function minutesSignStep(dossier, detail) {
  if (!dossier || minutesReadonly(detail) || ['queued', 'signing', 'unknown'].includes(dossier.trangThaiKy))
    return 0;
  if (dossier.trangThai === 'DANG_SOAN' && dossier.choPhepKyLopTruong && dossier.tepGoc?.ready) return 1;
  if (dossier.trangThai === 'CHO_GVCN_KY' && dossier.choPhepKyGvcn && dossier.tepSauBuoc1?.ready) return 2;
  return 0;
}

export function minutesSelectionKey(d) {
  const f = minutesFile(d);
  return JSON.stringify([
    d?.id,
    d?.version,
    d?.trangThai,
    f?.id,
    f?.sha256,
    f?.ready,
    d?.yeuCauKyId,
    d?.trangThaiKy,
    d?.choPhepKyLopTruong,
    d?.choPhepKyGvcn,
  ]);
}

export function minutesSignBody(d, box, key, step) {
  if (key !== minutesSelectionKey(d) || minutesSignStep(d, {}) !== step || !step)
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
  VERSION_CONFLICT: 'Biên bản đã thay đổi ở phiên khác. Tải lại trạng thái mới nhất để đối chiếu.',
  SHCN_BIEN_BAN_DA_KHOA: 'Biên bản đã khóa nội dung. Tải lại trạng thái mới nhất.',
  SHCN_NOI_DUNG_DA_THAY_DOI_CAN_XEM_LAI_PDF: 'Nội dung đã thay đổi. Lưu và tạo lại PDF trước khi ký.',
  SIGNING_CONFIGURATION_REQUIRED: 'Dịch vụ ký số chưa sẵn sàng. Liên hệ quản trị và đọc lại trạng thái.',
  SIGNING_NOT_READY: 'Hồ sơ chưa ở bước có thể ký. Đọc lại trạng thái.',
  RECONCILIATION_UNAVAILABLE: 'Phiên hiện tại chưa cho phép đối soát. Đọc lại trạng thái.',
  CA_GEOMETRY_OVERLAP: 'Vùng ký chồng lên chữ ký đã có. Chọn lại vùng ký của GVCN.',
  CA_GEOMETRY_INVALID: 'Vùng ký chưa hợp lệ. Chọn lại trên PDF.',
  VALIDATION_ERROR: 'Kiểm tra điểm danh, nội dung bắt buộc và các kiến nghị.',
  FORBIDDEN: 'Bạn không còn quyền thực hiện thao tác này.',
  NOT_FOUND: 'Không tìm thấy biên bản trong phạm vi được xem.',
  DEPENDENCY_UNAVAILABLE: 'Dịch vụ tạm thời gián đoạn. Đọc lại trạng thái trước khi tiếp tục.',
};
export function minutesError(error) {
  if (error?.name === 'TimeoutError')
    return 'Quá thời gian chờ phản hồi. Tải lại trạng thái mới nhất để kiểm tra kết quả trước khi tiếp tục.';
  return (
    messages[error?.code] ??
    (error instanceof Error && !error?.status && !(error instanceof TypeError)
      ? error.message
      : 'Chưa xác định kết quả thao tác. Đọc lại trạng thái trước khi tiếp tục.')
  );
}
/** Map only contract field paths; backend diagnostics never become form HTML. */
export function minutesFieldErrors(error) {
  /** @type {Record<string,string>} */
  const result = {};
  for (const field of error?.fields ?? []) {
    if (['diemDanh', 'tongSoSv', 'soSvCoMat', 'soSvVangMat'].includes(field))
      result.diemDanh = 'Kiểm tra đủ ba số điểm danh và tổng số sinh viên.';
    else if (typeof field === 'string' && field.startsWith('noiDung.'))
      result[field.slice(8)] = 'Kiểm tra nội dung và kiểu dữ liệu của trường này.';
    else if (typeof field === 'string') {
      const match = /^(kienNghiSinhVien|kienNghiGvcn)\[(\d+)\]/.exec(field);
      if (match) result[match[1] + '.' + match[2]] = 'Kiểm tra nội dung kiến nghị, tối đa 4000 ký tự.';
    }
  }
  return result;
}
/** Owns one dossier, one read and one command at a time. Commands are never replayed.
 * @param {{api:import('../api/class-minutes').ClassMinutesApi,id:string,onChange?:(s:import('../types/class-minutes').MinutesSigningState)=>void,onRefresh?:()=>Promise<unknown>,setTimer?:(fn:()=>unknown,ms:number)=>any,clearTimer?:(id:any)=>void}} options */
export function createMinutesSigningSession({
  api,
  id,
  onChange = () => {},
  onRefresh = async () => {},
  setTimer = (fn, ms) => setTimeout(fn, ms),
  clearTimer = id => clearTimeout(id),
}) {
  /** @type {import('../types/class-minutes').MinutesSigningState} */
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
      if (manual || (state.dossier && minutesSelectionKey(value) !== minutesSelectionKey(state.dossier)))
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
          error: minutesError(error),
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
      emit({ error: minutesError(error) });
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
            : minutesError(error),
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
        () => minutesSignBody(state.dossier, box, key, step),
        body => api.sign(id, step, body)
      ),
    reconcile: () =>
      write(
        () => {
          if (!state.dossier?.choPhepDoiSoat)
            throw new Error('Đọc lại trạng thái để kiểm tra quyền đối soát.');
          return { version: state.dossier.version };
        },
        body => api.reconcile(id, body.version)
      ),
    dispose: () => {
      disposed = true;
      invalidate();
    },
  };
}
