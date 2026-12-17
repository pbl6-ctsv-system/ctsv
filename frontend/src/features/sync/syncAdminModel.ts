import { SYNC_PATH } from '../../shared/authz/adminPaths.mjs';
import type { Domain, Group, Overview, Resource, ResourceStatus, Mode } from './syncAdminTypes';

export const domains: Record<Domain, string> = {
  CATALOG_ORG: 'Danh mục & Tổ chức', PROFILES_CLASSES: 'Hồ sơ & Lớp học',
  ACADEMIC_RESULTS: 'Học vụ & Kết quả học tập', FACILITIES: 'Cơ sở vật chất',
};
const labels: Record<string, string> = {
  units: 'Đơn vị', ethnicities: 'Dân tộc', nationalities: 'Quốc tịch', localities: 'Địa phương',
  plans: 'Học kỳ', cohorts: 'Khóa học', 'national-majors': 'Ngành quốc gia',
  'reference-values': 'Tiêu thức', staff: 'Cán bộ', programs: 'Chương trình đào tạo', classes: 'Lớp sinh hoạt',
  students: 'Sinh viên', 'class-advisors': 'Cố vấn lớp', 'class-officers': 'Phân công lớp',
  'class-merges': 'Ghép lớp sinh hoạt', courses: 'Học phần', 'course-sections': 'Lớp học phần', 'curriculum-items': 'Khung chương trình',
  'academic-results': 'Học vụ', 'conduct-class-assignments': 'Phân lớp rèn luyện', 'course-results': 'Điểm kỳ học',
  'tuition-paid-lines': 'Học phí thực nộp', 'tuition-due-lines': 'Học phí phải nộp',
  rooms: 'Phòng học', 'room-usage': 'Lịch sử dụng phòng', 'room-locks': 'Khóa phòng',
  'room-lock-details': 'Chi tiết khóa phòng',
};
const MAX_RESOURCES = Object.keys(labels).length;
export const nameOf = (slug: string) => slug === 'internal-majors'
  ? 'Ngành nội bộ (đã ngừng đồng bộ)' : labels[slug] ?? slug;
export const isTuition = (resource: string) => ['tuition-paid-lines', 'tuition-due-lines'].includes(resource);
export const singleResources = (resource: string) => isTuition(resource)
  ? ['tuition-paid-lines', 'tuition-due-lines'] : [resource];
export function toggleSelection(selected: string[], resource: string, checked: boolean) {
  const targets = singleResources(resource);
  return checked ? [...new Set([...selected, ...targets])] : selected.filter(id => !targets.includes(id));
}
export const statusLabels: Record<ResourceStatus, string> = {
  SOURCE_UNOPENED: 'Nguồn chưa mở', UNINITIALIZED: 'Chưa khởi tạo', RUNNING: 'Đang chạy',
  READY: 'Sẵn sàng', TRANSIENT_ERROR: 'Lỗi tạm thời', ACTION_REQUIRED: 'Cần xử lý',
};
export function tone(status: string) {
  switch (status) {
    case 'SUCCESS': case 'READY': return 'ok';
    case 'RUNNING': return 'info';
    case 'FAILED': case 'ACTION_REQUIRED': return 'err';
    case 'SOURCE_UNOPENED': case 'PENDING': case 'SKIPPED': return 'muted';
    default: return 'warn';
  }
}
export const modeName = (mode: Mode | null) => mode === 'full' ? 'Toàn bộ' : mode === 'incremental' ? 'Gia tăng' : '—';
export const number = (value: number) => value.toLocaleString('vi-VN');
export function clockTime(value: string | Date | null | undefined) {
  if (!value) {
    return '—';
  }
  const date = typeof value === 'string' ? new Date(value) : value;
  return date.toLocaleTimeString('vi-VN', { timeZone: 'Asia/Ho_Chi_Minh', timeStyle: 'short' });
}
export function time(value: string | null | undefined, seconds = false) {
  if (!value) {
    return '—';
  }
  const date = new Date(value);
  const timeZone = 'Asia/Ho_Chi_Minh';
  const day = date.toLocaleDateString('en-GB', { timeZone, day: '2-digit', month: '2-digit' });
  return date.toLocaleTimeString('vi-VN', { timeZone, timeStyle: seconds ? 'medium' : 'short' }) + ' · ' + day;
}

