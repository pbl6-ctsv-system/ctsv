import { AUTH_CATALOG_PATH, USERS_PATH } from '../../../shared/authz/adminPaths.mjs';

export const tabs = [
  { id: 'accounts', label: 'Tài khoản' },
  { id: 'provision', label: 'Cấp từ hồ sơ' },
] as const;
export type ProfileTab = 'student' | 'staff';
export type Tab = ProfileTab | 'accounts';
export const statuses = {
  NO_ACCOUNT: 'Chưa có tài khoản',
  INCOMPLETE: 'Chờ hoàn tất',
  ACTIVE: 'Đang hoạt động',
  LOCKED: 'Đã khóa',
};
export type Status = keyof typeof statuses;
export const statusKeys = Object.keys(statuses) as Status[];
export const tones = { NO_ACCOUNT: 'muted', INCOMPLETE: 'warn', ACTIVE: 'ok', LOCKED: 'err' } as const;
export const states: Record<string, string> = {
  STUDYING: 'Đang học',
  WORKING: 'Đang công tác',
  UNKNOWN: 'Chưa rõ',
  EXCLUDED: 'Ngoài diện công tác',
  student: 'Sinh viên',
  staff: 'Cán bộ',
  system: 'Độc lập',
  STANDARD: 'Thông thường',
  AUTH_ADMIN: 'Quản trị Auth gốc',
};
const reasons: Record<string, string> = {
  MISSING_CODE: 'Thiếu mã',
  INVALID_CODE: 'Mã không hợp lệ',
  MISSING_NAME: 'Thiếu họ tên',
  MISSING_SOURCE_ID: 'Thiếu định danh nguồn',
  SOURCE_ABSENT: 'Hồ sơ không còn ở nguồn',
  SOURCE_UNTRUSTED: 'Nguồn chưa được xác minh',
  STATUS_UNKNOWN: 'Chưa rõ tình trạng',
  STATUS_EXCLUDED: 'Ngoài diện tạo hàng loạt',
  USERNAME_CONFLICT: 'Trùng tên đăng nhập',
  EMAIL_INVALID: 'Email không hợp lệ',
  EMAIL_CONFLICT: 'Trùng email',
  LINK_CONFLICT: 'Cần đối chiếu liên kết',
  EXISTING: 'Đã có tài khoản',
  STALE_PROFILE: 'Hồ sơ đã thay đổi',
  BUSINESS_STATE_CONFLICT: 'Dữ liệu xung đột',
  IDEMPOTENCY_KEY_REUSED: 'Khóa đã dùng cho dữ liệu khác',
  IDEMPOTENCY_IN_PROGRESS: 'Đang xử lý',
  PERMISSION_DENIED: 'Không đủ quyền',
  VALIDATION_ERROR: 'Dữ liệu không hợp lệ',
};
export const reasonText = (code: string) => reasons[code] ?? 'Cần kiểm tra lại hồ sơ';
export const formatCount = (n: number) => n.toLocaleString('vi-VN');

export interface AccountOption {
  accountId: string;
  username: string;
  status: Status;
  rootAdmin: boolean;
}
export interface Row extends Partial<AccountOption> {
  tab: Tab | 'system';
  profileTypes?: ProfileTab[];
  profileId?: string;
  code?: string;
  status: Status;
  fullName?: string;
  userId?: string;
  suggestedEmail?: string;
  issues?: string[];
  allowedActions: string[];
  eligibleForBatch?: boolean;
  className?: string;
  facultyName?: string;
  cohortName?: string;
  unitName?: string;
  studyStatus?: string;
  employmentStatus?: string;
}
interface Link {
  profileId: string;
  profileType: ProfileTab;
  code: string;
  sourcePresent: boolean;
  authVerified: boolean;
  identityLinked: boolean;
}
export interface Detail extends AccountOption {
  userId?: string;
  fullName?: string;
  email?: string;
  profiles?: Link[];
  authActive?: boolean;
  identityActive?: boolean | null;
  ctsvAccess?: boolean;
  linkedAccountCount?: number;
  allowedActions: string[];
  issues?: string[];
}

