import test from 'node:test';
import assert from 'node:assert/strict';
import { buildNavigationGroups, flattenNavItems, resolveAppRoute } from '../src/app/navigation/area-model.ts';
import {
  readPreview,
  countResults,
  chunks,
  completeProfiles,
  createBatchRecoveryStore,
  parseDirectory,
  legacyAuthCatalogUrl,
  tabs,
  payloadSelection,
  pendingPairs,
  resolveCreateIdempotencyKey,
  retainCreateIdempotencyKey,
} from '../src/features/foundation/users/userAdminModel.ts';

const path = '/quan-tri/nguoi-dung';
const permissions = (platformPermissions, authFunctions = []) => ({
  status: 'ready',
  snapshot: {
    platformPermissions,
    authFunctions,
    degradedModules: [],
    managementPermissions: {},
    contextualAreas: {},
    identity: { userId: '11' },
  },
});
test('U01/U08 – direct URL and menu require users permission, including a legacy link', () => {
  const legacy = '/quan-tri/phan-quyen?tab=grants&activateAccountId=4';
  for (const state of [
    permissions(['ctsv.roles.manage']),
    permissions([], ['auth.accounts.manage']),
    permissions([]),
  ]) {
    assert.equal(resolveAppRoute(path, [], state, null).kind, 'denied');
    assert.ok(!flattenNavItems(buildNavigationGroups([], state, null)).some((x) => x.href === path));
    assert.notEqual(resolveAppRoute(legacy, [], state, null).page, 'users');
  }
  const grant = permissions(['ctsv.users.manage']);
  assert.ok(flattenNavItems(buildNavigationGroups([], grant, null)).some((x) => x.href === path));
  assert.equal(resolveAppRoute(path, [], grant, null).page, 'users');
  assert.equal(resolveAppRoute(legacy, [], grant, null).page, 'users');
  assert.equal(resolveAppRoute('/quan-tri/phan-quyen', [], grant, null).kind, 'denied');
  assert.equal(resolveAppRoute(path, [], { ...grant, status: 'bootstrapping' }, null).kind, 'denied');
});
test('U08 – an empty legacy account never changes the permission required for the roles page', () => {
  const roles = permissions(['ctsv.roles.manage']);
  const users = permissions(['ctsv.users.manage']);
  const both = permissions(['ctsv.roles.manage', 'ctsv.users.manage']);
  for (const suffix of [
    '',
    '&activateAccountId',
    '&activateAccountId=',
    '&activateAccountId=%20+%09',
    '&activateAccountId=#x',
  ]) {
    const url = '/quan-tri/phan-quyen?tab=templates' + suffix;
    assert.equal(resolveAppRoute(url, [], roles, null).page, 'authz', url);
    assert.equal(resolveAppRoute(url, [], both, null).page, 'authz', url);
    assert.equal(resolveAppRoute(url, [], users, null).kind, 'denied', url);
  }
  const target = '/quan-tri/phan-quyen?activateAccountId=%2011111111-1111-4111-8111-111111111201%20';
  assert.equal(resolveAppRoute(target, [], roles, null).kind, 'denied');
  assert.equal(resolveAppRoute(target, [], users, null).page, 'users');
});
test('B – landing opens only the account directory and both admin capabilities share one menu entry', () => {
  const all = permissions(
    ['ctsv.users.manage', 'ctsv.roles.manage', 'ctsv.sync.manage'],
    ['auth.accounts.manage', 'auth.rbac.read'],
  );
  const entries = flattenNavItems(buildNavigationGroups([], all, null)).filter((x) => x.href.startsWith('/quan-tri/'));
  assert.deepEqual(
    entries.map((x) => x.label),
    ['Quản lý người dùng', 'Phân quyền CTSV', 'Đồng bộ dữ liệu'],
  );
  const auth = permissions([], ['auth.accounts.manage', 'auth.rbac.read']);
  assert.deepEqual(
    flattenNavItems(buildNavigationGroups([], auth, null))
      .filter((item) => item.href.startsWith('/quan-tri/'))
      .map((item) => item.href),
    ['/quan-tri/tai-khoan'],
  );
  assert.equal(resolveAppRoute('/quan-tri/tai-khoan', [], auth, null).kind, 'auth_admin');
  assert.equal(resolveAppRoute('/quan-tri/danh-muc-quyen', [], auth, null).kind, 'auth_admin');
  assert.equal(parseDirectory(path).tab, 'accounts');
  assert.deepEqual(parseDirectory(path + '?tab=accounts&profileType=staff&classId=2&status=NO_ACCOUNT').filters, {
    profileType: 'staff',
  });
  assert.throws(() => payloadSelection(parseDirectory(path), ['1'], false));
  assert.equal(parseDirectory(path + '?tab=system&accountId=42').tab, 'accounts');
  assert.equal(parseDirectory(path + '?tab=student&page=0&size=20').tab, 'accounts');
  assert.equal(parseDirectory(path + '?tab=provision&profile=staff').tab, 'staff');
  assert.deepEqual(parseDirectory(path + '?tab=provision&profile=staff&status=ACTIVE').filters, {
    status: 'NO_ACCOUNT',
  });
});
test('empty legacy filters keep the account directory and cannot select a whole profile group', () => {
  for (const query of [
    'tab=staff&unitId=',
    'tab=student&classId=%20+',
    'tab=student&facultyId',
    'tab=student&cohortId=&status=ACTIVE',
    'tab=student&classId=0',
    'tab=staff&unitId=invalid',
  ]) {
    const directory = parseDirectory(path + '?' + query);
    assert.equal(directory.tab, 'accounts', query);
    assert.throws(() => payloadSelection(directory, [], true));
  }
  assert.deepEqual(parseDirectory(path + '?tab=student&classId=&facultyId=3').filters, {
    status: 'NO_ACCOUNT',
    facultyId: '3',
  });
  assert.equal(parseDirectory(path + '?tab=staff&unitId=&status=NO_ACCOUNT').tab, 'staff');
});
test('only a nonblank account target takes priority over provisioning', () => {
  for (const target of ['', '=', '=%20+%09']) {
    assert.equal(parseDirectory(path + '?tab=provision&profile=staff&accountId' + target).tab, 'staff');
  }
  assert.equal(parseDirectory(path + '?tab=provision&profile=staff&accountId=42').tab, 'accounts');
});
test('tab filters and batch scopes do not leak into other tabs or pages', () => {
  const query = parseDirectory(path + '?tab=staff&classId=9&unitId=7&page=3&keyword=CB&status=NO_ACCOUNT&size=50');
  assert.equal(query.page, 3);
  assert.deepEqual(payloadSelection(query, [], true), {
    filters: { unitId: '7', keyword: 'CB', status: 'NO_ACCOUNT' },
  });
  assert.deepEqual(payloadSelection(query, ['90', '90', '91'], false), { profileIds: ['90', '91'] });
  assert.throws(() => payloadSelection(query, [], false));
  assert.equal(parseDirectory(path + '?tab=other&page=-1').tab, 'accounts');
});
const eligible = (id) => ({ profileId: String(id), etag: '"' + String(id).padStart(43, '0') + '"' });
function snapshot() {
  return {
    total: 102,
    selectionVersion: eligible(1).etag,
    counts: { ELIGIBLE: 101, EXISTING: 1, OUT_OF_SCOPE: 0, CONFLICT: 0, MISSING_DATA: 0 },
    eligible: Array.from({ length: 101 }, (_, i) => eligible(i + 1)),
    excluded: [{ profileId: '102', group: 'EXISTING' }],
  };
}
test('U05 – 100 + 1, excludes protected target, keeps exact IDs and only safe reconciliation fields', () => {
  const result = readPreview(snapshot(), { filters: {} });
  assert.deepEqual(
    chunks(result.eligible).map((x) => x.length),
    [100, 1],
  );
  assert.deepEqual(result.eligible[100], { profileId: '101', etag: eligible(101).etag });
  assert.deepEqual(result.excluded, [{ profileId: '102', reason: 'Đã có tài khoản' }]);
  assert.deepEqual(pendingPairs([{ ...result.eligible[0], requestId: 'key' }]), [{ profileId: '1', requestId: 'key' }]);
  assert.deepEqual(
    countResults(1, [
      { profileId: '1', outcome: 'CREATED' },
      { profileId: '1', outcome: 'CREATED', replayed: true },
      { profileId: '2', outcome: 'SKIPPED' },
      { profileId: '3', outcome: 'FAILED' },
      { profileId: '4', state: 'UNKNOWN' },
    ]),
    { created: 1, skipped: 2, failed: 1, unknown: 1 },
  );
});
test('U05 – invalid, missing, repeated, misclassified or out-of-order rows prevent confirmation', () => {
  const data = snapshot();
  for (const change of [
    { selectionVersion: '' },
    { eligible: [] },
    { eligible: [eligible(1), ...data.eligible.slice(0, 100)] },
    { eligible: [eligible(2), eligible(1), ...data.eligible.slice(2)] },
    { eligible: [{ ...eligible(1), etag: 'weak' }, ...data.eligible.slice(1)] },
    { excluded: [{ profileId: '101', group: 'EXISTING' }] },
    { excluded: [{ profileId: '102', group: 'ELIGIBLE' }] },
    { excluded: [{ profileId: '102', group: 'CONFLICT' }] },
    { total: 103 },
  ]) {
    assert.throws(() => readPreview({ ...data, ...change }, { filters: {} }));
  }
  const profileIds = Array.from({ length: 102 }, (_, i) => String(i + 1));
  assert.equal(readPreview(data, { profileIds: [...profileIds].reverse() }).total, 102);
  assert.throws(() => readPreview(data, { profileIds: [...profileIds.slice(1), '103'] }));
});
test('18A – completion only sends verified missing links for one ordinary account', () => {
  const student = {
    profileId: '92',
    profileType: 'student',
    authVerified: true,
    sourcePresent: true,
    identityLinked: false,
  };
  const account = {
    allowedActions: ['completeAccount'],
    status: 'INCOMPLETE',
    profiles: [student, { ...student, profileType: 'staff', identityLinked: true }],
  };
  assert.deepEqual(completeProfiles(account), [{ profileId: '92', profileType: 'student' }]);
  assert.deepEqual(completeProfiles({ ...account, profiles: [] }), []);
  for (const invalid of [
    { rootAdmin: true },
    { allowedActions: [] },
    { profiles: [student, student] },
    { profiles: [{ ...student, authVerified: false }] },
    { profiles: [{ ...student, sourcePresent: false }] },
  ]) {
    assert.throws(() => completeProfiles({ ...account, ...invalid }));
  }
});
test('create account idempotency key reuses on identical retry and rotates when payload changes', () => {
  let seq = 0;
  const gen = () => `key-${++seq}`;
  const base = { tab: 'system', username: 'alice', fullName: 'Alice', email: 'a@dut.udn.vn', reason: 'Create account' };

  const first = resolveCreateIdempotencyKey(undefined, base, gen);
  assert.equal(first.key, 'key-1');

  const sameRetry = resolveCreateIdempotencyKey(first, { ...base }, gen);
  assert.equal(sameRetry.key, 'key-1');

  const editedAfter400 = resolveCreateIdempotencyKey(first, { ...base, email: 'alice2@dut.udn.vn' }, gen);
  assert.equal(editedAfter400.key, 'key-2');
  assert.notEqual(editedAfter400.fingerprint, first.fingerprint);

  assert.equal(retainCreateIdempotencyKey(first, 400), undefined);
  assert.equal(retainCreateIdempotencyKey(first, 422), undefined);
  assert.deepEqual(retainCreateIdempotencyKey(first, 500), first);
  assert.deepEqual(retainCreateIdempotencyKey(first, 503), first);
  assert.deepEqual(retainCreateIdempotencyKey(first, 409), first);
  assert.deepEqual(retainCreateIdempotencyKey(first, undefined), first);
});
test('batch recovery store isolates pending recovery by sessionGeneration and prevents stale clear clobbering', () => {
  const store = createBatchRecoveryStore();
  const sample1 = { tab: 'student', total: 2, excluded: [], rows: [], interrupted: true };
  const sample3 = { tab: 'staff', total: 5, excluded: [], rows: [], interrupted: true };

  store.save('actor-1', 1, sample1);
  assert.deepEqual(store.get('actor-1', 1), sample1);
  assert.equal(store.get('actor-1', 2), undefined);
  // Stale session entry should have been evicted on mismatch so old generation cannot resurrect it
  assert.equal(store.get('actor-1', 1), undefined);

  // Late response from session 1 must NOT wipe active recovery state of session 3
  store.save('actor-1', 3, sample3);
  store.clear('actor-1', 1);
  assert.deepEqual(store.get('actor-1', 3), sample3);
  store.clear('actor-1', 3);
  assert.equal(store.get('actor-1', 3), undefined);
});

test('User directory has only account and provisioning tasks, legacy role links preserve catalog filters', () => {
  assert.deepEqual(tabs.map((tab) => tab.id), ['accounts', 'provision']);
  assert.equal(legacyAuthCatalogUrl(path + '?tab=login-roles&catalogView=functions&keyword=ctsv&active=true&size=50&accountId=secret&returnTo=https://outside.invalid', true),
    '/quan-tri/danh-muc-quyen?catalogView=functions&keyword=ctsv&active=true&size=50');
  assert.equal(legacyAuthCatalogUrl(path + '?tab=login-roles&roleId=2&roleId=3', true),
    '/quan-tri/danh-muc-quyen');
  assert.equal(legacyAuthCatalogUrl(path + '?tab=login-roles', false), path + '?tab=accounts');
  assert.equal(legacyAuthCatalogUrl(path + '?tab=accounts', true), undefined);
});
