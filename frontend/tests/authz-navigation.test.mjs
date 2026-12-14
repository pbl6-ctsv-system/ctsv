import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import {
  buildNavigationGroups,
  flattenNavItems,
  isLegacyPath,
  pickFallbackPath,
  resolveAppRoute,
} from '../src/app/navigation/area-model.ts';

const DRL_MOD = {
  code: 'DRL',
  slug: 'drl',
  label: 'Điểm rèn luyện',
  description: 'Đánh giá và tổng hợp điểm rèn luyện sinh viên',
  managementSubMenus: [
    { id: 'drl-rounds', slug: 'dot', label: 'Đợt đánh giá ĐRL', description: 'Theo dõi các đợt ĐRL', requiredPermissions: ['drl.round.read'] },
    { id: 'drl-manage', slug: 'quan-ly-dot', label: 'Thiết lập & quản lý đợt', description: 'Tạo, mở và điều chỉnh đợt', requiredPermissions: ['drl.round.manage'] },
    { id: 'drl-config', slug: 'bieu-mau', label: 'Biểu mẫu tiêu chí', description: 'Quản lý biểu mẫu đánh giá', requiredPermissions: ['drl.config.manage'] },
    { id: 'drl-records', slug: 'ket-qua', label: 'Tiếp nhận & điều chỉnh kết quả', description: 'Xác nhận bàn giao và điều chỉnh điểm', requiredPermissions: ['drl.record.review', 'drl.record.adjust'] },
    { id: 'drl-approve', slug: 'phe-duyet', label: 'Rà soát & Công bố', description: 'Duyệt và công bố kết quả', requiredPermissions: ['drl.approval.read', 'drl.round.approve'] },
    { id: 'drl-reconcile', slug: 'doi-soat', label: 'Đối soát ký số', description: 'Xử lý lượt ký chờ đối soát', requiredPermissions: ['drl.signing.reconcile'] },
  ],
};

const SECOND_MOD = {
  code: 'MGHP',
  slug: 'mghp-v2',
  label: 'Miễn giảm học phí',
  description: 'Phân hệ cắm thử thứ 2 không sửa lõi',
  managementSubMenus: [
    { id: 'mghp-v2-rounds', slug: 'dot', label: 'Đợt xét MGHP', description: 'Quản lý đợt MGHP', requiredPermissions: ['mghp.round.read'] },
  ],
};

test('module can hide a duplicate management root without changing other modules or direct-route guards', () => {
  const module = {...SECOND_MOD, showManagementRoot:false};
  const snapshot={authzRevision:'nav-density',identity:{userId:'10',studentId:null,staffId:'30'},authFunctions:['ctsv.access'],platformPermissions:[],managementPermissions:{DRL:['drl.round.read'],MGHP:['mghp.round.read']},contextualAreas:{},degradedModules:[]};
  const state=readyState(snapshot);
  const links=flattenNavItems(buildNavigationGroups([DRL_MOD,module],state,null));
  assert.equal(links.filter(x=>x.path==='/quan-ly/mghp-v2').length,0);
  assert.equal(links.filter(x=>x.path==='/quan-ly/mghp-v2/dot').length,1);
  assert.equal(links.filter(x=>x.path==='/quan-ly/drl').length,1);
  assert.equal(resolveAppRoute('/quan-ly/mghp-v2',[module],state,null).kind,'area');
  const denied=readyState({...snapshot,managementPermissions:{}});
  assert.equal(resolveAppRoute('/quan-ly/mghp-v2/dot',[module],denied,null).kind,'denied');
});

function readyState(snapshot) {
  return { status: 'ready', snapshot, errorCode: null, refreshErrorCode: null };
}

