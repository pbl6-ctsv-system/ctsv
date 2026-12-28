/** BGH signing policy. Permissions and files come exclusively from the authorized dossier. */
export function canPlaceBghSignatureBox(dossier, { busy = false, blocked = false, original = true } = {}) {
  const request = dossier?.yeuCauKy;
  return (
    !busy &&
    !blocked &&
    original &&
    dossier?.trangThai === 'CHO_BGH_KY' &&
    dossier?.tepGoc?.ready === true &&
    request?.canSign === true &&
    request.status === 'prepared' &&
    request.step?.status === 'waiting' &&
    ['TEST', 'PRODUCTION'].includes(request.mode)
  );
}

export function isSigningWorking(dossier) {
  return ['queued', 'signing'].includes(dossier?.yeuCauKy?.status);
}

export function isBghSigningComplete(dossier) {
  return (
    ['CO_HIEU_LUC', 'DA_THAY_THE'].includes(dossier?.trangThai) &&
    dossier?.yeuCauKy?.status === 'completed' &&
    dossier?.tepDaKy?.ready === true
  );
}

export function canReconcileBghSigning(dossier) {
  return (
    dossier?.trangThai === 'CHO_BGH_KY' &&
    dossier?.yeuCauKy?.canReconcile === true &&
    !isSigningWorking(dossier)
  );
}

export function dossierSelectionKey(dossier) {
  const r = dossier?.yeuCauKy,
    f = dossier?.tepGoc;
  return JSON.stringify([
    dossier?.id,
    dossier?.version,
    dossier?.trangThai,
    f?.id,
    f?.sha256,
    f?.ready,
    r?.id,
    r?.mode,
    r?.status,
    r?.step?.status,
    r?.canSign,
    r?.canReconcile,
  ]);
}

export function signingBody(dossier, box) {
  if (!canPlaceBghSignatureBox(dossier))
    throw new Error('Hồ sơ không còn cho phép ký số. Hãy đọc lại trạng thái.');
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
    throw new Error('Hãy chọn một vùng ký hợp lệ trên PDF.');
  return {
    expectedVersion: dossier.version,
    geometry: { page: box.page, x: box.x, y: box.y, width: box.width, height: box.height },
  };
}

