import { errorMessage } from '../../../shared/api/error-message';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type {
  AssignmentBlockReason,
  AssignmentIssue,
  AssignmentOverview,
} from '../api/assignments';
import { SYNC_GATE_CODES, SYNC_GATE_MESSAGES } from './formErrors';
import { extractFieldErrors, requestErrorMessage } from './format';
import { normalizeNetworkError } from './useDrlRead';

const ASSIGNMENT_MESSAGES: Record<string, string> = {
  DRL_ROUND_SELF_DEADLINE_PASSED: 'Đã hết thời gian tự đánh giá. Hãy điều chỉnh lịch trước khi mở đợt.',
  ETAG_MISMATCH: 'Dữ liệu phân công vừa thay đổi ở nơi khác. Hãy tải lại phiên bản mới nhất trước khi lưu.',
  PRECONDITION_REQUIRED: 'Thiếu thông tin phiên bản. Hãy tải lại phân công trước khi lưu.',
  INVALID_PRECONDITION_HEADER: 'Phiên bản không hợp lệ. Hãy tải lại phân công trước khi lưu.',
  DRL_ROSTER_SCOPE_CHANGED: 'Khoa quản lý của lớp đánh giá vừa thay đổi hoặc không còn hoạt động trong dữ liệu Đào tạo. Hãy tải lại để kiểm tra.',
  DRL_PUBLISHED_ROSTER_LOCKED: 'Đợt đánh giá đã công bố — toàn bộ phân công đã khóa vĩnh viễn.',
  DRL_SEMESTER_NOT_PRESENT: 'Học kỳ của đợt không còn hiện diện trong dữ liệu đồng bộ hiện hành.',
  DRL_ROUND_EMPTY: 'Đợt đánh giá chưa có sinh viên nào trong danh sách xét. Cần bổ sung ít nhất một sinh viên trước khi mở đợt.',
  DRL_NO_CHANGE: 'Phân công gửi lên trùng với dữ liệu hiện tại, không có thay đổi nào để lưu.',
  DRL_ROSTER_ASSIGNMENT_REQUIRED: 'Còn vị trí phân công bắt buộc chưa được điền đầy đủ.',
  DRL_ROSTER_ASSIGNMENT_INVALID: 'Người được chọn không hợp lệ hoặc không thuộc phạm vi phân công tương ứng.',
  DRL_ROUND_CHANGE_FORBIDDEN: 'Trạng thái hiện tại của đợt không cho phép thực hiện thao tác này.',
  PAYLOAD_TOO_LARGE: 'Dữ liệu gửi lên vượt giới hạn cho phép (16 KiB).',
  ...SYNC_GATE_MESSAGES,
};

const FIELD_ROLE_LABELS: Record<string, string> = {
  leaderStudentId: 'Lớp trưởng',
  advisorStaffId: 'Giáo viên chủ nhiệm',
  representativeStaffId: 'Đại diện Khoa',
};

export interface AssignmentErrorItem {
  field: string;
  label: string;
  message: string;
}

export interface ParsedAssignmentError {
  code: string | null;
  message: string;
  fields: Record<string, string>;
  issues: AssignmentErrorItem[];
  stale: boolean;
  blocked: boolean;
  scopeChanged: boolean;
  reloadSuggested: boolean;
}

export function blockedReasonLabel(reason: AssignmentBlockReason): string {
  return reason === 'SIGNED' ? 'Đã khóa ký' : 'Chờ xác minh ký số';
}

export function blockedReasonSentence(reason: AssignmentBlockReason, roleLabel: string): string {
  if (reason === 'SIGNED') {
    return `Không thể thay ${roleLabel} vì hồ sơ hoặc bước tương ứng đã xác nhận/ký số.`;
  }
  return `Không thể thay ${roleLabel} vì đang có văn bản chờ xác minh trạng thái ký số.`;
}

export function issueLabel(issue: AssignmentIssue): string {
  if (issue === 'MISSING') {
    return 'Chưa phân công';
  }
  if (issue === 'INVALID') {
    return 'Không hợp lệ';
  }
  return 'Lệch Khoa quản lý';
}

function resolvePrefixedFieldLabel(field: string, overview?: AssignmentOverview): string | null {
  const classMatch = field.match(/^classAssignments\.([1-9][0-9]*)\.(leaderStudentId|advisorStaffId)$/);
  if (classMatch) {
    const [, evalClassId, roleField] = classMatch;
    const roleLabel = FIELD_ROLE_LABELS[roleField] ?? roleField;
    const matched = overview?.classScopes.find(cls => cls.evaluationClassId === evalClassId);
    const classLabel = matched?.name ? `Lớp ${matched.name}` : `Lớp #${evalClassId}`;
    return `${classLabel} — ${roleLabel}`;
  }

  const facultyMatch = field.match(/^facultyAssignments\.([1-9][0-9]*)\.(representativeStaffId)$/);
  if (facultyMatch) {
    const [, facultyId, roleField] = facultyMatch;
    const roleLabel = FIELD_ROLE_LABELS[roleField] ?? roleField;
    const matched = overview?.facultyScopes.find(fac => fac.facultyId === facultyId);
    const facultyLabel = matched?.name ?? `Khoa #${facultyId}`;
    return `${facultyLabel} — ${roleLabel}`;
  }

  return null;
}

