import { ROLES_PATH, USERS_PATH, legacyAccountId } from '../../../shared/authz/adminPaths.mjs';
import type {
  AuditTargetType,
  AuditEntryResponse,
  AuthzAdminTabId,
  GrantStatus,
  ProfileAttachmentPayload,
  RoleCeilingPermissionResponse,
  RoleSummaryResponse,
  UpdateGrantPayload,
  UpdateIdentityPayload,
} from './authzAdminTypes';

export const MIN_REASON_LENGTH = 5;
export const MAX_REASON_LENGTH = 500;
const MAX_FULL_NAME_LENGTH = 512;
const MAX_EMAIL_LENGTH = 254;
const MAX_PAGE_SIZE = 100;
const MAX_AUDIT_WINDOW_MS = 90 * 24 * 60 * 60 * 1000;

const VALID_TABS = new Set<AuthzAdminTabId>(['grants', 'templates', 'switches', 'audit']);
const STRONG_ETAG_PATTERN = /^"[^"\s,]+"$/;
const SIMPLE_EMAIL_PATTERN = /^[^\s@]+@[^\s@]+\.[^\s@]+$/;

const MODULE_ORDER = ['CTSV', 'DRL', 'MGHP', 'HOC_BONG', 'SHCN'] as const;

const MODULE_LABELS: Record<string, string> = {
  CTSV: 'Nền tảng CTSV',
  DRL: 'Điểm rèn luyện (DRL)',
  MGHP: 'Miễn giảm học phí (MGHP)',
  HOC_BONG: 'Học bổng (HOC_BONG)',
  SHCN: 'Sinh hoạt chủ nhiệm (SHCN)',
};

const MODULE_SHORT_LABELS: Record<string, string> = {
  CTSV: 'Nền tảng CTSV',
  DRL: 'Điểm rèn luyện',
  MGHP: 'Miễn giảm học phí',
  HOC_BONG: 'Học bổng',
  SHCN: 'Sinh hoạt chủ nhiệm',
};

const EXACT_PERMISSION_LABELS: Record<string, string> = {
  'ctsv.users.manage': 'Quản lý người dùng',
  'ctsv.roles.manage': 'Quản lý phân quyền',
  'ctsv.sync.manage': 'Quản lý đồng bộ',
  'ctsv.files.uploadDocument': 'Tải văn bản',
  'ctsv.files.uploadEvidence': 'Nộp minh chứng',
  'hocbong.kkht.round.read': 'Xem đợt xét học bổng KKHT',
  'hocbong.kkht.config.manage': 'Quản lý cấu hình học bổng KKHT',
  'hocbong.kkht.round.manage': 'Quản lý đợt xét học bổng KKHT',
  'hocbong.kkht.signing.sign': 'Ký biên bản và danh sách học bổng KKHT',
  'hocbong.kkht.decision.confirm': 'Kiểm tra và xác nhận kết quả học bổng KKHT',
  'hocbong.kkht.decision.manage': 'Điều chỉnh và gửi kiểm tra kết quả học bổng KKHT',
  'hocbong.kkht.result.publish': 'Công bố kết quả học bổng KKHT',
  'hocbong.kkht.result.read': 'Xem kết quả học bổng KKHT đã công bố',
  'hocbong.taitro.notice.manage': 'Quản lý thông báo và biểu mẫu HB Tài trợ',
  'hocbong.taitro.notice.publish': 'Đăng và ẩn thông báo HB Tài trợ',
  'hocbong.taitro.self.read': 'Xem thông báo, hồ sơ và kết quả HB Tài trợ của tôi',
  'hocbong.taitro.self.interact': 'Nộp và rút hồ sơ HB Tài trợ của tôi',
  'hocbong.taitro.decision.manage': 'Quản lý kết quả Hội đồng HB Tài trợ',
  'hocbong.taitro.signing.sign': 'Ký biên bản và danh sách HB Tài trợ',
  'hocbong.taitro.result.publish': 'Công bố kết quả HB Tài trợ',
  'hocbong.taitro.record.manage': 'Quản lý hồ sơ và yêu cầu bổ sung HB Tài trợ',
  'hocbong.duhoc.notice.manage': 'Quản lý thông báo và biểu mẫu HB Du học',
};