export function accountAccess(detail: Detail) {
  const profilesProtected = detail.rootAdmin || (detail.identityActive != null && !detail.userId);
  const profilesNeedReview = Boolean(
    detail.issues?.length || detail.profiles?.some((p) => !p.authVerified || !p.identityLinked || !p.sourcePresent),
  );
  if (detail.rootAdmin) {
    return { label: 'Tài khoản Auth được bảo vệ', tone: 'muted', profilesProtected, profilesNeedReview } as const;
  }
  if (detail.authActive === false && detail.identityActive === false) {
    return { label: 'Đăng nhập và danh tính đều bị khóa', tone: 'err', profilesProtected, profilesNeedReview } as const;
  }
  if (detail.authActive === false) {
    return { label: 'Đăng nhập đã khóa', tone: 'err', profilesProtected, profilesNeedReview } as const;
  }
  if (detail.identityActive === false) {
    return { label: 'Danh tính CTSV đã khóa', tone: 'err', profilesProtected, profilesNeedReview } as const;
  }
  if (detail.identityActive === null) {
    return { label: 'Chưa có danh tính CTSV', tone: 'warn', profilesProtected, profilesNeedReview } as const;
  }
  if (detail.ctsvAccess === false) {
    return { label: 'Chưa có quyền vào cổng', tone: 'warn', profilesProtected, profilesNeedReview } as const;
  }
  if (detail.authActive === true && detail.ctsvAccess === true && detail.identityActive === true) {
    return { label: 'Đủ điều kiện vào cổng', tone: 'ok', profilesProtected, profilesNeedReview } as const;
  }
  return { label: 'Chưa xác minh điều kiện vào cổng', tone: 'muted', profilesProtected, profilesNeedReview } as const;
}

interface Page {
  number: number;
  size: number;
  hasNext: boolean;
}
export interface Directory {
  items: Row[];
  page: Page;
  counts: Record<Status, number>;
}
export interface Query {
  tab: Tab;
  filters: Record<string, string>;
  page: number;
  size: number;
}
export const idFilters: Record<string, string> = {
  classId: 'Lớp',
  facultyId: 'Khoa',
  cohortId: 'Khóa học',
  unitId: 'Đơn vị',
};
export const tabFields = { student: ['classId', 'facultyId', 'cohortId'], staff: ['unitId'], accounts: [] };
export const tabSelect = {
  student: { key: 'studyStatus', label: 'Tình trạng học', values: ['STUDYING', 'UNKNOWN'] },
  staff: { key: 'employmentStatus', label: 'Tình trạng công tác', values: ['WORKING', 'EXCLUDED', 'UNKNOWN'] },
  accounts: { key: 'profileType', label: 'Loại hồ sơ', values: ['student', 'staff', 'system'] },
};
export function directoryAccountId(params: URLSearchParams) {
  return params.get('accountId')?.trim() || undefined;
}

function validFilterId(id: string | null): id is string {
  return id !== null && /^[1-9]\d*$/.test(id);
}

function directoryTab(params: URLSearchParams): Tab {
  if (directoryAccountId(params)) {
    return 'accounts';
  }
  const requested = params.get('tab');
  if (requested === 'provision') {
    return params.get('profile') === 'staff' ? 'staff' : 'student';
  }
  if (requested === 'staff' || requested === 'student') {
    const hasFilter = tabFields[requested].some((field) => validFilterId(params.get(field)));
    if (params.get('status') === 'NO_ACCOUNT' || hasFilter) {
      return requested;
    }
  }
  return 'accounts';
}

