export const scheduleStates = {
  CHUA_XEP_LICH: 'Chưa xếp lịch',
  DANG_XEP_LICH: 'Đang xếp lịch',
  DA_XEP_LICH: 'Đã xếp lịch',
  LOI_XEP_LICH: 'Lỗi xếp lịch',
};
export function scheduleTone(state) {
  return state === 'DANG_XEP_LICH'
    ? 'warning'
    : state === 'DA_XEP_LICH'
      ? 'success'
      : state === 'LOI_XEP_LICH'
        ? 'danger'
        : 'neutral';
}

export function scheduleProgress(stats) {
  return `${stats.soLopDaXepLich}/${stats.tongSoLop} lớp đã xếp lịch`;
}

export function isSchedulingActive(page) {
  return page?.trangThaiXepLichTongHop === 'DANG_XEP_LICH' || (page?.thongKe?.soLopDangXepLich ?? 0) > 0;
}

export function canSchedule(page) {
  return (
    page?.canSchedule === true &&
    ['NHAP', 'BI_TRA_LAI'].includes(page.trangThaiDot) &&
    !isSchedulingActive(page)
  );
}

export function meetingLocation(meeting) {
  return meeting.trangThaiXepLich === 'DA_XEP_LICH'
    ? meeting.hinhThuc === 'ONLINE'
      ? 'Trực tuyến / Ms Teams'
      : (meeting.maPhong ?? 'Chưa có phòng')
    : 'Chưa xếp địa điểm';
}

export function validScheduleDate(value) {
  if (typeof value !== 'string' || !/^\d{4}-\d{2}-\d{2}$/u.test(value) || value < '0001-01-01') return false;
  const date = new Date(value + 'T00:00:00Z');
  return Number.isFinite(date.getTime()) && date.toISOString().slice(0, 10) === value;
}

const SESSION_PERIODS = [
  [1, 5],
  [6, 10],
  [11, 14],
];

export function validateScheduleSlot(input) {
  if (!validScheduleDate(input.ngayHop)) throw new Error('Chọn ngày họp hợp lệ.');
  if (new Date(input.ngayHop + 'T00:00:00Z').getUTCDay() === 0)
    throw new Error('Không xếp lịch SHCN vào Chủ nhật.');
  const first = Number(input.tietDau),
    last = Number(input.tietCuoi);
  if (
    !Number.isInteger(first) ||
    !Number.isInteger(last) ||
    first < 1 ||
    last > 14 ||
    last < first ||
    !SESSION_PERIODS.some(([start, end]) => first >= start && last <= end)
  )
    throw new Error('Chọn tiết nguyên từ 1 đến 14, bắt đầu và kết thúc trong cùng một buổi.');
  return { ngayHop: input.ngayHop, tietDau: first, tietCuoi: last };
}

export function validateManualSchedule(input, mode) {
  const slot = validateScheduleSlot(input);
  if (
    mode === 'OFFLINE' &&
    (typeof input.maPhong !== 'string' || !input.maPhong.trim() || input.maPhong.length > 32)
  )
    throw new Error('Chọn một phòng trống trước khi lưu.');
  return { ...slot, maPhong: mode === 'ONLINE' ? null : input.maPhong };
}

export function retryScheduleInput(expanded, from, until) {
  if (!expanded) return {};
  if (!from && !until) throw new Error('Nhập ít nhất một mốc ngày nới rộng.');
  if (
    (from && !validScheduleDate(from)) ||
    (until && !validScheduleDate(until)) ||
    (from && until && from > until)
  )
    throw new Error('Kiểm tra khung ngày nới rộng; ngày kết thúc không trước ngày bắt đầu.');
  return { ...(from ? { tuNgayNoiRong: from } : {}), ...(until ? { denNgayNoiRong: until } : {}) };
}