const GENERIC_PERMISSION_SUFFIX_LABELS: Record<string, string> = {
  'config.manage': 'Quản lý cấu hình',
  'round.manage': 'Quản lý đợt',
  'round.read': 'Xem tiến độ đợt',
  'record.review': 'Xét duyệt hồ sơ',
  'record.adjust': 'Điều chỉnh kết quả',
  'decision.manage': 'Quản lý quyết định',
  'round.approve': 'Duyệt và công bố',
  'unit.read': 'Xem phạm vi đơn vị',
  'unit.manage': 'Quản lý đơn vị',
  'class.read': 'Xem phạm vi lớp',
  'class.manage': 'Quản lý lớp',
  'signing.sign': 'Ký số văn bản',
  'signing.reconcile': 'Đối soát ký số',
  'approval.read': 'Xem gói hồ sơ duyệt',
  'self.read': 'Xem hồ sơ cá nhân',
  'self.interact': 'Tác nghiệp cá nhân',
};

const SCOPE_LABELS: Record<string, string> = {
  TOAN_TRUONG: 'Toàn trường',
  DON_VI: 'Đơn vị / Khoa',
  LOP: 'Lớp sinh hoạt',
  CA_NHAN: 'Cá nhân',
};

export const GRANT_STATUS_LABELS: Record<GrantStatus, string> = {
  ACTIVE: 'Đang hiệu lực',
  SCHEDULED: 'Hẹn giờ tương lai',
  ENDED: 'Đã kết thúc',
};

export const AUDIT_TARGET_LABELS: Record<AuditTargetType, string> = {
  GRANT: 'Lượt cấp',
  ROLE_TEMPLATE: 'Mẫu quyền vai trò',
  ROLE: 'Vai trò',
  PERMISSION: 'Quyền',
  IDENTITY: 'Hồ sơ CTSV',
  ACCOUNT: 'Tài khoản đăng nhập',
};

export const AUDIT_ACTION_LABELS: Record<string, string> = {
  GRANT_CREATE: 'Cấp quyền mới',
  GRANT_UPDATE: 'Cập nhật thời hạn bản cấp',
  GRANT_REVOKE: 'Thu hồi bản cấp',
  GRANT_CANCEL: 'Hủy lịch cấp',
  GRANT_DENY_UPDATE: 'Điều chỉnh ngoại lệ',
  ROLE_TEMPLATE_UPDATE: 'Cập nhật mẫu quyền vai trò',
  ROLE_STATUS_UPDATE: 'Bật / tắt vai trò khẩn cấp',
  PERMISSION_STATUS_UPDATE: 'Bật / tắt mã quyền khẩn cấp',
  IDENTITY_CREATE: 'Kích hoạt CTSV',
  IDENTITY_UPDATE: 'Cập nhật hồ sơ CTSV',
  ACCOUNT_STATUS_CHANGED: 'Thay đổi trạng thái đăng nhập',
  PASSWORD_RESET: 'Đặt lại mật khẩu',
};

const MODULE_ORDER_INDEX = new Map<string, number>(
  MODULE_ORDER.map((code, idx) => [code, idx]),
);

export function sortModuleCodes(codes: Iterable<string>): string[] {
  const unique = new Set<string>();
  for (const raw of codes) {
    const trimmed = raw?.trim();
    if (trimmed) {
      unique.add(trimmed);
    }
  }
  return Array.from(unique).sort((a, b) => {
    const idxA = MODULE_ORDER_INDEX.get(a);
    const idxB = MODULE_ORDER_INDEX.get(b);
    if (idxA !== undefined && idxB !== undefined) {
      return idxA - idxB;
    }
    if (idxA !== undefined) {
      return -1;
    }
    if (idxB !== undefined) {
      return 1;
    }
    return a.localeCompare(b);
  });
}

export function extractActiveCatalogModules(
  permissions: readonly { moduleCode: string }[],
): string[] {
  return sortModuleCodes(permissions.map((p) => p.moduleCode));
}

export function filterRoleModuleOptions(
  supportedModuleCodes: readonly string[],
  activeCatalogModules: readonly string[],
): string[] {
  const activeSet = new Set(activeCatalogModules);
  return sortModuleCodes(supportedModuleCodes.filter((code) => activeSet.has(code)));
}

export function moduleLabel(code: string): string {
  return MODULE_LABELS[code] ?? code;
}

export function moduleShortLabel(code: string): string {
  return MODULE_SHORT_LABELS[code] ?? code;
}

export function permissionDisplayLabel(code: string): string {
  if (EXACT_PERMISSION_LABELS[code]) {
    return EXACT_PERMISSION_LABELS[code];
  }
  const dotIdx = code.indexOf('.');
  if (dotIdx > 0 && dotIdx < code.length - 1) {
    const suffix = code.slice(dotIdx + 1);
    if (GENERIC_PERMISSION_SUFFIX_LABELS[suffix]) {
      return GENERIC_PERMISSION_SUFFIX_LABELS[suffix];
    }
  }
  return code;
}