function formatReassignmentBlocked(error: ApiError): { message: string; fields: Record<string, string> } {
  const fields: Record<string, string> = {};
  const messages: string[] = [];

  for (const item of error.fieldErrors) {
    if (item.field) {
      const roleLabel = FIELD_ROLE_LABELS[item.field] ?? 'người phụ trách';
      const msg = item.code === 'SIGNED' || item.code === 'SIGNING_UNVERIFIED'
        ? blockedReasonSentence(item.code, roleLabel)
        : (item.message || `Không thể thay ${roleLabel} do trạng thái ký hồ sơ hiện tại.`);
      fields[item.field] = msg;
      messages.push(msg);
    }
  }

  return {
    message: messages[0] ?? 'Không thể thay người phụ trách do trạng thái xác nhận hoặc ký số hồ sơ.',
    fields,
  };
}

export function assignmentErrorMessage(error: unknown): string {
  if (error instanceof ApiError) {
    if (error.code === 'DRL_REASSIGNMENT_BLOCKED') {
      return formatReassignmentBlocked(error).message;
    }
    if (error.code === 'DRL_ROUND_CHANGE_FORBIDDEN' && error.detail && error.detail.trim()) {
      return error.detail.trim();
    }
    if (Object.hasOwn(ASSIGNMENT_MESSAGES, error.code)) {
      return ASSIGNMENT_MESSAGES[error.code];
    }
    return errorMessage(error);
  }
  return normalizeNetworkError(error, 'Không thể hoàn tất thao tác phân công. Vui lòng thử lại.').message;
}

export function parseAssignmentWriteError(
  error: unknown,
  overview?: AssignmentOverview,
): ParsedAssignmentError {
  if (!(error instanceof ApiError)) {
    return {
      code: null,
      message: normalizeNetworkError(error, 'Không thể kết nối với máy chủ. Vui lòng thử lại.').message,
      fields: {},
      issues: [],
      stale: false,
      blocked: false,
      scopeChanged: false,
      reloadSuggested: false,
    };
  }

  const stale = error.status === 412
    || error.status === 428
    || error.code === 'ETAG_MISMATCH'
    || error.code === 'PRECONDITION_REQUIRED'
    || error.code === 'INVALID_PRECONDITION_HEADER';
  const blocked = error.code === 'DRL_REASSIGNMENT_BLOCKED';
  const scopeChanged = error.code === 'DRL_ROSTER_SCOPE_CHANGED';

  if (blocked) {
    const parsedBlocked = formatReassignmentBlocked(error);
    return {
      code: error.code,
      message: parsedBlocked.message,
      fields: parsedBlocked.fields,
      issues: Object.entries(parsedBlocked.fields).map(([field, message]) => ({
        field,
        label: FIELD_ROLE_LABELS[field] ?? field,
        message,
      })),
      stale: false,
      blocked: true,
      scopeChanged: false,
      reloadSuggested: true,
    };
  }

  const rawFields = extractFieldErrors(error);
  const fields: Record<string, string> = {};
  const issues: AssignmentErrorItem[] = [];

  for (const [field, msg] of Object.entries(rawFields)) {
    const prefixedLabel = resolvePrefixedFieldLabel(field, overview);
    if (prefixedLabel) {
      issues.push({ field, label: prefixedLabel, message: msg });
    } else {
      fields[field] = msg;
      const roleLabel = FIELD_ROLE_LABELS[field];
      if (roleLabel) {
        issues.push({ field, label: roleLabel, message: msg });
      }
    }
  }

  let message = assignmentErrorMessage(error);
  if (error.code === 'VALIDATION_ERROR') {
    message = requestErrorMessage(error) ?? message;
  }

  const reloadSuggested = stale
    || ((error.status >= 500 || error.status === 408) && !SYNC_GATE_CODES.has(error.code))
    || scopeChanged
    || error.code === 'DRL_PUBLISHED_ROSTER_LOCKED'
    || error.code === 'DRL_ROUND_CHANGE_FORBIDDEN'
    || (issues.some(issue => issue.field.includes('.'))
      && (error.code === 'DRL_ROSTER_ASSIGNMENT_REQUIRED' || error.code === 'DRL_ROSTER_ASSIGNMENT_INVALID'));

  return {
    code: error.code,
    message,
    fields,
    issues,
    stale,
    blocked: false,
    scopeChanged,
    reloadSuggested,
  };
}
