import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { SYNC_GATE_CODES, SYNC_GATE_MESSAGES } from '../shared/formErrors';
import { extractFieldErrors, requestErrorMessage } from '../shared/format';
import { normalizeNetworkError } from '../shared/useDrlRead';

const ROSTER_MESSAGES: Record<string, string> = {
  DRL_ROUND_CHANGE_FORBIDDEN: 'Đợt đã thay đổi trạng thái. Tải lại thông tin đợt sẽ bỏ các chỉnh sửa danh sách chưa lưu.',
  DRL_PUBLISHED_ROSTER_LOCKED: 'Đợt đã công bố — danh sách xét đã khóa vĩnh viễn, chỉ có thể tra cứu.',
  DRL_ROSTER_WINDOW_CLOSED: 'Đã qua hạn tự đánh giá chung của đợt — không thể bổ sung thêm sinh viên.',
  DRL_SEMESTER_NOT_PRESENT: 'Học kỳ của đợt không còn hiện diện trong dữ liệu đồng bộ hiện hành.',
  DRL_ROSTER_BUSY: 'Một yêu cầu lưu danh sách khác đang được xử lý. Hãy kiểm tra biên nhận hoặc thử lại.',
  DRL_ROSTER_SCOPE_CHANGED: 'Phạm vi Khoa, lớp hoặc phân công vừa thay đổi. Hãy kiểm tra lại trước khi lưu.',
  ETAG_MISMATCH: 'Danh sách xét hoặc phân công vừa thay đổi. Hãy tải lại danh sách và kiểm tra trước khi lưu.',
  DRL_CLASS_RESULT_LOCKED: 'Một hoặc nhiều lớp trong lựa chọn đã chốt điểm hoặc lập hồ sơ, không thể bổ sung thêm sinh viên.',
  DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER: 'Có sinh viên đã tồn tại phiếu ĐRL ở một đợt khác trong cùng học kỳ.',
  DRL_ROSTER_ASSIGNMENT_REQUIRED: 'Đợt đang mở bắt buộc phân công đủ Lớp trưởng, GVCN và Đại diện Khoa cho các phạm vi mới.',
  DRL_ROSTER_ASSIGNMENT_INVALID: 'Thông tin phân công không hợp lệ hoặc người được chọn không thuộc phạm vi tương ứng.',
  IDEMPOTENCY_IN_PROGRESS: 'Yêu cầu lưu danh sách đang được máy chủ xử lý. Hãy kiểm tra biên nhận hoặc thử lại sau giây lát.',
  IDEMPOTENCY_KEY_REUSED: 'Mã chống trùng yêu cầu đã được dùng cho một lựa chọn khác. Hãy kiểm tra lại danh sách và gửi yêu cầu mới.',
  PAYLOAD_TOO_LARGE: 'Danh sách gửi lên vượt giới hạn 4 MiB. Hãy thu hẹp bộ lọc hoặc chia nhỏ lượt bổ sung.',
  ...SYNC_GATE_MESSAGES,
};

export interface ParsedRosterError {
  code: string | null;
  message: string;
  fields: Record<string, string>;
  uncertain: boolean;
  stale: boolean;
  scopeChanged: boolean;
  windowClosed: boolean;
}

export function isRosterWindowClosedError(error: unknown): boolean {
  return error instanceof ApiError
    && (error.code === 'DRL_ROSTER_WINDOW_CLOSED' || error.code === 'DRL_PUBLISHED_ROSTER_LOCKED');
}

export function rosterErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.code === 'VALIDATION_ERROR') {
      const requestMsg = requestErrorMessage(error);
      if (requestMsg) {
        return requestMsg;
      }
    }
    if (Object.hasOwn(ROSTER_MESSAGES, error.code)) {
      return ROSTER_MESSAGES[error.code];
    }
    return errorMessage(error);
  }
  return normalizeNetworkError(error, 'Không thể hoàn tất thao tác danh sách xét. Vui lòng thử lại.').message;
}

export function parseRosterWriteError(error: unknown, allowUncertain = true): ParsedRosterError {
  if (!(error instanceof ApiError)) {
    return {
      code: null,
      message: normalizeNetworkError(error, 'Mất kết nối với máy chủ — chưa rõ yêu cầu đã lưu hay chưa.').message,
      fields: {},
      uncertain: allowUncertain,
      stale: false,
      scopeChanged: false,
      windowClosed: false,
    };
  }
  const uncertain = allowUncertain
    && !SYNC_GATE_CODES.has(error.code)
    && (
      error.status >= 500
      || error.status === 408
      || error.code === 'IDEMPOTENCY_IN_PROGRESS'
      || error.code === 'DRL_ROSTER_BUSY'
      || (error.status === 409 && error.code === 'REQUEST_FAILED')
    );
  const fields = extractFieldErrors(error);
  return {
    code: error.code,
    message: rosterErrorMessage(error),
    fields,
    uncertain,
    stale: error.status === 412,
    scopeChanged: error.code === 'DRL_ROSTER_SCOPE_CHANGED',
    windowClosed: isRosterWindowClosedError(error),
  };
}
