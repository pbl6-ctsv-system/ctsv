import { MockDrlBackend, DRL_BASE } from './drl/MockDrlBackend.ts';
import { MockSyncBackend, SYNC_BASE } from './sync/MockSyncBackend.ts';
import { MockAuthzBackend, ADMIN_BASE } from './authz/MockAuthzBackend.ts';
import { ApiError, BOOTSTRAP_PATH } from '../shared/api/ApiClient.ts';
import type { ApiClient, ApiRequest, ApiResponse } from '../shared/api/ApiClient.ts';
export interface MockScenario { degraded?: boolean; changed?: boolean; accessDenied?: boolean; disabled?: boolean }
export class MockApiClient implements ApiClient {
  private userId: string;
  private scenario: MockScenario;
  private backend: MockAuthzBackend;
  private sync: MockSyncBackend;
  private drl: MockDrlBackend;
  constructor(userId: string, scenario: MockScenario = {}, backend = new MockAuthzBackend(), sync = new MockSyncBackend(backend), drl = new MockDrlBackend(backend, sync)) { this.userId = userId; this.scenario = scenario; this.backend = backend; this.sync = sync; this.drl = drl; }
  setScenario(scenario: Partial<MockScenario>) { Object.assign(this.scenario, scenario); }
  async request<T>(request: ApiRequest): Promise<ApiResponse<T>> {
    request.signal?.throwIfAborted();
    const fail = (status: number, errorCode: string, detail: string, authzAction: 'NONE' | 'RELOGIN' | 'RELOAD_CAPABILITIES' = 'NONE'): never => {
      throw new ApiError({ type: `https://ctsv.dut.udn.vn/errors/${errorCode.toLowerCase().replaceAll('_', '-')}`,
        title: detail, status, detail, instance: request.path, errorCode, authzAction });
    };
    if (this.scenario.disabled) fail(403, 'ACCOUNT_DISABLED', 'Tài khoản đã bị vô hiệu hóa.', 'RELOGIN');
    if (this.scenario.accessDenied) fail(403, 'CTSV_ACCESS_DENIED', 'Tài khoản chưa có quyền truy cập cổng CTSV.');
    const actor = this.backend.state.users.find(user => user.userId === this.userId);
    if (!actor) return fail(401, 'TOKEN_MISSING', 'Phiên đăng nhập không hợp lệ.', 'RELOGIN');
    if (!actor.active) fail(403, 'ACCOUNT_DISABLED', 'Tài khoản đã bị vô hiệu hóa.', 'RELOGIN');
    if (!actor.hasCtsvAccess) fail(403, 'CTSV_ACCESS_DENIED', 'Tài khoản chưa có quyền cổng CTSV.');
    if (request.path === BOOTSTRAP_PATH && request.method === 'GET') {
      const snapshot = this.backend.state.bootstrap(this.userId);
      if (this.scenario.changed) {
        snapshot.authzRevision = 'c43-u8';
        delete snapshot.managementPermissions.DRL;
        delete snapshot.contextualAreas.DRL;
        snapshot.platformPermissions = snapshot.platformPermissions.filter(p => p !== 'ctsv.sync.manage');
      }
      if (this.scenario.degraded) { snapshot.degradedModules = ['DRL']; delete snapshot.contextualAreas.DRL; }
      return { data: snapshot as T, headers: { 'cache-control': 'no-store, private', vary: 'Authorization', 'x-authz-revision': snapshot.authzRevision } };
    }
    if (request.path === '/api/ctsv/demo/thay-doi-quyen' && this.scenario.changed) {
      fail(403, 'PERMISSION_REVOKED_OR_CHANGED', 'Quyền của bạn vừa thay đổi. Đã cập nhật không gian làm việc.', 'RELOAD_CAPABILITIES');
    }
    if (request.path.startsWith(DRL_BASE + '/')) return this.drl.request<T>(this.userId, request);
    if (request.path.startsWith(SYNC_BASE + '/')) return this.sync.request<T>(this.userId, request);
    if (request.path.startsWith(ADMIN_BASE + '/')) return this.backend.request<T>(this.userId, request);
    return fail(404, 'RESOURCE_NOT_FOUND', 'Không tìm thấy tài nguyên.');
  }
}



