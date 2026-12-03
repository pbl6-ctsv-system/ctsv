import { resolveRoute } from '../src/app/navigation/access.ts';
import test from 'node:test';
import assert from 'node:assert/strict';
import { AuthzStore } from '../src/shared/authz/AuthzStore.ts';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
test('Authz Store bootstrap dùng endpoint duy nhất, lưu immutable snapshot in-memory', async () => {
  const requests = [];
  const mock = new MockApiClient('106');
  const store = new AuthzStore({ request: r => { requests.push(r); return mock.request(r); } });
  await store.bootstrap();
  assert.equal(store.getState().status, 'ready');
  assert.deepEqual(requests.map(r => [r.method, r.path]), [['GET', '/api/ctsv/nen-tang/toi/quyen-han']]);
  assert.throws(() => store.getState().snapshot.contextualAreas.DRL.LOP.navPermissions.push('drl.class.manage'), TypeError);
});
test('403 CTSV_ACCESS_DENIED giữ màn access_denied; ACCOUNT_DISABLED xóa phiên', async () => {
  for (const [scenario, expected] of [[{ accessDenied: true }, 'access_denied'], [{ disabled: true }, 'unauthenticated']]) {
    const store = new AuthzStore(new MockApiClient('100', scenario));
    await store.bootstrap();
    assert.equal(store.getState().status, expected);
    assert.equal(store.getState().snapshot, null);
  }
});

import { ApiError } from '../src/shared/api/ApiClient.ts';
const revoked = () => new ApiError({ status: 403, errorCode: 'PERMISSION_REVOKED_OR_CHANGED', authzAction: 'RELOAD_CAPABILITIES', detail: 'Quyền vừa thay đổi.' });
const flush = async () => { for (let i = 0; i < 12; i++) await Promise.resolve(); };
test('Kênh 1 gom refetch, breaker 5s, không retry 403, không logout; URL chưa từng có quyền không refetch', async t => {
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: 10000 });
  let bootstraps = 0; let failures = 0;
  const mock = new MockApiClient('101');
  const store = new AuthzStore({ request: r => {
    if (r.path.includes('/toi/quyen-han')) { bootstraps++; return mock.request(r); }
    failures++; return Promise.reject(revoked());
  } }, { canAccess: (snapshot, path) => resolveRoute(snapshot, path).kind === 'allowed' });
  await store.bootstrap();
  const request = contextPath => store.request({ method: 'POST', path: '/api/ctsv/drl/test', contextPath });
  await Promise.allSettled([request('/quan-ly/drl'), request('/quan-ly/drl')]);
  assert.equal(bootstraps, 2); assert.equal(failures, 2); assert.equal(store.getState().status, 'ready');
  await assert.rejects(request('/quan-ly/drl')); assert.equal(bootstraps, 2);
  t.mock.timers.tick(5000);
  await assert.rejects(request('/lop/drl')); assert.equal(bootstraps, 2);
  await assert.rejects(request('/quan-ly/drl')); assert.equal(bootstraps, 3);
});
test('Kênh 2 debounce revision 500ms, bỏ qua revision giống nhau và không vòng lặp bootstrap', async t => {
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: 10000 });
  let count = 0; const mock = new MockApiClient('101');
  const store = new AuthzStore({ request: r => { count++; return mock.request(r); } });
  await store.bootstrap();
  store.observeRevision('c42-u7'); t.mock.timers.tick(500); await flush(); assert.equal(count, 1);
  store.observeRevision('c43-u8'); t.mock.timers.tick(400); store.observeRevision('c43-u8');
  t.mock.timers.tick(499); await flush(); assert.equal(count, 1);
  mock.setScenario({ changed: true }); t.mock.timers.tick(1); await flush();
  assert.equal(count, 2); assert.equal(store.getState().snapshot.authzRevision, 'c43-u8');
  store.dispose();
});
test('Kênh 3 focus/visible throttle 30s và cùng dùng single-flight bootstrap', async t => {
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: 10000 });
  let count = 0; const mock = new MockApiClient('106');
  const store = new AuthzStore({ request: r => { count++; return mock.request(r); } });
  await store.bootstrap(); await store.onVisible(); await store.onVisible(); assert.equal(count, 2);
  t.mock.timers.tick(29999); await store.onVisible(); assert.equal(count, 2);
  t.mock.timers.tick(1); await store.onVisible(); assert.equal(count, 3);
});
test('Logout trong khi bootstrap đang chạy không bị phản hồi cũ hồi sinh phiên', async () => {
  let finish; const mock = new MockApiClient('100');
  const store = new AuthzStore({ request: r => new Promise(resolve => { finish = async () => resolve(await mock.request(r)); }) });
  const pending = store.bootstrap(); store.signOut(); await finish(); await pending;
  assert.equal(store.getState().status, 'unauthenticated'); assert.equal(store.getState().snapshot, null);
});
test('Lỗi mạng giữ phiên error có thể bootstrap lại; 403 thông thường không tự reload', async () => {
  const mock = new MockApiClient('100'); let offline = true; let count = 0;
  const store = new AuthzStore({ request: r => { count++; return offline ? Promise.reject(new Error('offline')) : mock.request(r); } });
  await store.bootstrap(); assert.equal(store.getState().status, 'error'); offline = false;
  await store.bootstrap(); assert.equal(store.getState().status, 'ready');
  await assert.rejects(store.request({ method: 'GET', path: '/missing' })); assert.equal(count, 3);
});