test('builds 5 generic area groups, supports 2nd subsystem without core changes, and applies HISTORY_ONLY badge & query', () => {
  const snapshot = {
    authzRevision: 'c3-u1',
    identity: { userId: '10', studentId: '20', staffId: '30' },
    authFunctions: ['ctsv.access', 'auth.accounts.manage'],
    platformPermissions: ['ctsv.roles.manage', 'ctsv.sync.manage'],
    managementPermissions: {
      DRL: ['drl.round.read', 'drl.round.manage', 'drl.signing.reconcile'],
      MGHP: ['mghp.round.read'],
    },
    contextualAreas: {
      DRL: {
        CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: ['drl.self.read'] },
        LOP: {
          mode: 'ACTIVE',
          roleAccess: [
            { roleCode: 'gvcn', mode: 'ACTIVE' },
            { roleCode: 'lop_truong', mode: 'HISTORY_ONLY' },
          ],
          navPermissions: ['drl.class.read'],
        },
        DON_VI: { mode: 'HISTORY_ONLY', roleAccess: [{ roleCode: 'khoa', mode: 'HISTORY_ONLY' }], navPermissions: ['drl.unit.read'] },
      },
      MGHP: {
        CA_NHAN: { mode: 'HISTORY_ONLY', roleAccess: [{ roleCode: 'sinh_vien', mode: 'HISTORY_ONLY' }], navPermissions: ['mghp.self.read'] },
      },
    },
    degradedModules: [],
  };

  const authProfile = {
    accountId: 'acc-1',
    username: 'super.user',
    functions: [{ code: 'auth.accounts.manage', active: true }],
  };

  const groups = buildNavigationGroups([DRL_MOD, SECOND_MOD], readyState(snapshot), authProfile);
  assert.deepEqual(
    groups.map((g) => g.id),
    ['home', 'area-ca-nhan', 'area-lop', 'area-don-vi', 'area-quan-ly', 'platform-admin'],
  );

  // CA_NHAN contains both DRL (ACTIVE) and MGHP (HISTORY_ONLY)
  const caNhan = groups.find((g) => g.id === 'area-ca-nhan');
  assert.equal(caNhan.items.length, 2);
  assert.equal(caNhan.items[0].href, '/ca-nhan/drl?roundLifecycle=ACTIVE');
  assert.equal(caNhan.items[0].badge, undefined);
  assert.equal(caNhan.items[1].href, '/ca-nhan/mghp-v2?roundLifecycle=HISTORY');
  assert.equal(caNhan.items[1].badge, 'Chỉ xem lịch sử');

  // DON_VI HISTORY_ONLY carries badge & ?roundLifecycle=HISTORY
  const donVi = groups.find((g) => g.id === 'area-don-vi');
  assert.equal(donVi.items[0].badge, 'Chỉ xem lịch sử');
  assert.equal(donVi.items[0].href, '/don-vi/drl?roundLifecycle=HISTORY');

  // QUAN_LY shows only granted static sub-menus (drl.round.read, drl.round.manage, drl.signing.reconcile; NOT template/approve)
  const quanLy = groups.find((g) => g.id === 'area-quan-ly');
  const drlMgmtPaths = quanLy.items.filter((i) => i.subsystem === 'DRL').map((i) => i.path);
  assert.deepEqual(drlMgmtPaths, ['/quan-ly/drl', '/quan-ly/drl/dot', '/quan-ly/drl/quan-ly-dot', '/quan-ly/drl/doi-soat']);

  // Platform admin has both CTSV admin pages + Auth admin page
  const admin = groups.find((g) => g.id === 'platform-admin');
  assert.deepEqual(
    admin.items.map((i) => i.path),
    ['/quan-tri/phan-quyen', '/quan-tri/dong-bo', '/quan-tri/tai-khoan'],
  );

  // Flattened nav list exposes permitted routes only (omits ungranted bieu-mau)
  const flatPaths = flattenNavItems(groups).map((item) => item.path);
  assert.ok(flatPaths.includes('/quan-ly/drl/doi-soat'));
  assert.ok(!flatPaths.includes('/quan-ly/drl/bieu-mau'));
});