export function reconciliationBody(dossier, reason) {
  if (!canReconcileBghSigning(dossier))
    throw new Error('Hệ thống chưa cho phép đối soát hồ sơ này. Hãy đọc lại trạng thái.');
  if (typeof reason !== 'string' || !reason.trim()) throw new Error('Hãy nhập lý do đối soát.');
  if (reason.length > 4000) throw new Error('Lý do đối soát không được vượt quá 4000 ký tự.');
  return { expectedVersion: dossier.version, reason };
}
const errors = {
  SIGNING_CONFIGURATION_REQUIRED:
    'Dịch vụ ký số chưa được cấu hình cho BGH. Bản tổng hợp vẫn chờ BGH ký. Hãy liên hệ quản trị và đọc lại dữ liệu trước khi tiếp tục.',
  CA_CERTIFICATE_SELECTION_REQUIRED:
    'Chưa xác định được duy nhất một chứng thư số sẵn sàng. Hãy kiểm tra chứng thư với quản trị và đối soát nếu hệ thống cho phép.',
  CA_CERTIFICATE_NOT_READY:
    'Chứng thư số chưa sẵn sàng hoặc đã hết hiệu lực. Hãy kiểm tra với quản trị và đối soát nếu được phép.',
  CA_BINDING_INVALID:
    'Thông tin người ký chưa khớp với chứng thư CA. Hãy liên hệ quản trị để kiểm tra trước khi đối soát.',
  CA_NOT_CONFIGURED:
    'Chưa kết nối được dịch vụ CA DUT. Bản tổng hợp chưa có hiệu lực; hãy liên hệ quản trị và đọc lại trạng thái.',
  SIGNING_RESULT_UNKNOWN:
    'Chưa xác định được kết quả gửi ký. Không ký lại khi chưa có kết luận. Hãy đọc lại trạng thái; chỉ đối soát khi hệ thống cho phép.',
  CA_TIMEOUT:
    'Dịch vụ ký số chưa phản hồi kịp thời. Không ký lại khi kết quả chưa rõ. Hãy đọc lại trạng thái và đối soát nếu được phép.',
  CA_SIGNED_HASH_MISMATCH:
    'PDF nhận về chưa khớp thông tin toàn vẹn. Bản tổng hợp chưa được kích hoạt hiệu lực. Hãy đối soát nếu hệ thống cho phép.',
  CA_REVISION_MISMATCH:
    'Bản PDF nhận về chưa bảo toàn nội dung gốc. Hiệu lực chưa được kích hoạt. Hãy liên hệ quản trị và đối soát nếu được phép.',
  CA_CRYPTO_NOT_VERIFIED:
    'Chữ ký trên PDF chưa được xác minh thành công. Bản tổng hợp chưa được kích hoạt hiệu lực. Hãy đối soát nếu được phép.',
  STORAGE_UNAVAILABLE:
    'Chưa tải hoặc lưu được PDF tại CTSV. Hiệu lực chưa được kích hoạt. Hãy đọc lại trạng thái và đối soát nếu được phép.',
  SIGNING_AUTHORIZATION_REVOKED:
    'Quyền ký của người xác nhận không còn hiệu lực. Hệ thống đã dừng xử lý; hãy đọc lại quyền và trạng thái trước khi tiếp tục.',
  SIGNING_NOT_READY: 'Hồ sơ không còn ở bước có thể ký. Hãy đọc lại dữ liệu mới nhất.',
  SIGNING_STEP_NOT_READY: 'Bước ký đã thay đổi. Hãy đọc lại trạng thái trước khi tiếp tục.',
  SIGNING_LEASE_LOST:
    'Lượt xử lý đã được chuyển sang tiến trình khác. Hãy đọc lại trạng thái, không gửi lại lệnh ký.',
  RECONCILIATION_UNAVAILABLE:
    'Chưa đủ điều kiện đối soát tự động. Hãy đọc lại trạng thái hoặc liên hệ quản trị; không gửi lại lệnh ký.',
  VERSION_CONFLICT: 'Bản PDF hoặc dữ liệu đã thay đổi. Hãy bấm Đọc lại dữ liệu mới nhất và chọn lại vùng ký.',
  FILE_NOT_READY: 'Tài liệu PDF chưa sẵn sàng. Hãy đọc lại trạng thái trước khi chọn vùng ký.',
  VALIDATION_ERROR: 'Vùng ký hoặc nội dung chưa hợp lệ. Hãy kiểm tra các trường được đánh dấu.',
  FORBIDDEN:
    'Bạn không còn quyền thực hiện thao tác này. Hãy đọc lại trạng thái để kiểm tra quyền hiện hành.',
  NOT_FOUND: 'Không tìm thấy hồ sơ ký hoặc bạn không có quyền xem hồ sơ này.',
  UNAUTHENTICATED: 'Phiên đăng nhập đã hết hiệu lực. Vui lòng đăng nhập lại.',
  TOKEN_REVOKED: 'Phiên đăng nhập đã bị thu hồi. Vui lòng đăng nhập lại.',
  DEPENDENCY_UNAVAILABLE: 'Dịch vụ tạm thời chưa sẵn sàng. Hãy bấm Đọc lại trạng thái trước khi tiếp tục.',
  SIGNING_INTERNAL_ERROR: 'Chưa hoàn tất xử lý ký số. Hãy đọc lại trạng thái và đối soát nếu được phép.',
};
export function caErrorMessage(error) {
  const code = typeof error === 'string' ? error : error?.code;
  if (!code) return 'Kết nối gián đoạn — hãy bấm Đọc lại trạng thái trước khi thao tác tiếp.';
  return (
    errors[code] ??
    'Chưa hoàn tất xử lý ký số. Hãy đọc lại trạng thái; không gửi lại lệnh ký khi kết quả chưa rõ.'
  );
}

export function signingStatusLabel(dossier) {
  return (
    {
      prepared: 'Chờ BGH xác nhận ký',
      queued: 'Đã tiếp nhận yêu cầu ký',
      signing: 'Đang ký số, xác minh và lưu PDF',
      completed: 'Đã lưu PDF có chữ ký số',
      failed: 'Ký số chưa hoàn tất',
      unknown: 'Chưa xác định kết quả ký',
    }[dossier?.yeuCauKy?.status] ?? 'Hồ sơ ký chưa sẵn sàng'
  );
}

export function signingHistoryLabel(action) {
  return (
    {
      SHCN_TONG_HOP_CREATE_DRAFT: 'Tạo bản tổng hợp',
      SHCN_TONG_HOP_UPDATE_DRAFT: 'Cập nhật bản nháp',
      SHCN_TONG_HOP_SYNC_FACULTIES: 'Đồng bộ nguồn Khoa',
      SHCN_TONG_HOP_PREVIEW_PDF: 'Tạo PDF xem trước',
      SHCN_TONG_HOP_SUBMIT_DEPUTY: 'Trình Phó phòng xác nhận',
      SHCN_TONG_HOP_DEPUTY_CONFIRM: 'Phó phòng xác nhận trình BGH',
      SHCN_TONG_HOP_DEPUTY_RETURN: 'Phó phòng trả lại',
      SHCN_TONG_HOP_BGH_SIGN_CONFIRM: 'BGH xác nhận gửi ký số',
      SHCN_TONG_HOP_BGH_SIGN_COMPLETED: 'Hoàn tất ký số và kích hoạt hiệu lực',
      SHCN_TONG_HOP_BGH_SIGN_RECONCILE: 'Đối soát kết quả ký số',
    }[action] ?? 'Cập nhật hồ sơ phân công'
  );
}