export function scheduleError(error) {
  if (['TypeError', 'TimeoutError', 'AbortError'].includes(error?.name))
    return 'Mất kết nối hoặc yêu cầu quá thời gian chờ. Đọc lại kết quả trước khi gửi thêm.';
  const messages = {
    PERMISSION_DENIED: 'Bạn chưa được cấp quyền xem hoặc xếp lịch trong ngữ cảnh này.',
    PERMISSION_REVOKED_OR_CHANGED: 'Quyền đã thay đổi hoặc bị thu hồi. Hãy đọc lại quyền trước khi tiếp tục.',
    FEATURE_DISABLED_BY_KILLSWITCH: 'Chức năng này đang bị tắt. Hãy đọc lại quyền trước khi tiếp tục.',
    SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN:
      'Chưa có dữ liệu thời khóa biểu giảng viên cho học kỳ này, chưa thể chạy xếp lịch tự động. Cần chuẩn bị TKB trước khi tiếp tục.',
    SHCN_TRUNG_LICH_GVCN:
      'GVCN trùng lịch giảng dạy hoặc SHCN trong ngày và khoảng tiết đã chọn. Kiểm tra trạng thái GVCN vừa tải lại.',
    SHCN_PHONG_KHONG_KHA_DUNG:
      'Phòng vừa chọn không còn khả dụng hoặc đang bị khóa. Hãy chọn từ danh sách phòng trống mới.',
    VERSION_CONFLICT: 'Dòng lịch vừa được cập nhật ở nơi khác. Tải lại lịch để đối chiếu trước khi lưu.',
    SHCN_DANG_XEP_LICH: 'Đợt đang chạy xếp lịch. Đợi hoàn tất trước khi thay đổi lịch.',
    SHCN_PHAM_VI_LOP_DA_THAY_DOI:
      'Danh sách lớp đã thay đổi theo học kỳ. Hãy chọn và lưu lại nhóm lớp của đợt trước khi xếp lịch.',
    SHCN_KHONG_CO_LOP_LOI: 'Không còn lớp lỗi hoặc chưa xếp phù hợp để chạy lại.',
    STATE_CONFLICT: 'Trạng thái đợt không còn cho phép thay đổi lịch.',
    FORBIDDEN: 'Bạn chưa được cấp quyền thực hiện thao tác xếp lịch này.',
    NOT_FOUND: 'Không tìm thấy lịch hoặc đợt SHCN.',
    DEPENDENCY_UNAVAILABLE: 'Chưa kiểm tra được dữ liệu TKB/phòng hoặc kết nối hệ thống.',
    VALIDATION_ERROR: 'Kiểm tra ngày, khoảng tiết và các trường đã nhập.',
    READBACK_REQUIRED:
      'Yêu cầu đã gửi nhưng chưa đọc đủ kết quả. Đọc lại kết quả trước khi thực hiện thao tác tiếp theo.',
  };
  return (
    messages[error?.code] ??
    error?.message ??
    'Chưa thể hoàn tất yêu cầu. Đọc lại kết quả trước khi gửi thêm.'
  );
}
/** @param {(signal:AbortSignal)=>Promise<any>} read
 * @param {(value:any)=>void} onValue
 * @param {(error:any)=>void} onError
 * @param {{delay?:number,setTimer?:(callback:()=>void,delay:number)=>any,clearTimer?:(timer:any)=>void}} options */
export function startSchedulePolling(read, onValue, onError, options = {}) {
  let stopped = false,
    timer = null,
    controller = null;
  const setTimer = options.setTimer ?? setTimeout,
    clearTimer = options.clearTimer ?? clearTimeout;
  async function next() {
    if (stopped) return;
    controller = new AbortController();
    try {
      const value = await read(controller.signal);
      if (stopped) return;
      onValue(value);
      if (!stopped && isSchedulingActive(value))
        timer = setTimer(() => {
          timer = null;
          void next();
        }, options.delay ?? 2000);
    } catch (error) {
      if (!stopped) onError(error);
    }
  }
  void next();
  return {
    stop() {
      stopped = true;
      if (timer !== null) clearTimer(timer);
      controller?.abort();
    },
  };
}