export function scopeLabel(scope: string): string {
  return SCOPE_LABELS[scope] ?? scope;
}

export function auditTargetLabel(targetType: string): string {
  return AUDIT_TARGET_LABELS[targetType as AuditTargetType] ?? 'Đối tượng khác';
}

export function auditActionLabel(action: string): string {
  return AUDIT_ACTION_LABELS[action] ?? 'Thay đổi khác';
}

export function buildQueryString(
  params: Record<string, string | number | boolean | null | undefined>,
): string {
  const search = new URLSearchParams();
  for (const [key, value] of Object.entries(params)) {
    if (value === undefined || value === null) {
      continue;
    }
    if (typeof value === 'string') {
      const trimmed = value.trim();
      if (!trimmed) {
        continue;
      }
      search.set(key, trimmed);
    } else {
      search.set(key, String(value));
    }
  }
  const encoded = search.toString();
  return encoded ? `?${encoded}` : '';
}

export function validateReason(raw: string): string {
  const trimmed = raw.trim();
  if (trimmed.length < MIN_REASON_LENGTH) {
    return `Lý do phải từ ${MIN_REASON_LENGTH} đến ${MAX_REASON_LENGTH} ký tự (hiện có ${trimmed.length}).`;
  }
  if (trimmed.length > MAX_REASON_LENGTH) {
    return `Lý do không được vượt quá ${MAX_REASON_LENGTH} ký tự (hiện có ${trimmed.length}).`;
  }
  return '';
}

export function createIdempotencyKey(): string {
  if (typeof globalThis.crypto?.randomUUID === 'function') {
    return globalThis.crypto.randomUUID().toLowerCase();
  }
  const bytes = new Uint8Array(16);
  if (typeof globalThis.crypto?.getRandomValues === 'function') {
    globalThis.crypto.getRandomValues(bytes);
  } else {
    for (let i = 0; i < 16; i += 1) {
      bytes[i] = Math.floor(Math.random() * 256);
    }
  }
  bytes[6] = (bytes[6] & 0x0f) | 0x40;
  bytes[8] = (bytes[8] & 0x3f) | 0x80;
  const hex = Array.from(bytes, (b) => b.toString(16).padStart(2, '0')).join('');
  return `${hex.slice(0, 8)}-${hex.slice(8, 12)}-${hex.slice(12, 16)}-${hex.slice(16, 20)}-${hex.slice(20)}`;
}

export function isStrongEtag(etag: string | null | undefined): etag is string {
  return typeof etag === 'string' && STRONG_ETAG_PATTERN.test(etag.trim());
}

function pad2(n: number): string {
  return String(n).padStart(2, '0');
}

export function toLocalDateTimeInput(isoString: string): string {
  const date = new Date(isoString);
  if (!Number.isFinite(date.getTime())) {
    return '';
  }
  return (
    `${date.getFullYear()}-${pad2(date.getMonth() + 1)}-${pad2(date.getDate())}` +
    `T${pad2(date.getHours())}:${pad2(date.getMinutes())}`
  );
}

export function toUtcIso(localDateTime: string): string {
  const date = new Date(localDateTime);
  if (!Number.isFinite(date.getTime())) {
    return '';
  }
  return date.toISOString();
}

export function formatViDateTime(isoString: string | null | undefined): string {
  if (!isoString) {
    return 'Không giới hạn';
  }
  const date = new Date(isoString);
  if (!Number.isFinite(date.getTime())) {
    return isoString;
  }
  return date.toLocaleString('vi-VN', {
    year: 'numeric',
    month: '2-digit',
    day: '2-digit',
    hour: '2-digit',
    minute: '2-digit',
  });
}

export function validateGrantWindow(input: {
  effectiveFromLocal: string;
  effectiveToLocal: string;
  unlimited: boolean;
  nowMs?: number;
}): { effectiveFrom?: string; effectiveTo?: string } {
  const errors: { effectiveFrom?: string; effectiveTo?: string } = {};
  const fromMs = input.effectiveFromLocal ? Date.parse(input.effectiveFromLocal) : Number.NaN;
  if (!Number.isFinite(fromMs)) {
    errors.effectiveFrom = 'Vui lòng chọn thời điểm bắt đầu hiệu lực hợp lệ.';
    return errors;
  }
  if (input.unlimited) {
    return errors;
  }
  const toMs = input.effectiveToLocal ? Date.parse(input.effectiveToLocal) : Number.NaN;
  if (!Number.isFinite(toMs)) {
    errors.effectiveTo = 'Vui lòng chọn thời điểm kết thúc hiệu lực hoặc bật "Không giới hạn thời gian".';
    return errors;
  }
  if (toMs <= fromMs) {
    errors.effectiveTo = 'Thời điểm kết thúc phải lớn hơn thời điểm bắt đầu.';
    return errors;
  }
  const now = input.nowMs ?? Date.now();
  if (toMs <= now) {
    errors.effectiveTo = 'Thời điểm kết thúc phải lớn hơn thời điểm hiện tại.';
  }
  return errors;
}

