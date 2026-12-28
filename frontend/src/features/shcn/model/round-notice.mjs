export function previewKey(notice, dossier) {
  if (
    !notice ||
    !dossier ||
    notice.id !== dossier.id ||
    notice.version !== dossier.version ||
    notice.tepPdfId !== dossier.tepGoc?.id ||
    !dossier.tepGoc.ready ||
    !/^[a-f0-9]{64}$/i.test(dossier.tepGoc.sha256)
  )
    return '';
  return JSON.stringify([
    notice.id,
    notice.version,
    notice.phienBanVanBan,
    notice.tepPdfId,
    dossier.tepGoc.sha256,
    notice.duLieuLichDaThayDoi,
  ]);
}

export function noticeScheduleReady(round) {
  return (
    round.tongSoLop > 0 &&
    round.soLopDaXepLich === round.tongSoLop &&
    round.mauBienBanHopLe === true &&
    round.trangThaiXepLichTongHop !== 'DANG_XEP_LICH'
  );
}

export function canSubmitNotice(round, notice, dossier, caps, preview) {
  return (
    caps?.canSubmit === true &&
    ['NHAP', 'BI_TRA_LAI'].includes(round.trangThai) &&
    notice?.trangThai === 'NHAP' &&
    noticeScheduleReady(round) &&
    !notice.duLieuLichDaThayDoi &&
    !!preview &&
    preview === previewKey(notice, dossier)
  );
}

export function canSelectNoticePage(dossier, page, allowed) {
  return (
    allowed === true &&
    dossier?.trangThai === 'CHO_PHO_PHONG_DUYET_KY' &&
    dossier.choPhepKy === true &&
    dossier.tepGoc?.ready === true &&
    ['TEST', 'PRODUCTION'].includes(dossier.yeuCauKy?.mode) &&
    Number.isInteger(page) &&
    page >= 1 &&
    page <= dossier.soTrangThongBao
  );
}

export function noticeSignBody(dossier, geometry) {
  if (
    !geometry ||
    !canSelectNoticePage(dossier, geometry.page, true) ||
    !['x', 'y', 'width', 'height'].every(k => Number.isFinite(geometry[k])) ||
    geometry.x < 0 ||
    geometry.y < 0 ||
    geometry.width <= 0 ||
    geometry.height <= 0
  )
    throw new Error('Chọn vùng ký hợp lệ trong phần Thông báo.');
  return {
    version: dossier.version,
    soTrang: geometry.page,
    x: geometry.x,
    y: geometry.y,
    width: geometry.width,
    height: geometry.height,
  };
}

export function validateNoticeFile(file) {
  if (!file || !/\.pdf$/i.test(file.name) || file.type !== 'application/pdf' || file.size <= 0)
    throw new Error('Hãy chọn tệp PDF hợp lệ.');
  if (file.size > 10000000) throw new Error('PDF vượt giới hạn 10 MB (10.000.000 byte).');
  return file;
}