export function parseDirectory(url: string): Query {
  const params = new URL(url, 'https://ctsv.invalid').searchParams;
  const tab = directoryTab(params);
  const filters: Record<string, string> = {};
  const keyword = params.get('keyword')?.trim();
  const status = params.get('status') as Status;
  if (keyword) {
    filters.keyword = keyword;
  }
  if (tab !== 'accounts') {
    filters.status = 'NO_ACCOUNT';
  } else if (statusKeys.includes(status) && status !== 'NO_ACCOUNT') {
    filters.status = status;
  }
  const field = tabSelect[tab];
  const value = params.get(field.key);
  if (value && field.values.includes(value)) {
    filters[field.key] = value;
  }
  for (const key of tabFields[tab]) {
    const id = params.get(key);
    if (validFilterId(id)) {
      filters[key] = id;
    }
  }
  const size = Number(params.get('size'));
  const page = Number(params.get('page'));
  return {
    tab,
    filters,
    size: [20, 50, 100].includes(size) ? size : 20,
    page: Number.isSafeInteger(page) && page >= 0 ? page : 0,
  };
}
export function directoryUrl(q: Query) {
  const params = new URLSearchParams(queryParams(q));
  if (q.tab !== 'accounts') {
    params.set('tab', 'provision');
    params.set('profile', q.tab);
    params.delete('status');
  }
  return params.toString();
}
export function queryParams(q: Query) {
  return new URLSearchParams({ tab: q.tab, ...q.filters, page: String(q.page), size: String(q.size) }).toString();
}
export type Selection = { filters: Record<string, string> } | { profileIds: string[] };
export function payloadSelection(q: Query, ids: string[], all: boolean): Selection {
  if (q.tab === 'accounts' || (!all && !ids.length)) {
    throw new Error('Chưa chọn hồ sơ');
  }
  return all ? { filters: { ...q.filters } } : { profileIds: [...new Set(ids)] };
}
export function completeProfiles(account: Detail) {
  const profiles = account.profiles ?? [];
  if (
    account.rootAdmin ||
    account.status !== 'INCOMPLETE' ||
    !account.allowedActions.includes('completeAccount') ||
    new Set(profiles.map((p) => p.profileType)).size !== profiles.length ||
    profiles.some((p) => !p.identityLinked && (!p.authVerified || !p.sourcePresent))
  ) {
    throw new Error('Không thể xác minh liên kết');
  }
  return profiles.filter((p) => !p.identityLinked).map(({ profileType, profileId }) => ({ profileType, profileId }));
}

export type Mode = 'PROFILE_CODE' | 'SHARED';
export const groups = {
  ELIGIBLE: 'Đủ điều kiện',
  EXISTING: 'Đã có tài khoản',
  MISSING_DATA: 'Thiếu dữ liệu',
  OUT_OF_SCOPE: 'Ngoài diện tạo',
  CONFLICT: 'Xung đột',
};
export type Group = keyof typeof groups;
export const groupKeys = Object.keys(groups) as Group[];
type Eligible = { profileId: string; etag: string };
export interface CompactPreview {
  total: number;
  counts: Record<Group, number>;
  selectionVersion: string;
  eligible: Eligible[];
  excluded: { profileId: string; group: Exclude<Group, 'ELIGIBLE'>; issues?: string[] }[];
}
export interface Preview {
  total: number;
  counts: Record<Group, number>;
  eligible: Eligible[];
  excluded: { profileId: string; reason: string }[];
}