export function buildUpdateGrantPayload(input: {
  grant: {
    effectiveFrom: string;
    effectiveTo: string | null;
    grantStatus: GrantStatus;
  };
  nextFromLocal: string;
  nextToLocal: string;
  unlimited: boolean;
  reason: string;
}): UpdateGrantPayload | null {
  const payload: UpdateGrantPayload = {
    reason: input.reason.trim(),
  };
  let changed = false;

  if (input.grant.grantStatus === 'SCHEDULED') {
    const initialFromLocal = toLocalDateTimeInput(input.grant.effectiveFrom);
    if (input.nextFromLocal && input.nextFromLocal !== initialFromLocal) {
      const utcFrom = toUtcIso(input.nextFromLocal);
      if (utcFrom) {
        payload.effectiveFrom = utcFrom;
        changed = true;
      }
    }
  }

  if (input.unlimited) {
    if (input.grant.effectiveTo !== null) {
      payload.clearEffectiveTo = true;
      changed = true;
    }
  } else {
    const initialToLocal = input.grant.effectiveTo ? toLocalDateTimeInput(input.grant.effectiveTo) : '';
    if (input.nextToLocal && input.nextToLocal !== initialToLocal) {
      const utcTo = toUtcIso(input.nextToLocal);
      if (utcTo) {
        payload.effectiveTo = utcTo;
        changed = true;
      }
    }
  }

  return changed ? payload : null;
}

export function buildCreateGrantDeniedCodes(
  ceilingPermissions: readonly Pick<RoleCeilingPermissionResponse, 'permissionCode' | 'granted' | 'locked'>[],
  uncheckedCodes: readonly string[],
): string[] {
  const uncheckedSet = new Set(uncheckedCodes);
  const denied: string[] = [];
  for (const perm of ceilingPermissions) {
    if (perm.granted && !perm.locked && uncheckedSet.has(perm.permissionCode)) {
      denied.push(perm.permissionCode);
    }
  }
  return denied;
}

export function validateIdentityFields(input: {
  fullName: string | null | undefined;
  email: string | null | undefined;
  allowEmptyFullName?: boolean;
  allowEmptyEmail?: boolean;
}): { fullName?: string; email?: string } {
  const errors: { fullName?: string; email?: string } = {};
  const trimmedName = (input.fullName ?? '').trim();
  if (!trimmedName) {
    if (!input.allowEmptyFullName) {
      errors.fullName = 'Vui lòng nhập họ và tên.';
    }
  } else if (trimmedName.length > MAX_FULL_NAME_LENGTH) {
    errors.fullName = `Họ và tên không vượt quá ${MAX_FULL_NAME_LENGTH} ký tự.`;
  }

  const trimmedEmail = (input.email ?? '').trim();
  if (!trimmedEmail) {
    if (!input.allowEmptyEmail) {
      errors.email = 'Vui lòng nhập địa chỉ email.';
    }
  } else if (trimmedEmail.length > MAX_EMAIL_LENGTH || !SIMPLE_EMAIL_PATTERN.test(trimmedEmail)) {
    errors.email = 'Địa chỉ email không đúng định dạng chuẩn.';
  }
  return errors;
}

export function formatUnboundProfileOption(profile: {
  code: string;
  fullName: string | null | undefined;
  sourceSystem: string;
  sourceId: string;
}): string {
  const name = profile.fullName?.trim() || 'Chưa có họ tên';
  return `${profile.code} · ${name} (${profile.sourceSystem}:${profile.sourceId})`;
}

export function displayIdentityName(
  fullName: string | null | undefined,
  email: string | null | undefined,
  userId: string,
): string {
  const name = fullName?.trim();
  if (name) {
    return name;
  }
  const mail = email?.trim();
  return mail || `Người dùng #${userId}`;
}

