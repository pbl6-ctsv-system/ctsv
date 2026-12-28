import { roundError } from './round.mjs';
export function canPublishRound(round, canPublish) {
  return canPublish === true && round?.trangThai === 'DA_DUYET_KY';
}

export function hasBlockingRecipientIssues(check) {
  return (check?.lopLoi ?? []).some(row => row.thieuTaiKhoanGvcn || row.trungLopTruong);
}

export function publishError(error) {
  const messages = {
    SHCN_PHAM_VI_LOP_DA_THAY_DOI:
      'Danh sách lớp đã ký khác danh sách đủ điều kiện của học kỳ. Giữ nguyên đợt đã ký và lập đợt mới với các nhóm lớp hiện tại.',
    SHCN_THIEU_TAI_KHOAN_PHAT_HANH:
      'Có lớp thiếu tài khoản GVCN hoặc có nhiều Lớp trưởng. Kiểm tra danh sách bên dưới.',
    SHCN_DOT_DA_PHAT_HANH: 'Đợt đã được phát hành. Đọc lại kết quả để đối chiếu.',
    SHCN_CHUA_DU_LICH_HOP: 'Cần xếp đủ lịch hợp lệ cho tất cả lớp.',
    SHCN_CHUA_CO_MAU_BIEN_BAN: 'Mẫu biên bản chưa hợp lệ.',
    SHCN_THONG_BAO_CHUA_DUYET_KY: 'Thông báo chưa hoàn tất duyệt và ký số.',
    STATE_CONFLICT: 'Trạng thái đợt đã thay đổi. Kiểm tra lại trước khi phát hành.',
  };
  if (!error?.status && !error?.code)
    return 'Kết nối bị gián đoạn. Hãy kiểm tra lại kết quả trước khi tiếp tục.';
  return messages[error?.code] ?? roundError(error);
}
/** No automatic write retries. A failed/lost write must be reconciled with fresh reads. */
export function createPublishSession({ api, dotId, onChange, onPublished }) {
  let state = {
      check: null,
      reading: false,
      busy: false,
      error: '',
      forbidden: false,
      blocked: false,
      complete: false,
      published: false,
    },
    disposed = false,
    controller = null;
  const update = patch => {
    if (!disposed) {
      state = { ...state, ...patch };
      onChange(state);
    }
  };
  async function finish() {
    await onPublished();
    update({ complete: true, blocked: true, error: '' });
  }
  async function read() {
    if (disposed || state.busy || state.reading || state.complete || state.forbidden) return;
    controller = new AbortController();
    update({ reading: true, check: null, error: '', blocked: true });
    try {
      if (state.published) {
        await finish();
        return;
      }
      const check = await api.check(dotId, controller.signal);
      if (disposed) return;
      if (check.dotId !== dotId) throw new Error('Dữ liệu kiểm tra không khớp đợt đang mở.');
      update({ check, blocked: false });
      if (check.trangThai === 'DA_PHAT_HANH') {
        update({ published: true, blocked: true });
        await finish();
      }
    } catch (error) {
      if (!disposed)
        update({
          error: publishError(error),
          blocked: true,
          forbidden: error?.status === 403 || error?.status === 401,
        });
    } finally {
      update({ reading: false });
    }
  }
  async function publish() {
    if (
      disposed ||
      state.busy ||
      state.reading ||
      state.blocked ||
      state.published ||
      !canPublishRound(state.check, true) ||
      state.check?.duocPhatHanh !== true ||
      hasBlockingRecipientIssues(state.check)
    )
      return false;
    const version = state.check.version;
    update({ busy: true, error: '', blocked: true });
    try {
      await api.publish(dotId, version);
      if (disposed) return false;
      update({ published: true });
      await finish();
      return true;
    } catch (error) {
      if (disposed) return false;
      const forbidden = error?.status === 403 || error?.status === 401;
      update({ error: publishError(error), forbidden, ...(forbidden ? { check: null } : {}) });
      // AuthClient deliberately does not expose arbitrary ProblemDetail extensions.
      // GET the authoritative class issues after 409 instead of altering shared Auth.
      if (error?.status === 409 && !state.published) {
        try {
          const check = await api.check(dotId);
          if (check.dotId === dotId) update({ check });
        } catch {
          /* Keep blocked and the original error until an explicit read succeeds. */
        }
      }
      return false;
    } finally {
      update({ busy: false });
    }
  }
  return {
    getState: () => state,
    read,
    publish,
    dispose() {
      disposed = true;
      controller?.abort();
    },
  };
}