test('401 refresh cookie chỉ một lần và single-flight; TOKEN_REVOKED đăng xuất ngay', async () => {
  const mock = new MockApiClient('100'); let expired = false; let revokedToken = false; let refreshes = 0; let attempts = 0;
  const expiredError = code => new ApiError({ status: 401, errorCode: code, authzAction: 'RELOGIN', detail: 'Phiên hết hạn.' });
  const client = { async request(r) {
    if (r.path.includes('/toi/quyen-han')) return mock.request(r);
    attempts++;
    if (revokedToken) throw expiredError('TOKEN_REVOKED');
    if (expired) throw expiredError('TOKEN_EXPIRED');
    return { data: 'ok', headers: {} };
  } };
  const store = new AuthzStore(client, { refreshSession: async () => { refreshes++; expired = false; return true; } });
  await store.bootstrap(); expired = true;
  await Promise.all([store.request({ method: 'GET', path: '/data' }), store.request({ method: 'GET', path: '/data' })]);
  assert.equal(refreshes, 1); assert.equal(store.getState().status, 'ready');
  revokedToken = true;
  await assert.rejects(store.request({ method: 'GET', path: '/data' }));
  assert.equal(refreshes, 1); assert.equal(store.getState().status, 'unauthenticated');
  assert.ok(attempts <= 5);
});
test('Refresh thất bại kết thúc phiên; 403 disabled/access_denied lúc đang dùng phản ánh ngay', async () => {
  const mock = new MockApiClient('100');
  const store = new AuthzStore(mock); await store.bootstrap();
  mock.setScenario({ accessDenied: true });
  await assert.rejects(store.request({ method: 'GET', path: '/data' }));
  assert.equal(store.getState().status, 'access_denied');
  const locked = new MockApiClient('100'); const other = new AuthzStore(locked); await other.bootstrap();
  locked.setScenario({ disabled: true }); await assert.rejects(other.request({ method: 'GET', path: '/data' }));
  assert.equal(other.getState().status, 'unauthenticated');
  const expired = new AuthzStore({ request: () => Promise.reject(new ApiError({ status: 401, errorCode: 'TOKEN_EXPIRED', detail: 'Hết phiên' })) }, { refreshSession: async () => false });
  await expired.bootstrap(); assert.equal(expired.getState().status, 'unauthenticated');
});