export function buildUpdateIdentityPayload(input: {
  detail: {
    fullName: string | null;
    email: string | null;
    active: boolean;
    staffId: string | null;
    studentId: string | null;
  };
  fullName: string;
  email: string;
  active: boolean;
  attachStaffId: string;
  attachStudentId: string;
  reason: string;
}): UpdateIdentityPayload | null {
  const payload: UpdateIdentityPayload = {
    reason: input.reason.trim(),
  };
  let changed = false;

  const trimmedName = input.fullName.trim();
  if (trimmedName && trimmedName !== (input.detail.fullName ?? '')) {
    payload.fullName = trimmedName;
    changed = true;
  }

  const trimmedEmail = input.email.trim();
  if (trimmedEmail !== (input.detail.email ?? '')) {
    payload.email = trimmedEmail || null;
    changed = true;
  }

  if (input.active !== input.detail.active) {
    payload.active = input.active;
    changed = true;
  }

  const profilesToAttach: ProfileAttachmentPayload[] = [];
  if (input.detail.staffId === null && input.attachStaffId.trim()) {
    profilesToAttach.push({ profileType: 'staff', profileId: input.attachStaffId.trim() });
  }
  if (input.detail.studentId === null && input.attachStudentId.trim()) {
    profilesToAttach.push({ profileType: 'student', profileId: input.attachStudentId.trim() });
  }
  if (profilesToAttach.length > 0) {
    payload.profiles = profilesToAttach;
    changed = true;
  }

  return changed ? payload : null;
}

export function validateAuditWindow(input: {
  fromLocal: string;
  toLocal: string;
  size: number;
}): { range?: string; size?: string } {
  const errors: { range?: string; size?: string } = {};
  if (!Number.isInteger(input.size) || input.size < 1 || input.size > MAX_PAGE_SIZE) {
    errors.size = `Số dòng mỗi trang phải từ 1 đến ${MAX_PAGE_SIZE}.`;
  }
  if (!input.fromLocal && !input.toLocal) {
    return errors;
  }
  const fromMs = input.fromLocal ? Date.parse(input.fromLocal) : Number.NaN;
  const toMs = input.toLocal ? Date.parse(input.toLocal) : Number.NaN;
  if (input.fromLocal && !Number.isFinite(fromMs)) {
    errors.range = 'Thời điểm bắt đầu lọc nhật ký không hợp lệ.';
    return errors;
  }
  if (input.toLocal && !Number.isFinite(toMs)) {
    errors.range = 'Thời điểm kết thúc lọc nhật ký không hợp lệ.';
    return errors;
  }
  if (Number.isFinite(fromMs) && Number.isFinite(toMs)) {
    if (fromMs > toMs) {
      errors.range = 'Thời điểm bắt đầu phải nhỏ hơn hoặc bằng thời điểm kết thúc.';
    } else if (toMs - fromMs > MAX_AUDIT_WINDOW_MS) {
      errors.range = 'Khoảng thời gian tra cứu nhật ký không được vượt quá 90 ngày mỗi lượt.';
    }
  }
  return errors;
}

export function auditActorLabel(entry: Pick<AuditEntryResponse, 'actorUserId' | 'actorDisplayName'>) {
  return entry.actorDisplayName?.trim() || (entry.actorUserId ? `Người dùng #${entry.actorUserId}` : 'Hệ thống');
}

function snapshotFields(raw: string | null): Record<string, unknown> | null {
  if (!raw) {
    return {};
  }
  try {
    const value = JSON.parse(raw);
    return value && typeof value === 'object' && !Array.isArray(value) ? value : null;
  } catch {
    return null;
  }
}

const AUDIT_ROLE_NAMES: Record<string, string> = {
  admin_ctsv: 'Quản trị hệ thống', cv_ctsv: 'Chuyên viên CTSV',
  pho_truong_phong: 'Phó Trưởng phòng', pho_hieu_truong: 'Phó Hiệu trưởng',
  gvcn: 'Giáo viên chủ nhiệm', lop_truong: 'Lớp trưởng', khoa: 'Đại diện Khoa', sinh_vien: 'Sinh viên',
};

export function auditSubject(entry: AuditEntryResponse) {
  const fields = snapshotFields(entry.afterSnapshot ?? entry.beforeSnapshot);
  if (entry.targetType === 'ACCOUNT') {
    return auditTargetLabel(entry.targetType);
  }
  if (entry.targetType === 'PERMISSION') {
    return permissionDisplayLabel(entry.targetId);
  }
  if (entry.targetType === 'ROLE') {
    return AUDIT_ROLE_NAMES[entry.targetId] ?? 'Vai trò khác';
  }
  const id = auditTargetLabel(entry.targetType) + (isAuthzUserId(entry.targetId) ? ` #${entry.targetId}` : '');
  if (typeof fields?.roleCode === 'string' && typeof fields.moduleCode === 'string') {
    return `${AUDIT_ROLE_NAMES[fields.roleCode] ?? 'Vai trò khác'} · ${moduleShortLabel(fields.moduleCode)} · ${id}`;
  }
  return id;
}