test('DENY removes static sub-menus on Sidebar and blocks direct URL to denied sub-menu & unticked ctsv.sync.manage', () => {
  const snapshot = {
    authzRevision: 'c4-u2',
    identity: { userId: '11', studentId: null, staffId: '31' },
    authFunctions: ['ctsv.access'],
    platformPermissions: ['ctsv.roles.manage'], // ctsv.sync.manage unticked (DENY)
    managementPermissions: {
      DRL: ['drl.round.read'], // drl.round.manage & drl.signing.reconcile unticked (DENY)
    },
    contextualAreas: {},
    degradedModules: [],
  };
  const state = readyState(snapshot);

  const groups = buildNavigationGroups([DRL_MOD], state, null);
  const paths = flattenNavItems(groups).map((i) => i.path);
  assert.ok(paths.includes('/quan-tri/phan-quyen'));
  assert.ok(!paths.includes('/quan-tri/dong-bo'), 'Unticked ctsv.sync.manage must hide /quan-tri/dong-bo');
  assert.ok(paths.includes('/quan-ly/drl/dot'));
  assert.ok(!paths.includes('/quan-ly/drl/doi-soat'), 'Denied drl.signing.reconcile must hide sub-menu');

  // Direct URL checks
  assert.equal(resolveAppRoute('/quan-tri/dong-bo', [DRL_MOD], state, null).kind, 'denied');
  assert.equal(resolveAppRoute('/quan-ly/drl/doi-soat', [DRL_MOD], state, null).kind, 'denied');
  assert.equal(resolveAppRoute('/ca-nhan/drl', [DRL_MOD], state, null).kind, 'denied');

  // Allowed sub-menu detail deep-link passes through to page (backend decides 200 vs 404 anti-IDOR)
  const detail = resolveAppRoute('/quan-ly/drl/dot/42', [DRL_MOD], state, null);
  assert.equal(detail.kind, 'area');
  assert.equal(detail.activeSubMenu?.slug, 'dot');
  assert.equal(detail.subPath, '/42');
});

test('pure AUTH_ADMIN with 403 CTSV access_denied still accesses Auth admin pages while CTSV routes stay blocked', () => {
  const deniedCtsv = { status: 'access_denied', snapshot: null, errorCode: 'CTSV_ACCESS_DENIED', refreshErrorCode: null };
  const authProfile = {
    accountId: 'acc-auth-only',
    username: 'auth.admin',
    functions: [
      { code: 'auth.accounts.manage', active: true },
      { code: 'auth.rbac.read', active: true },
    ],
  };

  const groups = buildNavigationGroups([DRL_MOD], deniedCtsv, authProfile);
  assert.deepEqual(
    flattenNavItems(groups).map((i) => i.path),
    ['/quan-tri/tai-khoan'],
  );
  assert.equal(resolveAppRoute('/quan-tri/danh-muc-quyen', [DRL_MOD], deniedCtsv, authProfile).view, 'rbac');

  const authRoute = resolveAppRoute('/quan-tri/tai-khoan', [DRL_MOD], deniedCtsv, authProfile);
  assert.equal(authRoute.kind, 'auth_admin');
  assert.equal(authRoute.view, 'auth');

  const ctsvAdminRoute = resolveAppRoute('/quan-tri/phan-quyen', [DRL_MOD], deniedCtsv, authProfile);
  assert.equal(ctsvAdminRoute.kind, 'denied');
  assert.equal(ctsvAdminRoute.reason, 'ctsv_access_denied');

  const drlRoute = resolveAppRoute('/ca-nhan/drl', [DRL_MOD], deniedCtsv, authProfile);
  assert.equal(drlRoute.kind, 'denied');
  assert.equal(drlRoute.reason, 'ctsv_access_denied');
});

