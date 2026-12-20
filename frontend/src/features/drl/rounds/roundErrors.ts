import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import { SYNC_GATE_CODES, SYNC_GATE_MESSAGES } from '../shared/formErrors';
import { extractFieldErrors, requestErrorMessage } from '../shared/format';
import { normalizeNetworkError } from '../shared/useDrlRead';

const ROUND_MESSAGES: Record<string, string> = {
  DRL_ROUND_CODE_EXISTS: 'Chưa thể tạo mã đợt. Vui lòng thử lại.',
  DRL_ROUND_TITLE_EXISTS: 'Tên đợt đã được sử dụng trong học kỳ này.',
  DRL_ROUND_DELETE_FORBIDDEN: 'Không thể xóa đợt đã phát sinh dữ liệu. Hãy tải lại đợt để kiểm tra.',
  DRL_UNPUBLISHED_ROUND_EXISTS: 'Học kỳ này đang có đợt ĐRL chưa công bố. Chỉ lập đợt mới sau khi đợt trước đã công bố.',
  DRL_SEMESTER_NOT_ELIGIBLE: 'Chỉ được lập đợt đánh giá cho học kỳ chính (học kỳ I hoặc học kỳ II).',
  DRL_SEMESTER_NOT_PRESENT: 'Học kỳ đã chọn không còn hiện diện trong dữ liệu đồng bộ hiện hành.',
  DRL_FORM_IMMUTABLE: 'Biểu mẫu được chọn chưa niêm phong hoặc đã bị khóa.',
  DRL_ROUND_RATING_SCALE_INVALID: 'Ngưỡng xếp loại của biểu mẫu không hợp lệ để lập đợt.',
  DRL_ROUND_CHANGE_FORBIDDEN: 'Trạng thái hiện tại của đợt không cho phép thực hiện thao tác này.',
  DRL_CLASS_RESULT_LOCKED: 'Lớp đã chốt điểm hoặc đã lập hồ sơ, không thể thay đổi hạn tự đánh giá.',
  DRL_PERSONAL_DEADLINE_CONFLICT: 'Thời điểm gửi lên xung đột với lịch chung hoặc hạn gia hạn cá nhân đang hiệu lực.',
  DRL_NO_CHANGE: 'Các giá trị gửi lên trùng với dữ liệu hiện tại.',
  ...SYNC_GATE_MESSAGES,
};

/** Multi-cause DRL business conflict codes where backend returns safe, specific Vietnamese detail. */
const DETAIL_AWARE_DRL_CODES = new Set([
  'DRL_PERSONAL_DEADLINE_CONFLICT',
  'DRL_ROUND_CHANGE_FORBIDDEN',
]);

export interface ParsedWriteError {
  message: string;
  fields: Record<string, string>;
  stale: boolean;
  uncertain: boolean;
}

function roundErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (DETAIL_AWARE_DRL_CODES.has(error.code) && error.detail && error.detail.trim()) {
      return error.detail.trim();
    }
    if (Object.hasOwn(ROUND_MESSAGES, error.code)) {
      return ROUND_MESSAGES[error.code];
    }
    return errorMessage(error);
  }
  return normalizeNetworkError(error, 'Không thể hoàn tất thao tác. Vui lòng thử lại.').message;
}

export function parseRoundWriteError(
  error: unknown,
  renderedFields: ReadonlySet<string>,
  allowUncertainIdempotency = false,
): ParsedWriteError {
  if (!(error instanceof ApiError)) {
    return {
      message: normalizeNetworkError(error, 'Không thể kết nối với máy chủ.').message,
      fields: {},
      stale: false,
      uncertain: allowUncertainIdempotency,
    };
  }
  const uncertain = allowUncertainIdempotency
    && !SYNC_GATE_CODES.has(error.code)
    && (
      error.status >= 500
      || error.status === 408
      || error.code === 'IDEMPOTENCY_IN_PROGRESS'
      || (error.status === 409 && error.code === 'REQUEST_FAILED')
    );
  const allFields = extractFieldErrors(error);
  const fields: Record<string, string> = {};
  const unmapped: string[] = [];
  for (const [path, detail] of Object.entries(allFields)) {
    if (renderedFields.has(path)) {
      fields[path] = detail;
    } else {
      unmapped.push(detail);
    }
  }

  let message = roundErrorMessage(error);
  if (error.code === 'DRL_ROUND_TITLE_EXISTS' && renderedFields.has('title')) fields.title = message;
  if (error.code === 'DRL_UNPUBLISHED_ROUND_EXISTS' && renderedFields.has('semesterId')) fields.semesterId = message;
  if (error.code === 'VALIDATION_ERROR') {
    message = requestErrorMessage(error)
      ?? (Object.keys(fields).length === 0 ? unmapped[0] : undefined)
      ?? message;
  }

  return {
    message,
    fields,
    stale: error.status === 412 || error.code === 'DRL_ROUND_DELETE_FORBIDDEN'
      || error.status === 428
      || error.code === 'ETAG_MISMATCH'
      || error.code === 'PRECONDITION_REQUIRED'
      || error.code === 'INVALID_PRECONDITION_HEADER',
    uncertain,
  };
}