export const isId = (value: string) => /^[a-f0-9]{8}-(?:[a-f0-9]{4}-){3}[a-f0-9]{12}$/i.test(value);
type Tab = 'resources' | 'history';
export function locationOf(url: string): { tab: Tab; groupId: string } {
  const params = new URL(url, 'http://localhost').searchParams;
  const id = params.get('groupId') ?? '';
  return { tab: params.get('tab') === 'history' ? 'history' : 'resources', groupId: isId(id) ? id.toLowerCase() : '' };
}
export function syncUrl(tab: Tab, groupId: string) {
  const query = new URLSearchParams();
  if (tab === 'history') {
    query.set('tab', tab);
  }
  if (groupId) {
    query.set('groupId', groupId);
  }
  return SYNC_PATH + (query.size ? '?' + query : '');
}
export const needsAttention = (r: Resource) => !r.readEligible || !!r.lastError || r.dirty;
const fold = (s: string) => s.trim().toLowerCase().normalize('NFD').replace(/\p{M}/gu, '').replace(/đ/g, 'd');
export function filterResources(rows: Resource[], query: string, filter: string) {
  const key = fold(query);
  return rows.filter(r => (!key || fold(nameOf(r.resource) + ' ' + r.resource).includes(key)) &&
    (!filter || (filter === 'attention' ? needsAttention(r) : r.status === filter)));
}