const AUDIT_FIELDS: Record<string, string> = {
  active: 'Trạng thái', status: 'Trạng thái tài khoản', authActive: 'Đăng nhập', ctsvAccess: 'Quyền vào cổng',
  staffLinked: 'Hồ sơ cán bộ', studentLinked: 'Hồ sơ sinh viên',
  effectiveFrom: 'Bắt đầu', effectiveTo: 'Kết thúc', employmentConfirmed: 'Còn công tác',
};

function auditValue(key: string, value: unknown) {
  if (value === undefined) return 'Chưa có';
  if (key === 'status') {
    if (value === 'NO_ACCOUNT') return 'Chưa có tài khoản';
    if (value === 'INCOMPLETE') return 'Chờ hoàn tất';
    if (value === 'ACTIVE') return 'Đang hoạt động';
    if (value === 'LOCKED') return 'Đã khóa';
    return 'Chưa xác định';
  }
  if (typeof value === 'boolean') {
    if (key === 'active') return value ? 'Đang bật' : 'Đã tắt';
    if (key === 'authActive') return value ? 'Đang hoạt động' : 'Đã khóa';
    if (key === 'ctsvAccess') return value ? 'Đã cấp' : 'Chưa cấp';
    if (key === 'employmentConfirmed') return value ? 'Đã xác nhận' : 'Chưa xác nhận';
    return value ? 'Đã gắn' : 'Chưa gắn';
  }
  if (value === null && key === 'effectiveTo') return 'Không giới hạn';
  return typeof value === 'string' && Number.isFinite(Date.parse(value)) ? formatViDateTime(value) : '—';
}

// Only present known fields. Older entries can contain raw IDs or masked contact details.
export function auditSnapshotFacts(raw: string | null) {
  const fields = snapshotFields(raw);
  const facts: { label: string; value: string }[] = [];
  if (!fields) return facts;
  function add(label: string, value: string) {
    facts.push({ label, value });
  }
  if (typeof fields.roleCode === 'string') add('Vai trò', AUDIT_ROLE_NAMES[fields.roleCode] ?? 'Vai trò khác');
  if (typeof fields.moduleCode === 'string') add('Phân hệ', moduleShortLabel(fields.moduleCode));
  if (typeof fields.permissionCode === 'string') add('Quyền', permissionDisplayLabel(fields.permissionCode));
  if (typeof fields.userId === 'string' && isAuthzUserId(fields.userId)) add('Danh tính CTSV', `#${fields.userId}`);
  if (typeof fields.authzVersion === 'number' && Number.isSafeInteger(fields.authzVersion)) {
    add('Phiên bản phân quyền', fields.authzVersion.toLocaleString('vi-VN'));
  }
  for (const [key, label] of Object.entries(AUDIT_FIELDS)) {
    if (Object.hasOwn(fields, key)) add(label, auditValue(key, fields[key]));
  }
  for (const [key, label] of [['permissionCodes', 'Quyền trong mẫu'], ['deniedPermissionCodes', 'Ngoại lệ chặn']]) {
    const codes = fields[key];
    if (Array.isArray(codes)) {
      const labels = codes.filter((code): code is string => typeof code === 'string').map(permissionDisplayLabel);
      add(label, labels.join(', ') || 'Không có');
    }
  }
  return facts;
}

function accountStatusMatchesLogin(fields: Record<string, unknown>) {
  return (fields.status === 'ACTIVE' && fields.authActive === true) ||
    (fields.status === 'LOCKED' && fields.authActive === false);
}

export function auditChanges(before: string | null, after: string | null) {
  const changes: { label: string; before: string; after: string }[] = [];
  const a = snapshotFields(before);
  const b = snapshotFields(after);
  if (!a || !b) {
    return changes;
  }
  for (const [key, label] of Object.entries(AUDIT_FIELDS)) {
    if (a[key] === b[key] ||
        (key === 'authActive' && accountStatusMatchesLogin(a) && accountStatusMatchesLogin(b))) {
      continue;
    }
    changes.push({ label, before: auditValue(key, a[key]), after: auditValue(key, b[key]) });
  }
  for (const key of ['permissionCodes', 'deniedPermissionCodes']) {
    const codes = (value: unknown) => new Set<string>(
      Array.isArray(value) ? value.filter((item) => typeof item === 'string') : [],
    );
    const prev = codes(a[key]);
    const next = codes(b[key]);
    for (const code of new Set([...prev, ...next])) {
      if (prev.has(code) === next.has(code)) {
        continue;
      }
      const display = (has: boolean) => key === 'permissionCodes'
        ? (has ? 'Có trong mẫu' : 'Ngoài mẫu')
        : (has ? 'Chặn riêng' : 'Theo mẫu');
      changes.push({
        label: permissionDisplayLabel(code),
        before: before ? display(prev.has(code)) : 'Chưa có',
        after: display(next.has(code)),
      });
    }
  }
  return changes;
}