export function noticeReason(value) {
  if (typeof value !== 'string' || value.length > 4000 || !value.isWellFormed() || !/[\p{L}]/u.test(value))
    throw new Error('Nhập lý do có chữ, tối đa 4000 ký tự.');
  return value.trim();
}
const messages = {
  PERMISSION_DENIED: 'Bạn chưa được cấp quyền thực hiện thao tác thông báo này.',
  PERMISSION_REVOKED_OR_CHANGED:
    'Quyền đã thay đổi hoặc bị thu hồi. Hãy đọc lại quyền và trạng thái thông báo.',
  FEATURE_DISABLED_BY_KILLSWITCH: 'Chức năng này đang bị tắt. Hãy đọc lại quyền trước khi tiếp tục.',
  SHCN_LICH_DA_THAY_DOI_CAN_GHEP_LAI: 'Lịch họp đã thay đổi. Hãy ghép lại PDF và xem trước trước khi trình.',
  SHCN_LICH_HOP_VUA_THAY_DOI: 'Lịch họp vừa thay đổi trong lúc ghép. Đọc lại lịch và chọn PDF để ghép lại.',
  SHCN_CHUA_DU_LICH_HOP: 'Cần xếp đủ lịch cho tất cả các lớp trước khi ghép và trình.',
  SHCN_CHUA_CO_MAU_BIEN_BAN: 'Cần hoàn tất mẫu biên bản trước khi ghép.',
  SHCN_PDF_VUOT_DUNG_LUONG: 'PDF vượt giới hạn 10 MB (10.000.000 byte). Bản cũ vẫn được giữ.',
  PDF_INVALID: 'Tệp không phải PDF hợp lệ. Bản cũ vẫn được giữ.',
  PDF_ENCRYPTED: 'PDF có mật khẩu hoặc được mã hóa. Hãy chọn PDF không khóa.',
  VERSION_CONFLICT: 'Hồ sơ đã thay đổi. Đã đọc lại dữ liệu; hãy kiểm tra PDF trước khi tiếp tục.',
  SHCN_PHAM_VI_LOP_DA_THAY_DOI:
    'Danh sách lớp đã thay đổi theo học kỳ. Cập nhật nhóm lớp và xếp lại lịch trước khi lập thông báo.',
  STATE_CONFLICT: 'Trạng thái hồ sơ đã thay đổi. Hãy kiểm tra bản mới nhất.',
  SHCN_CAN_DOI_SOAT_KY: 'Chưa rõ kết quả phiên ký. Hãy thử đọc lại hoặc đối soát phiên hiện tại.',
  SHCN_DANG_KY_SO: 'Phiên ký đang xử lý. Hãy đọc lại trạng thái.',
  SIGNING_CONFIGURATION_REQUIRED: 'Chưa có cấu hình ký phù hợp. Liên hệ quản trị để kiểm tra.',
  DEPENDENCY_UNAVAILABLE: 'Dịch vụ chưa sẵn sàng. Thử đọc lại trạng thái trước khi tiếp tục.',
  FORBIDDEN: 'Bạn không có quyền thực hiện thao tác này.',
  NOT_FOUND: 'Không tìm thấy hồ sơ được phép xem.',
  VALIDATION_ERROR: 'Kiểm tra nội dung và vùng ký đã chọn.',
};
export function roundNoticeError(error) {
  return (
    messages[error?.code] ??
    (error?.status === 413
      ? messages.SHCN_PDF_VUOT_DUNG_LUONG
      : error instanceof Error && error.message && !error.status
        ? error.message
        : 'Chưa xác định kết quả thao tác. Thử đọc lại trạng thái; không gửi lại lệnh ký.')
  );
}
/** @param {any} options */
export function createRoundNoticeSession({
  api,
  dotId,
  onChange,
  onRefresh = async () => {},
  setTimer = setTimeout,
  clearTimer = clearTimeout,
}) {
  /** @type {import('../types/round-notices').RoundNoticeState} */
  let state = {
    listing: null,
    dossier: null,
    reading: false,
    busy: false,
    blocked: false,
    error: '',
    epoch: 0,
  };
  let disposed = false,
    writing = false,
    controller = null,
    timer = null,
    sequence = 0;
  const emit = patch => {
    if (!disposed) {
      state = { ...state, ...patch };
      onChange(state);
    }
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
  const active = seq => !disposed && seq === sequence;
  function schedule() {
    stop();
    if (!disposed && !state.blocked && ['queued', 'signing'].includes(state.dossier?.yeuCauKy?.status))
      timer = setTimer(() => {
        timer = null;
        return read(false);
      }, 2200);
  }
  async function read(refresh, internal = false) {
    if (disposed || (!internal && (writing || state.reading))) return false;
    const seq = invalidate(),
      abort = new AbortController();
    controller = abort;
    const oldStatus = state.dossier?.yeuCauKy?.status;
    emit({ reading: true });
    try {
      const listing = await api.list(dotId, abort.signal);
      if (!active(seq)) return false;
      const n = listing.hienHanh,
        dossier = n ? await api.dossier(dotId, n.id, abort.signal) : null;
      if (!active(seq)) return false;
      if (dossier && (dossier.dotId !== dotId || dossier.id !== n.id || dossier.version !== n.version))
        throw Object.assign(new Error(), { code: 'VERSION_CONFLICT', status: 409 });
      if (refresh || (dossier?.yeuCauKy?.status === 'completed' && oldStatus !== 'completed'))
        await onRefresh(abort.signal);
      if (!active(seq)) return false;
      emit({
        listing,
        dossier,
        reading: false,
        blocked: false,
        error: '',
        errorStatus: undefined,
        epoch: state.epoch + 1,
      });
      schedule();
      return true;
    } catch (error) {
      if (active(seq))
        emit({
          reading: false,
          blocked: true,
          error: roundNoticeError(error),
          errorStatus: error?.status,
          ...([401, 403, 404].includes(error?.status) ? { listing: null, dossier: null } : {}),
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
      emit({ error: roundNoticeError(error) });
      return false;
    }
    writing = true;
    invalidate();
    emit({ busy: true, error: '' });
    try {
      await send(body);
      if (disposed) return false;
      return await read(true, true);
    } catch (error) {
      if (disposed) return false;
      await read(true, true);
      if (!disposed) {
        const uncertain = !error?.status || error.status >= 500;
        emit({
          blocked: state.blocked || uncertain,
          error: roundNoticeError(error),
          errorStatus: error?.status,
          epoch: state.epoch + 1,
        });
        if (uncertain) stop();
      }
      return false;
    } finally {
      writing = false;
      emit({ busy: false });
    }
  }
  const current = () => {
    if (!state.listing?.hienHanh || !state.dossier) throw new Error('Hãy đọc lại hồ sơ mới nhất.');
    return state.listing.hienHanh;
  };
  const capability = name => {
    if (state.listing?.[name] !== true) throw Object.assign(new Error(), { code: 'FORBIDDEN' });
  };
  return {
    getState: () => state,
    start: () => read(false),
    readLatest: () => read(true),
    upload: file =>
      write(
        () => {
          capability('canPrepare');
          return validateNoticeFile(file);
        },
        value => api.upload(dotId, value)
      ),
    submit: key =>
      write(
        () => {
          capability('canSubmit');
          const n = current();
          if (!key || key !== previewKey(n, state.dossier) || n.duLieuLichDaThayDoi || n.trangThai !== 'NHAP')
            throw new Error('Hãy xem trước PDF mới nhất trước khi trình.');
          return { version: n.version, daXemTruocPdf: true };
        },
        body => api.submit(dotId, current().id, body)
      ),
    remove: () =>
      write(
        () => {
          capability('canPrepare');
          const n = current();
          if (n.trangThai !== 'NHAP') throw new Error('Chỉ được xóa bản nháp.');
          return n;
        },
        n => api.remove(dotId, n.id, n.version)
      ),
    sign: (box, key) =>
      write(
        () => {
          capability('canApproveSign');
          if (!key || key !== previewKey(current(), state.dossier))
            throw new Error('PDF đã thay đổi. Hãy chọn lại vùng ký.');
          return noticeSignBody(state.dossier, box);
        },
        body => api.sign(dotId, current().id, body)
      ),
    returnNotice: reason =>
      write(
        () => {
          capability('canApproveSign');
          if (!state.dossier?.choPhepTraLai) throw new Error('Hồ sơ hiện không cho phép trả lại.');
          return { version: current().version, lyDo: noticeReason(reason) };
        },
        body => api.returnNotice(dotId, current().id, body)
      ),
    reconcile: reason =>
      write(
        () => {
          capability('canApproveSign');
          if (!state.dossier?.choPhepDoiSoat) throw new Error('Hồ sơ hiện không cho phép đối soát.');
          return { version: current().version, lyDo: noticeReason(reason) };
        },
        body => api.reconcile(dotId, current().id, body)
      ),
    dispose: () => {
      disposed = true;
      invalidate();
    },
  };
}