/** One resource per mounted dossier. Owns its GET, timer and write latch; never retries a command.
 * @param {{api:import('../api/consolidated-assignments').ConsolidatedAssignmentsApi,id:string,onChange?:(state:import('../types/bgh-signing').BghSigningState)=>void,onRefresh?:()=>Promise<unknown>,setTimer?:(callback:()=>unknown,delay:number)=>any,clearTimer?:(handle:any)=>void}} options
 */
export function createBghSigningSession({
  api,
  id,
  onChange = () => {},
  onRefresh = async () => {},
  setTimer = (fn, ms) => setTimeout(fn, ms),
  clearTimer = handle => clearTimeout(handle),
}) {
  /** @type {import('../types/bgh-signing').BghSigningState} */
  let state = {
    dossier: null,
    reading: false,
    busy: false,
    blocked: false,
    synced: false,
    error: '',
    fields: [],
  };
  let disposed = false,
    writing = false,
    sequence = 0,
    controller = null,
    timer = null,
    completedKey = '';
  const emit = patch => {
    if (disposed) return;
    state = { ...state, ...patch };
    onChange(state);
  };
  function stop() {
    if (timer !== null) {
      clearTimer(timer);
      timer = null;
    }
  }
  function invalidate() {
    stop();
    controller?.abort();
    controller = null;
    return ++sequence;
  }
  const active = (seq, signal) => !disposed && seq === sequence && !signal?.aborted;
  function schedule() {
    stop();
    if (!disposed && !writing && !state.blocked && isSigningWorking(state.dossier))
      timer = setTimer(() => {
        timer = null;
        return read(false);
      }, 2200);
  }
  function checked(value) {
    if (!value || value.id !== id || typeof value.version !== 'string')
      throw new Error('Invalid signing dossier');
    return value;
  }
  async function read(manual) {
    if (disposed || writing || state.reading) return false;
    const seq = invalidate(),
      abort = new AbortController();
    controller = abort;
    emit({ reading: true, error: '', errorCode: undefined, errorStatus: undefined, fields: [] });
    try {
      const value = checked(await api.signingDossier(id, abort.signal));
      if (!active(seq, abort.signal)) return false;
      const key = dossierSelectionKey(value),
        finished = isBghSigningComplete(value) && key !== completedKey;
      if (manual || finished) await onRefresh();
      if (!active(seq, abort.signal)) return false;
      if (finished) completedKey = key;
      emit({
        dossier: value,
        reading: false,
        blocked: false,
        synced: true,
        error: '',
        errorCode: undefined,
        errorStatus: undefined,
      });
      schedule();
      return true;
    } catch (error) {
      if (active(seq, abort.signal))
        emit({
          reading: false,
          blocked: true,
          synced: false,
          error: caErrorMessage(error),
          errorCode: error?.code,
          errorStatus: error?.status,
          errorSource: manual ? 'read' : 'poll',
          fields: error?.fields ?? [],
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
      emit({ error: error.message, errorCode: error.code, blocked: error.code === 'VERSION_CONFLICT' });
      return false;
    }
    writing = true;
    const seq = invalidate();
    emit({ busy: true, error: '', errorCode: undefined, errorStatus: undefined, fields: [] });
    let accepted = false;
    try {
      const value = checked(await send(body));
      if (!active(seq)) return false;
      accepted = true;
      emit({ dossier: value, synced: false });
      await onRefresh();
      if (!active(seq)) return false;
      emit({ busy: false, blocked: false, synced: true });
      writing = false;
      schedule();
      return true;
    } catch (error) {
      if (active(seq))
        emit({
          busy: false,
          blocked:
            accepted || !error?.status || error.status >= 500 || [401, 403, 404, 409].includes(error.status),
          synced: false,
          error: accepted
            ? 'Yêu cầu đã được tiếp nhận nhưng chưa đọc đủ dữ liệu mới. Hãy bấm Đọc lại trạng thái trước khi tiếp tục.'
            : caErrorMessage(error),
          errorCode: error?.code,
          errorStatus: error?.status,
          errorSource: 'write',
          fields: error?.fields ?? [],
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
    sign: (geometry, key) =>
      write(
        () => {
          if (key !== dossierSelectionKey(state.dossier))
            throw Object.assign(new Error(errors.VERSION_CONFLICT), { code: 'VERSION_CONFLICT' });
          return signingBody(state.dossier, geometry);
        },
        body => api.signPdf(id, body)
      ),
    reconcile: reason =>
      write(
        () => reconciliationBody(state.dossier, reason),
        body => api.reconcileSigning(id, body)
      ),
    clearError: () => {
      if (!state.blocked && !writing) emit({ error: '', errorCode: undefined, fields: [] });
    },
    dispose: () => {
      disposed = true;
      invalidate();
    },
  };
}