export function parseAuditSnapshot(
  raw: string | null | undefined,
): { kind: 'empty' | 'json' | 'raw'; text: string } {
  if (!raw || !raw.trim()) {
    return { kind: 'empty', text: '' };
  }
  try {
    const parsed: unknown = JSON.parse(raw);
    return { kind: 'json', text: JSON.stringify(parsed, null, 2) };
  } catch {
    return { kind: 'raw', text: raw };
  }
}

export function isAuthzUserId(value: string): boolean {
  return /^[1-9]\d{0,18}$/.test(value) && BigInt(value) <= 9223372036854775807n;
}

export type GrantView = 'people' | 'grants';

function accountReturnPath(value: string | null): string | undefined {
  if (!value?.startsWith(`${USERS_PATH}?`)) {
    return;
  }
  const parsed = new URL(value, 'https://ctsv.local');
  const params = parsed.searchParams;
  const allowed = ['tab', 'page', 'size', 'keyword', 'profileType', 'status', 'accountId'];
  const accountId = params.get('accountId') ?? '';
  if (parsed.pathname !== USERS_PATH || parsed.hash || params.get('tab') !== 'accounts' ||
      !/^[0-9a-f]{8}(?:-[0-9a-f]{4}){3}-[0-9a-f]{12}$/i.test(accountId) ||
      [...params.keys()].some((key) => !allowed.includes(key) || params.getAll(key).length !== 1)) {
    return;
  }
  return `${USERS_PATH}?${params}`;
}

export function authzAdminTabUrl(
  tab: AuthzAdminTabId,
  userId?: string,
  options?: { view?: GrantView; returnTo?: string },
): string {
  const params = new URLSearchParams({ tab });
  if (userId && isAuthzUserId(userId)) {
    params.set('userId', userId);
  }
  if (options?.view === 'grants') {
    params.set('view', 'grants');
  }
  const returnTo = accountReturnPath(options?.returnTo ?? null);
  if (returnTo) {
    params.set('returnTo', returnTo);
  }
  return `${ROLES_PATH}?${params}`;
}

export function parseAuthzAdminUrl(url: string): {
  tab: AuthzAdminTabId;
  activateAccountId: string;
  targetUserId?: string;
  view?: GrantView;
  returnTo?: string;
} {
  try {
    const parsed = new URL(url, 'https://ctsv.local');
    const activateAccountId = legacyAccountId(parsed.searchParams);
    const rawTab = (parsed.searchParams.get('tab') ?? '').trim() as AuthzAdminTabId;
    if (activateAccountId) {
      return { tab: 'grants', activateAccountId };
    }
    const targetIds = parsed.searchParams.getAll('userId');
    const targetUserId = targetIds.length === 1 && isAuthzUserId(targetIds[0]) ? targetIds[0] : undefined;
    const returnTo = accountReturnPath(parsed.searchParams.get('returnTo'));
    return {
      tab: VALID_TABS.has(rawTab) ? rawTab : 'grants',
      activateAccountId: '',
      ...(targetUserId ? { targetUserId } : {}),
      ...(parsed.searchParams.get('view') === 'grants' ? { view: 'grants' } : {}),
      ...(returnTo ? { returnTo } : {}),
    };
  } catch {
    return { tab: 'grants', activateAccountId: '' };
  }
}

export function extractConflictDetail(error: unknown): string {
  if (!error || typeof error !== 'object') {
    return '';
  }
  const status = (error as { status?: unknown }).status;
  const code = (error as { code?: unknown }).code;
  const detail = (error as { detail?: unknown }).detail;
  if (status === 409 && code === 'BUSINESS_STATE_CONFLICT' && typeof detail === 'string') {
    return detail.trim();
  }
  return '';
}