test('recognizes lazy legacy URLs, handles degradedModules on dynamic scopes, picks nearest fallback, and has 0 DRL hardcoding', () => {
  assert.equal(isLegacyPath('/mghp/ho-so'), true);
  assert.equal(isLegacyPath('/shcn/dot-sinh-hoat'), true);
  assert.equal(isLegacyPath('/hoc-bong/kkht/dot-xet'), true);
  assert.equal(isLegacyPath('/du-lieu-nen/sinh-vien'), true);
  assert.equal(isLegacyPath('/quan-tri/phan-quyen-mghp'), true);
  assert.equal(isLegacyPath('/thong-bao'), true);
  assert.equal(isLegacyPath('/ca-nhan/drl'), false);
  assert.equal(isLegacyPath('/quan-tri/phan-quyen'), false);

  const degradedState = readyState({
    authzRevision: 'c3-u1',
    identity: { userId: '12', studentId: '22', staffId: null },
    authFunctions: ['ctsv.access'],
    platformPermissions: ['ctsv.roles.manage'],
    managementPermissions: {},
    contextualAreas: {},
    degradedModules: ['DRL'],
  });

  // Dynamic DRL area resolves as degraded (not false 403) so DrlAreaPage can show Retry
  const degradedRoute = resolveAppRoute('/ca-nhan/drl', [DRL_MOD], degradedState, null);
  assert.equal(degradedRoute.kind, 'area');
  assert.equal(degradedRoute.degraded, true);

  // Legacy URL resolves as legacy (for lazy LegacyAdapter)
  assert.equal(resolveAppRoute('/mghp/ho-so', [DRL_MOD], degradedState, null).kind, 'legacy');
  // Unknown path resolves as missing
  assert.equal(resolveAppRoute('/khong-ton-tai', [DRL_MOD], degradedState, null).kind, 'missing');

  // Fallback path picks first valid non-degraded route
  const groups = buildNavigationGroups([DRL_MOD], degradedState, null);
  assert.equal(pickFallbackPath(groups), '/quan-tri/phan-quyen');

  // Zero DRL hardcoding inside shared/authz and app/navigation/area-model.ts
  for (const rel of ['src/shared/authz/authzStore.ts', 'src/shared/api/http.ts', 'src/app/navigation/area-model.ts']) {
    const src = readFileSync(new URL('../' + rel, import.meta.url), 'utf8');
    assert.ok(!/\bDRL\b|'drl'|"drl"|drl\./.test(src), `${rel} must not hardcode DRL`);
  }

  // Verify real V61/V66 catalogue codes in drlModule.tsx (no fabricated drl.template.read / drl.self.submit)
  const drlModSrc = readFileSync(new URL('../src/features/drl/drlModule.tsx', import.meta.url), 'utf8');
  assert.ok(drlModSrc.includes("'drl.config.manage'"), 'drlModule must use real drl.config.manage code');
  assert.ok(drlModSrc.includes("'drl.approval.read'"), 'drlModule must include drl.approval.read');
  assert.ok(!drlModSrc.includes('drl.template.read'), 'Must not contain non-existent drl.template.read');
});

test('ignores inactive auth functions, honors any-of requiredPermissions, and prefers nearest surviving ancestor on fallback', () => {
  const snapshot = {
    authzRevision: 'c5-u1',
    identity: { userId: '15', studentId: '25', staffId: '35' },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: {
      DRL: ['drl.round.read', 'drl.approval.read'], // drl.round.approve unticked, drl.approval.read still active
    },
    contextualAreas: {
      DRL: {
        CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: ['drl.self.read'] },
      },
    },
    degradedModules: [],
  };
  const inactiveAuth = {
    accountId: 'acc-inact',
    username: 'inactive.auth',
    functions: [
      { code: 'auth.accounts.manage', active: false },
      { code: 'auth.rbac.read', active: false },
    ],
  };

  const state = readyState(snapshot);
  const groups = buildNavigationGroups([DRL_MOD], state, inactiveAuth);
  const paths = flattenNavItems(groups).map((i) => i.path);
  assert.ok(!paths.includes('/quan-tri/tai-khoan'), 'active:false must NOT grant Auth admin menu');
  assert.ok(!paths.includes('/quan-tri/danh-muc-quyen'), 'active:false must NOT grant Auth RBAC menu');
  assert.equal(resolveAppRoute('/quan-tri/tai-khoan', [DRL_MOD], state, inactiveAuth).kind, 'denied');

  // any-of requiredPermissions: drl.approval.read keeps /quan-ly/drl/phe-duyet accessible
  assert.ok(paths.includes('/quan-ly/drl/phe-duyet'));
  const approveRoute = resolveAppRoute('/quan-ly/drl/phe-duyet', [DRL_MOD], state, inactiveAuth);
  assert.equal(approveRoute.kind, 'area');
  assert.equal(approveRoute.activeSubMenu?.slug, 'phe-duyet');

  // Nearest surviving ancestor fallback: revoking /quan-ly/drl/doi-soat lands on /quan-ly/drl (NOT /ca-nhan/drl)
  assert.equal(pickFallbackPath(groups, '/quan-ly/drl/doi-soat'), '/quan-ly/drl');
});