export type Intent = { scope: 'ALL' } | { scope: 'CUSTOM'; selected: string[] } | { scope: 'RETRY'; parent: Group };
export interface Command {
  path: string;
  body: { reason: string; scope?: 'ALL' | 'CUSTOM'; resources?: string[] };
}
export function failedBeforeRun(row?: Resource, group?: Group) {
  if (!row?.lastError?.groupId || !group || group.groupId !== row.lastError.groupId) {
    return false;
  }
  const item = group.items.find(i => i.resource === row.resource);
  return item?.status === 'FAILED' && !item.runId && item.errorCode === row.lastError.errorCode;
}
export function canRetry(group: Group) {
  return group.retryable && ['FAILED', 'INTERRUPTED', 'PARTIAL'].includes(group.status);
}
export const isBusy = (r: Resource) => r.status === 'RUNNING' || !!r.activeGroupId;
export function overlap(rows: Resource[]) {
  return rows.some(isBusy);
}
export function unreadyParents(rows: Resource[], selected: Resource[]) {
  const ancestors = new Set<string>();
  function collect(row: Resource) {
    for (const parent of row.parents) {
      if (ancestors.has(parent)) {
        continue;
      }
      ancestors.add(parent);
      const target = rows.find(r => r.resource === parent);
      if (target) {
        collect(target);
      }
    }
  }
  selected.forEach(collect);
  selected.forEach(r => ancestors.delete(r.resource));
  const outside = rows.filter(r => ancestors.has(r.resource));
  const epochs = new Set(outside.map(r => r.checkpoint?.sourceEpoch).filter(Boolean));
  return outside.filter(r => epochs.size > 1 || !r.checkpoint || !r.readEligible || r.dirty || overlap([r]))
    .map(r => r.resource);
}
export function retryItems(rows: Resource[], group: Group) {
  const active = new Set(rows.map(row => row.resource));
  return group.items.filter(item => active.has(item.resource) &&
    ['FAILED', 'SKIPPED', 'INTERRUPTED'].includes(item.status));
}
export function preview(rows: Resource[], intent: Intent) {
  const names = intent.scope === 'RETRY' ? retryItems(rows, intent.parent).map(item => item.resource)
    : intent.scope === 'CUSTOM' ? intent.selected : null;
  const selected = names ? rows.filter(row => names.includes(row.resource)) : rows;
  return [...selected].sort((a, b) => a.dagOrder - b.dagOrder);
}
export function command(rows: Resource[], intent: Intent, raw: string): Command {
  const reason = raw.trim();
  if (raw.includes('\0') || reason.length < 5 || reason.length > 500) {
    throw new Error('Nhập lý do từ 5 đến 500 ký tự, không tính khoảng trắng đầu và cuối.');
  }
  const { scope } = intent;
  if (scope === 'RETRY') {
    if (!isId(intent.parent.groupId) || !canRetry(intent.parent)) {
      throw new Error('Nhóm chưa thể chạy lại.');
    }
    return { path: '/goi/' + intent.parent.groupId + '/chay-lai', body: { reason } };
  }
  if (scope === 'ALL') {
    return { path: '/goi', body: { scope, reason } };
  }
  const resources = preview(rows, intent).map(r => r.resource);
  if (!resources.length || resources.length > MAX_RESOURCES || resources.length !== intent.selected.length) {
    throw new Error(`Chọn từ 1 đến ${MAX_RESOURCES} tài nguyên khác nhau.`);
  }
  if (resources.some(r => r === 'tuition-paid-lines' || r === 'tuition-due-lines') &&
      !['tuition-paid-lines', 'tuition-due-lines'].every(r => resources.includes(r))) {
    throw new Error('Chọn cả Học phí thực nộp và Học phí phải nộp để đồng bộ cùng nhau.');
  }
  return { path: '/goi', body: { scope, resources, reason } };
}
export const outcomes = {
  RUNNING: 'Đang chạy', SUCCESS: 'Thành công', FAILED: 'Thất bại', INTERRUPTED: 'Gián đoạn',
  PARTIAL: 'Hoàn tất một phần', PENDING: 'Đang chờ', SKIPPED: 'Bỏ qua',
};
export function duration(start: string, end: string | null) {
  if (!end) {
    return '—';
  }
  const seconds = Math.max(0, Math.round((Date.parse(end) - Date.parse(start)) / 1000));
  return seconds < 60 ? seconds + ' giây' : Math.floor(seconds / 60) + ' phút ' + (seconds % 60) + ' giây';
}
const messages: Record<string, string> = {
  EXPORT_EXPIRED: 'Phiên xuất hết hạn. Hãy chạy lại để nhận phiên mới.',
  EXPORT_CAPACITY_EXCEEDED: 'Nguồn Đào tạo tạm hết chỗ chứa phiên xuất. Hãy chờ ít phút rồi chạy lại.',
  EXPORT_LIMIT_EXCEEDED: 'Số bản ghi vượt hạn mức xuất cấu hình. Kiểm tra dữ liệu nguồn và hạn mức hợp đồng.',
  FULL_SYNC_REQUIRED: 'Cần đồng bộ toàn bộ dữ liệu của tài nguyên. Kiểm tra nguồn trước khi chạy lại.',
  SOURCE_UNAVAILABLE: 'Kiểm tra kết nối với Đào tạo rồi chạy lại phần chưa đạt.',
  SYNC_NOT_READY: 'Nguồn Đào tạo tạm thời chưa sẵn sàng hoặc đang biến động giữa hai tập dữ liệu. Hãy thử chạy lại.',
  SOURCE_EPOCH_CHANGED: 'Phiên bản gốc của nguồn Đào tạo đã đổi. Cần kiểm tra nguồn và xác nhận lại baseline.',
  SOURCE_LINEAGE_INVALID: 'Mốc phiên bản nguồn không khớp với dữ liệu đã lưu. Kiểm tra lại trạng thái nguồn Đào tạo.',
  BASELINE_CONFIRMATION_REQUIRED: 'Cần xác nhận dữ liệu nền theo quy trình vận hành trước khi tiếp tục.',
  BASELINE_CONFIRMATION_SCOPE_CHANGED: 'Phạm vi dữ liệu nền đã đổi so với bản xem trước. Hãy tạo bản xem trước mới trước khi xác nhận.',
  NORMALIZATION_FAILED: 'Dữ liệu nguồn không khớp quy tắc chuẩn hóa hoặc trùng khóa. Kiểm tra dữ liệu tại Đào tạo.',
  PARENT_MISSING: 'Thiếu dữ liệu cha cùng phiên nguồn để gắn liên kết. Hãy đồng bộ tài nguyên cha trước.',
  PARENT_FAILED: 'Mục này bị bỏ qua do tài nguyên cha trong cùng nhóm chưa thành công. Hãy xử lý mục cha rồi chạy lại.',
  INTERRUPTED: 'Lượt đồng bộ bị ngắt giữa chừng. Hãy dùng chức năng Chạy lại để hoàn tất.',
  STALE_WORKER: 'Tiến trình xử lý cũ đã mất quyền sở hữu. Hãy kiểm tra tiến độ nhóm hoặc chạy lại nếu cần.',
  SYNC_BUSY: 'Tài nguyên đang có lượt đồng bộ khác hoạt động. Hãy chờ lượt hiện tại kết thúc.',
  INVALID_SERVICE_KEY: 'Khóa xác thực kết nối nguồn Đào tạo không hợp lệ. Kiểm tra cấu hình dịch vụ.',
  SERVICE_FORBIDDEN: 'Nguồn Đào tạo từ chối quyền truy cập tài nguyên này. Kiểm tra danh mục cấp phép.',
  INVALID_REQUEST: 'Tham số gọi nguồn Đào tạo không hợp lệ. Kiểm tra cấu hình kết nối.',
  SYNC_SCOPE_OVERLAP: 'Có tài nguyên đang đồng bộ. Hãy chờ hoặc chọn phạm vi khác.',
  SYNC_PARENT_NOT_READY: 'Tài nguyên cha chưa sẵn sàng. Kiểm tra phiên nguồn và bổ sung các mục còn thiếu.',
  SYNC_GROUP_NOT_RETRYABLE: 'Nhóm này chưa thể chạy lại. Hãy cập nhật tiến độ.',
  SYNC_SOURCE_NOT_OPEN: 'Nguồn Đào tạo chưa mở. Hãy kiểm tra cấu hình nguồn.',
  SYNC_READER_BUSY: 'Dữ liệu đang được đọc. Vui lòng thử lại sau.',
  SYNC_PROVIDER_UNAVAILABLE: 'Dịch vụ đồng bộ tạm thời không khả dụng. Hãy thử lại sau.',
  SYNC_IN_PROGRESS: 'Dữ liệu đang đồng bộ. Hãy chờ nhóm hoàn tất.',
  SYNC_BASELINE_REQUIRED: 'Chưa có dữ liệu nền đầy đủ. Kiểm tra nguồn và lần đồng bộ đầu tiên.',
  SYNC_DATA_INCONSISTENT: 'Dữ liệu đang ghi dở. Kiểm tra nguồn và chạy lại phần chưa đạt.',
  SYNC_EPOCH_MISMATCH: 'Các phiên nguồn khác nhau. Kiểm tra dữ liệu nền trước khi sử dụng.',
  IDEMPOTENCY_KEY_REUSED: 'Khóa đã dùng cho nội dung khác. Hãy kiểm tra lịch sử.',
  VALIDATION_ERROR: 'Yêu cầu chưa hợp lệ. Kiểm tra lại phạm vi và lý do.',
};
export function pollOverview(data: Overview, groupId = '', trackedFailed = false) {
  if (trackedFailed) {
    return data.activeGroups.length || data.readiness.runningCount > 0 ? 10000 : 0;
  }
  const watched = groupId || data.activeGroups[0]?.groupId || data.latestGroup?.groupId || '';
  const otherGroup = data.activeGroups.some(group => group.groupId !== watched);
  const otherRunning = Array.isArray(data.resources)
    ? data.resources.some(r => r.status === 'RUNNING' && r.activeGroupId !== watched)
    : !data.activeGroups.length && data.readiness.runningCount > 0;
  return otherGroup || otherRunning ? 10000 : 0;
}
export function explanation(code?: string | null) {
  return code ? messages[code] ?? 'Kiểm tra trạng thái nguồn và lịch sử trước khi thử lại.' : '';
}