test('Browser signals: hidden không reload; focus/visible cùng throttle, cleanup bỏ listener', async t => {
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: 10000 });
  let count = 0; const mock = new MockApiClient('100');
  const store = new AuthzStore({ request: r => { count++; return mock.request(r); } });
  await store.bootstrap();
  const win = new EventTarget(); const doc = Object.assign(new EventTarget(), { visibilityState: 'hidden' });
  const detach = store.attachBrowserSignals(win, doc);
  win.dispatchEvent(new Event('focus')); await flush(); assert.equal(count, 1);
  doc.visibilityState = 'visible'; doc.dispatchEvent(new Event('visibilitychange')); win.dispatchEvent(new Event('focus'));
  await flush(); assert.equal(count, 2);
  detach(); t.mock.timers.tick(30000); win.dispatchEvent(new Event('focus')); await flush(); assert.equal(count, 2);
});
test('Ba lời gọi bootstrap đang chờ cùng chia sẻ một request', async () => {
  let count = 0; let finish;
  const mock = new MockApiClient('100');
  const store = new AuthzStore({ request: r => { count++; return new Promise(resolve => { finish = async () => resolve(await mock.request(r)); }); } });
  const first = store.bootstrap(); const second = store.bootstrap(); const third = store.bootstrap();
  assert.equal(count, 1); assert.equal(store.getState().status, 'bootstrapping');
  await finish(); await Promise.all([first, second, third]); assert.equal(store.getState().status, 'ready');
});

test('401 đến muộn sau đăng xuất không được kích hoạt refresh cookie', async () => {
  const mock = new MockApiClient('100'); let rejectRequest; let refreshes = 0;
  const store = new AuthzStore({ request: r => r.path.includes('/toi/quyen-han') ? mock.request(r) : new Promise((_, reject) => { rejectRequest = reject; }) }, { refreshSession: async () => { refreshes++; return true; } });
  await store.bootstrap();
  const pending = store.request({ method: 'GET', path: '/data' });
  store.signOut();
  rejectRequest(new ApiError({ status: 401, errorCode: 'TOKEN_EXPIRED', detail: 'Hết phiên' }));
  await assert.rejects(pending); assert.equal(refreshes, 0); assert.equal(store.getState().status, 'unauthenticated');
});

test('Kênh 2 nhận revision mới từ response lỗi 404 mà không gửi lại request lỗi', async t => {
  t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: 10000 });
  const { createFetchClient } = await import('../src/shared/api/ApiClient.ts');
  let requests = 0; let bootstraps = 0; const mock = new MockApiClient('101');
  t.mock.method(globalThis, 'fetch', async () => { requests++; return new Response(JSON.stringify({ status: 404, errorCode: 'RESOURCE_NOT_FOUND', authzAction: 'NONE', detail: 'Không tìm thấy' }), { status: 404, headers: { 'Content-Type': 'application/problem+json', 'X-Authz-Revision': 'c43-u8' } }); });
  const transport = createFetchClient(() => null);
  const store = new AuthzStore({ request: r => {
    if (r.path.includes('/toi/quyen-han')) { bootstraps++; return mock.request(r); }
    return transport.request(r);
  } });
  await store.bootstrap(); mock.setScenario({ changed: true });
  await assert.rejects(store.request({ method: 'GET', path: '/data' }));
  t.mock.timers.tick(499); await flush(); assert.equal(bootstraps, 1);
  t.mock.timers.tick(1); await flush(); assert.equal(bootstraps, 2); assert.equal(requests, 1);
  assert.equal(store.getState().snapshot.authzRevision, 'c43-u8');
});

for (const completesBeforeDebounce of [true, false]) {
  test(`Không mất revision mới khi bootstrap cũ hoàn tất ${completesBeforeDebounce ? 'trước' : 'sau'} debounce`, async t => {
    t.mock.timers.enable({ apis: ['Date', 'setTimeout'], now: 10000 });
    const mock = new MockApiClient('101'); let count = 0; let finish;
    const store = new AuthzStore({ async request(r) {
      if (!r.path.includes('/toi/quyen-han')) return { data: {}, headers: { 'x-authz-revision': 'c43-u8' } };
      count++;
      const captured = await mock.request(r);
      if (count === 2) return new Promise(resolve => { finish = () => resolve(captured); });
      return captured;
    } });
    await store.bootstrap(); const older = store.bootstrap(); await flush();
    mock.setScenario({ changed: true });
    await store.request({ method: 'GET', path: '/signal' });
    if (completesBeforeDebounce) { finish(); await older; }
    t.mock.timers.tick(500); await flush();
    if (!completesBeforeDebounce) { assert.equal(count, 2); finish(); await older; }
    await flush(); assert.equal(count, 3); assert.equal(store.getState().snapshot.authzRevision, 'c43-u8');
    store.dispose();
  });
}