export function readPreview(data: CompactPreview, selection: Selection): Preview {
  const stale = () => new Error('Danh sách đã thay đổi. Hãy xem trước lại.');
  const validTag = (tag: string) => typeof tag === 'string' && /^"[a-zA-Z0-9_-]{43}"$/.test(tag);
  if (
    !validTag(data.selectionVersion) ||
    !Array.isArray(data.eligible) ||
    !Array.isArray(data.excluded) ||
    data.total !== data.eligible.length + data.excluded.length
  ) {
    throw stale();
  }
  const selected = 'profileIds' in selection ? new Set(selection.profileIds) : null;
  const seen = new Set<string>();
  const counts = { ELIGIBLE: 0, EXISTING: 0, MISSING_DATA: 0, OUT_OF_SCOPE: 0, CONFLICT: 0 };
  function checkIds(rows: { profileId: string }[]) {
    let previous = 0n;
    for (const { profileId } of rows) {
      if (
        typeof profileId !== 'string' ||
        !/^[1-9]\d*$/.test(profileId) ||
        BigInt(profileId) <= previous ||
        seen.has(profileId) ||
        (selected && !selected.has(profileId))
      ) {
        throw stale();
      }
      previous = BigInt(profileId);
      seen.add(profileId);
    }
  }
  checkIds(data.eligible);
  checkIds(data.excluded);
  if (selected && selected.size !== seen.size) {
    throw stale();
  }
  const eligible = data.eligible.map(({ profileId, etag }) => {
    if (!validTag(etag)) {
      throw stale();
    }
    counts.ELIGIBLE++;
    return { profileId, etag };
  });
  const excluded = data.excluded.map(({ profileId, group, issues }) => {
    if (!groupKeys.includes(group) || String(group) === 'ELIGIBLE') {
      throw stale();
    }
    counts[group]++;
    return { profileId, reason: issues?.map(reasonText).join(', ') || groups[group] };
  });
  if (groupKeys.some((key) => counts[key] !== data.counts?.[key])) {
    throw stale();
  }
  return { counts, total: seen.size, eligible, excluded };
}
export function chunks<T>(items: T[]): T[][] {
  const result: T[][] = [];
  for (let i = 0; i < items.length; i += 100) {
    result.push(items.slice(i, i + 100));
  }
  return result;
}
export interface Pair {
  profileId: string;
  requestId: string;
}
export type Item = Pair & Eligible;
export interface Outcome extends Pair {
  state?: 'RECORDED' | 'UNKNOWN';
  outcome?: 'CREATED' | 'SKIPPED' | 'FAILED';
  code?: string;
  replayed?: boolean;
}
export const pendingPairs = (items: Pair[]) => items.map(({ profileId, requestId }) => ({ profileId, requestId }));
export function countResults(excluded: number, rows: Outcome[]) {
  const counts = { created: 0, skipped: excluded, failed: 0, unknown: 0 };
  for (const row of new Map(rows.map((r) => [r.profileId, r])).values()) {
    if (row.outcome === 'CREATED') {
      counts.created++;
    } else if (row.outcome === 'SKIPPED') {
      counts.skipped++;
    } else if (row.outcome === 'FAILED') {
      counts.failed++;
    } else {
      counts.unknown++;
    }
  }
  return counts;
}

export interface IdempotencySlot {
  key: string;
  fingerprint: string;
}

export function resolveCreateIdempotencyKey(
  current: IdempotencySlot | undefined,
  fingerprintPayload: Record<string, unknown>,
  createKey: () => string = () => crypto.randomUUID(),
): IdempotencySlot {
  const fingerprint = JSON.stringify(fingerprintPayload);
  if (current && current.key && current.fingerprint === fingerprint) {
    return current;
  }
  return { key: createKey(), fingerprint };
}

export function retainCreateIdempotencyKey(
  current: IdempotencySlot | undefined,
  status: number | undefined,
): IdempotencySlot | undefined {
  return status === 400 || status === 422 ? undefined : current;
}

export function createBatchRecoveryStore<T>() {
  const entries = new Map<string, { sessionGeneration: number; progress: T }>();
  return {
    get(actorId: string, sessionGeneration: number): T | undefined {
      const entry = entries.get(actorId);
      if (!entry) {
        return undefined;
      }
      if (entry.sessionGeneration !== sessionGeneration) {
        entries.delete(actorId);
        return undefined;
      }
      return entry.progress;
    },
    save(actorId: string, sessionGeneration: number, progress: T) {
      entries.set(actorId, { sessionGeneration, progress });
    },
    clear(actorId: string, expectedSessionGeneration?: number) {
      if (expectedSessionGeneration === undefined) {
        entries.delete(actorId);
        return;
      }
      const entry = entries.get(actorId);
      if (entry && entry.sessionGeneration === expectedSessionGeneration) {
        entries.delete(actorId);
      }
    },
  };
}

export function legacyAuthCatalogUrl(currentUrl: string, canReadCatalog: boolean): string | undefined {
  const params = new URL(currentUrl, 'https://ctsv.invalid').searchParams;
  if (params.getAll('tab').length !== 1 || params.get('tab') !== 'login-roles') return;
  if (!canReadCatalog) return USERS_PATH + '?tab=accounts';
  const next = new URLSearchParams();
  for (const key of ['catalogView', 'keyword', 'active', 'linked', 'functionId', 'roleId', 'page', 'size']) {
    const values = params.getAll(key);
    if (values.length === 1 && values[0] && values[0].length <= 512) next.set(key, values[0]);
  }
  return AUTH_CATALOG_PATH + (next.size ? '?' + next.toString() : '');
}