export function extractFieldErrorMap(error: unknown): Record<string, string> {
  if (!error || typeof error !== 'object') {
    return {};
  }
  const list = (error as { fieldErrors?: unknown }).fieldErrors;
  if (!Array.isArray(list)) {
    return {};
  }
  const map: Record<string, string> = {};
  for (const item of list) {
    if (!item || typeof item !== 'object') {
      continue;
    }
    const field = typeof (item as { field?: unknown }).field === 'string'
      ? (item as { field: string }).field.trim()
      : '';
    const message = typeof (item as { message?: unknown }).message === 'string'
      ? (item as { message: string }).message.trim()
      : '';
    if (field && message && !map[field]) {
      map[field] = message;
    }
  }
  return map;
}

export interface MatrixPairSnapshot {
  roleCode: string;
  moduleCode: string;
  etag: string;
  permissions: RoleCeilingPermissionResponse[];
}

export interface MatrixDirtyPair {
  key: string;
  role: RoleSummaryResponse;
  moduleCode: string;
  etag: string;
  baselinePermissions: RoleCeilingPermissionResponse[];
  nextAllowed: string[];
  added: string[];
  removed: string[];
}

export function matrixPairKey(roleCode: string, moduleCode: string): string {
  return `${roleCode}:${moduleCode}`;
}

export function samePermissionSnapshot(
  a: readonly RoleCeilingPermissionResponse[],
  b: readonly RoleCeilingPermissionResponse[],
): boolean {
  if (a.length !== b.length) {
    return false;
  }
  const byCode = new Map<string, RoleCeilingPermissionResponse>();
  for (const item of a) {
    byCode.set(item.permissionCode, item);
  }
  if (byCode.size !== a.length) {
    return false;
  }
  for (const other of b) {
    const base = byCode.get(other.permissionCode);
    if (
      !base ||
      base.granted !== other.granted ||
      base.locked !== other.locked ||
      base.permissionActive !== other.permissionActive ||
      base.readOnly !== other.readOnly ||
      base.requiredScope !== other.requiredScope
    ) {
      return false;
    }
  }
  return true;
}

export function computeMatrixDirtyPairs(
  roles: readonly RoleSummaryResponse[],
  pairs: Readonly<Record<string, MatrixPairSnapshot>>,
  drafts: Readonly<Record<string, readonly string[]>>,
  moduleOrder: readonly string[] = MODULE_ORDER,
): MatrixDirtyPair[] {
  const result: MatrixDirtyPair[] = [];
  for (const role of roles) {
    const modules: string[] = [...moduleOrder];
    for (const supported of role.supportedModuleCodes) {
      if (!modules.includes(supported)) {
        modules.push(supported);
      }
    }
    for (const moduleCode of modules) {
      const key = matrixPairKey(role.roleCode, moduleCode);
      const snap = pairs[key];
      const draft = drafts[key];
      if (!snap || !draft) {
        continue;
      }
      const ceilingCodes = new Set(snap.permissions.map((p) => p.permissionCode));
      const baseSet = new Set(
        snap.permissions.filter((p) => p.granted || p.locked).map((p) => p.permissionCode),
      );
      const nextSet = new Set<string>();
      for (const code of draft) {
        if (ceilingCodes.has(code)) {
          nextSet.add(code);
        }
      }
      for (const perm of snap.permissions) {
        if (perm.locked) {
          nextSet.add(perm.permissionCode);
        }
      }

      const added = snap.permissions
        .filter((p) => nextSet.has(p.permissionCode) && !baseSet.has(p.permissionCode))
        .map((p) => p.permissionCode);
      const removed = snap.permissions
        .filter((p) => !nextSet.has(p.permissionCode) && baseSet.has(p.permissionCode))
        .map((p) => p.permissionCode);
      if (added.length === 0 && removed.length === 0) {
        continue;
      }
      result.push({
        key,
        role,
        moduleCode,
        etag: snap.etag,
        baselinePermissions: snap.permissions,
        nextAllowed: Array.from(nextSet).sort(),
        added,
        removed,
      });
    }
  }
  return result;
}

type AuditActionTone = 'create' | 'update' | 'danger';

export function auditActionTone(
  action: string,
  afterSnapshot?: string | null,
): AuditActionTone {
  if (action === 'GRANT_CREATE' || action === 'IDENTITY_CREATE') {
    return 'create';
  }
  if (action === 'GRANT_REVOKE' || action === 'GRANT_CANCEL') {
    return 'danger';
  }
  if (action === 'ROLE_STATUS_UPDATE' || action === 'PERMISSION_STATUS_UPDATE' || action === 'ACCOUNT_STATUS_CHANGED') {
    const parsed = snapshotFields(afterSnapshot ?? null);
    const active = action === 'ACCOUNT_STATUS_CHANGED' ? parsed?.authActive : parsed?.active;
    if (active === false) return 'danger';
    if (active === true) return 'create';
  }
  return 'update';
}
