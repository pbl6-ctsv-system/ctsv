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
import { drlModuleDescriptor as DRL_MOD } from '../src/features/drl/drlModuleDescriptor.ts';

const RELEASED_DRL_MOD = {
  ...DRL_MOD,
  releasedNavigation: {
    dynamicScopes: ['CA_NHAN', 'LOP', 'DON_VI'],
    managementSubMenuIds: DRL_MOD.managementSubMenus.map((menu) => menu.id),
  },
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

test('renders each management subsystem as its own top-level dropdown without a duplicate root link by default', () => {
  const withExplicitRoot = { ...SECOND_MOD, showManagementRoot: true };
  const snapshot = {
    authzRevision: 'nav-density',
    identity: { userId: '10', studentId: null, staffId: '30' },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: { DRL: ['drl.round.read'], MGHP: ['mghp.round.read'] },
    contextualAreas: {},
    degradedModules: [],
  };
  const state = readyState(snapshot);
  const groups = buildNavigationGroups([RELEASED_DRL_MOD, withExplicitRoot], state, null);
  const links = flattenNavItems(groups);

  assert.equal(groups.find((g) => g.id === 'area-quan-ly-drl')?.label, 'Điểm rèn luyện');
  assert.equal(groups.find((g) => g.id === 'area-quan-ly-mghp-v2')?.label, 'Miễn giảm học phí');
  assert.equal(links.filter((x) => x.path === '/quan-ly/drl').length, 0, 'DRL must not duplicate root link when sub-menus exist');
  assert.equal(links.filter((x) => x.path === '/quan-ly/drl/dot').length, 1);
  assert.equal(links.filter((x) => x.path === '/quan-ly/mghp-v2').length, 1, 'showManagementRoot:true opts in to root link');
  assert.equal(links.filter((x) => x.path === '/quan-ly/mghp-v2/dot').length, 1);

  // Direct route to /quan-ly/<slug> remains accessible when permitted, denied when unpermitted
  assert.equal(resolveAppRoute('/quan-ly/drl', [DRL_MOD], state, null).kind, 'area');
  assert.equal(resolveAppRoute('/quan-ly/mghp-v2', [withExplicitRoot], state, null).kind, 'area');
  const denied = readyState({ ...snapshot, managementPermissions: {} });
  assert.equal(resolveAppRoute('/quan-ly/mghp-v2/dot', [withExplicitRoot], denied, null).kind, 'denied');
});

function readyState(snapshot) {
  return { status: 'ready', snapshot, errorCode: null, refreshErrorCode: null };
}

test('DRL-117 releases assigned unit and restricts semester results to round readers', () => {
  const personalArea = { mode: 'ACTIVE', roleAccess: [], navPermissions: [] };
  const state = readyState({
    authzRevision: 'c5-u1',
    identity: { userId: '10', studentId: '20', staffId: '30' },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: { DRL: ['drl.round.manage'], MGHP: ['mghp.other.permission'] },
    contextualAreas: { DRL: { CA_NHAN: personalArea, LOP: personalArea, DON_VI: personalArea } },
    degradedModules: [],
  });

  const paths = flattenNavItems(buildNavigationGroups([DRL_MOD, SECOND_MOD], state, null))
    .map((item) => item.path);
  assert.deepEqual(paths, ['/ca-nhan/drl', '/lop/drl', '/don-vi/drl', '/quan-ly/drl/dot', '/quan-ly/drl/bieu-mau', '/quan-ly/mghp-v2']);
  assert.equal(resolveAppRoute('/quan-ly/drl/ket-qua', [DRL_MOD], state, null).kind, 'denied');
  const readOnly = readyState({ ...state.snapshot, managementPermissions: { DRL: ['drl.round.read'] } });
  assert.deepEqual(flattenNavItems(buildNavigationGroups([DRL_MOD], readOnly, null)).map(item => item.path),
    ['/ca-nhan/drl', '/lop/drl', '/don-vi/drl', '/quan-ly/drl/dot', '/quan-ly/drl/ket-qua']);
  assert.equal(resolveAppRoute('/quan-ly/drl/bieu-mau', [DRL_MOD], readOnly, null).kind, 'denied');

  for (const route of ['/ca-nhan/drl', '/lop/drl', '/don-vi/drl', '/quan-ly/drl', '/quan-ly/drl/dot', '/quan-ly/drl/bieu-mau']) {
    assert.equal(resolveAppRoute(route, [DRL_MOD], state, null).kind, 'area', route);
  }
  assert.equal(resolveAppRoute('/quan-ly/drl/doi-soat', [DRL_MOD], state, null).kind, 'denied');
});

test('a CA_NHAN-only student can open personal DRL but not class, unit or management URLs', () => {
  const state = readyState({
    authzRevision: 'c3-u1',
    identity: { userId: '101', studentId: '501', staffId: null },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: {},
    contextualAreas: { DRL: {
      CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: ['drl.self.read'] },
    } },
    degradedModules: [],
  });

  assert.equal(resolveAppRoute('/ca-nhan/drl', [DRL_MOD], state, null).kind, 'area');
  for (const path of ['/lop/drl', '/don-vi/drl', '/quan-ly/drl']) {
    const route = resolveAppRoute(path, [DRL_MOD], state, null);
    assert.equal(route.kind, 'denied', path);
    assert.equal(route.reason, 'area_forbidden', path);
  }
});

test('lists a released DRL destination only when the current snapshot also allows it', () => {
  const released = {
    ...DRL_MOD,
    releasedNavigation: { dynamicScopes: ['DON_VI'], managementSubMenuIds: ['drl-config'] },
  };
  const state = readyState({
    authzRevision: 'c5-u1',
    identity: { userId: '10', studentId: '20', staffId: '30' },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: { DRL: ['drl.round.manage'] },
    contextualAreas: { DRL: {
      CA_NHAN: { mode: 'ACTIVE', roleAccess: [], navPermissions: [] },
      DON_VI: { mode: 'HISTORY_ONLY', roleAccess: [], navPermissions: [] },
    } },
    degradedModules: [],
  });

  const links = flattenNavItems(buildNavigationGroups([released], state, null)).map((item) => item.href);
  assert.deepEqual(links, ['/don-vi/drl?roundLifecycle=HISTORY', '/quan-ly/drl/bieu-mau']);

  const revoked = readyState({ ...state.snapshot, managementPermissions: { DRL: ['drl.round.read'] } });
  const afterDenial = flattenNavItems(buildNavigationGroups([released], revoked, null)).map((item) => item.path);
  assert.deepEqual(afterDenial, ['/don-vi/drl'], 'never substitute an unpublished management root');
  assert.equal(resolveAppRoute('/quan-ly/drl/bieu-mau', [released], revoked, null).kind, 'denied');

  const degraded = readyState({
    ...state.snapshot,
    managementPermissions: {},
    contextualAreas: {},
    degradedModules: ['DRL', 'MGHP'],
  });
  const degradedPaths = flattenNavItems(buildNavigationGroups([released, SECOND_MOD], degraded, null))
    .map((item) => item.path);
  assert.deepEqual(degradedPaths, ['/ca-nhan/mghp-v2'], 'release alone cannot advertise a degraded scope');
  assert.equal(resolveAppRoute('/don-vi/drl', [released], degraded, null).degraded, true);

  // FE-5: once CA_NHAN is in releasedNavigation.dynamicScopes, degraded CA_NHAN entry IS surfaced.
  const releasedWithPersonal = {
    ...DRL_MOD,
    releasedNavigation: { dynamicScopes: ['CA_NHAN', 'DON_VI'], managementSubMenuIds: ['drl-config'] },
  };
  const degradedWithPersonalPaths = flattenNavItems(
    buildNavigationGroups([releasedWithPersonal, SECOND_MOD], degraded, null),
  ).map((item) => item.path);
  assert.deepEqual(
    degradedWithPersonalPaths,
    ['/ca-nhan/drl', '/ca-nhan/mghp-v2'],
    'degraded CA_NHAN must surface once CA_NHAN is in releasedNavigation.dynamicScopes',
  );
});

test('a hidden submenu retains its guarded direct route and does not hide another module',()=>{
 const module={...SECOND_MOD,managementSubMenus:SECOND_MOD.managementSubMenus.map(s=>({...s,hideFromNavigation:true}))};
 const snapshot={authzRevision:'hidden-submenu',identity:{userId:'10',studentId:null,staffId:'30'},authFunctions:['ctsv.access'],platformPermissions:[],managementPermissions:{DRL:['drl.round.read'],MGHP:['mghp.round.read']},contextualAreas:{},degradedModules:[]};
 const state=readyState(snapshot),links=flattenNavItems(buildNavigationGroups([DRL_MOD,module],state,null));
 assert.equal(links.some(x=>x.path==='/quan-ly/mghp-v2/dot'),false);
 assert.equal(links.some(x=>x.path==='/quan-ly/drl/dot'),true);
 assert.equal(resolveAppRoute('/quan-ly/mghp-v2/dot',[module],state,null).kind,'area');
 assert.equal(resolveAppRoute('/quan-ly/mghp-v2/dot',[module],readyState({...snapshot,managementPermissions:{}}),null).kind,'denied');
});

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

  const groups = buildNavigationGroups([RELEASED_DRL_MOD, SECOND_MOD], readyState(snapshot), authProfile);
  assert.deepEqual(
    groups.map((g) => g.id),
    ['home', 'area-ca-nhan', 'area-lop', 'area-don-vi', 'area-quan-ly-drl', 'area-quan-ly-mghp-v2', 'platform-admin'],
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

  // Management subsystems each form their own top-level dropdown (like platform-admin), listing only granted sub-menus
  const drlGroup = groups.find((g) => g.id === 'area-quan-ly-drl');
  assert.equal(drlGroup.label, 'Điểm rèn luyện');
  assert.deepEqual(
    drlGroup.items.map((i) => i.path),
    ['/quan-ly/drl/dot', '/quan-ly/drl/ket-qua', '/quan-ly/drl/bieu-mau', '/quan-ly/drl/doi-soat'],
  );
  const mghpGroup = groups.find((g) => g.id === 'area-quan-ly-mghp-v2');
  assert.equal(mghpGroup.label, 'Miễn giảm học phí');
  assert.deepEqual(mghpGroup.items.map((i) => i.path), ['/quan-ly/mghp-v2/dot']);

  // Platform admin has both CTSV admin pages + Auth admin page
  const admin = groups.find((g) => g.id === 'platform-admin');
  assert.deepEqual(
    admin.items.map((i) => i.path),
    ['/quan-tri/phan-quyen', '/quan-tri/dong-bo', '/quan-tri/tai-khoan'],
  );

  // Flattened nav list exposes permitted routes (includes bieu-mau via drl.round.manage and doi-soat via drl.signing.reconcile)
  const flatPaths = flattenNavItems(groups).map((item) => item.path);
  assert.ok(flatPaths.includes('/quan-ly/drl/doi-soat'));
  assert.ok(flatPaths.includes('/quan-ly/drl/bieu-mau'));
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

  const groups = buildNavigationGroups([RELEASED_DRL_MOD], state, null);
  const paths = flattenNavItems(groups).map((i) => i.path);
  assert.ok(paths.includes('/quan-tri/phan-quyen'));
  assert.ok(!paths.includes('/quan-tri/dong-bo'), 'Unticked ctsv.sync.manage must hide /quan-tri/dong-bo');
  assert.ok(paths.includes('/quan-ly/drl/dot'));
  assert.ok(paths.includes('/quan-ly/drl/ket-qua'));
  assert.ok(!paths.includes('/quan-ly/drl/bieu-mau'), 'Denied drl.round.manage must hide /quan-ly/drl/bieu-mau');
  assert.ok(!paths.includes('/quan-ly/drl/doi-soat'), 'Denied drl.signing.reconcile must hide sub-menu');

  // Direct URL checks
  assert.equal(resolveAppRoute('/quan-tri/dong-bo', [DRL_MOD], state, null).kind, 'denied');
  assert.equal(resolveAppRoute('/quan-ly/drl/bieu-mau', [DRL_MOD], state, null).kind, 'denied');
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

  // Verify real production DRL descriptor (imported directly) and drlModule.tsx wiring against V99 catalogue
  assert.deepEqual(
    DRL_MOD.managementSubMenus.map((m) => ({
      id: m.id,
      slug: m.slug,
      label: m.label,
      requiredPermissions: m.requiredPermissions,
    })),
    [
      {
        id: 'drl-rounds',
        slug: 'dot',
        label: 'Đợt đánh giá ĐRL',
        requiredPermissions: ['drl.round.read', 'drl.round.manage', 'drl.record.review', 'drl.record.adjust', 'drl.round.approve'],
      },
      {
        id: 'drl-results',
        slug: 'ket-qua',
        label: 'Kết quả & Thống kê',
        requiredPermissions: ['drl.round.read'],
      },
      {
        id: 'drl-config',
        slug: 'bieu-mau',
        label: 'Biểu mẫu tiêu chí',
        requiredPermissions: ['drl.round.manage'],
      },
      {
        id: 'drl-reconcile',
        slug: 'doi-soat',
        label: 'Đối soát ký số',
        requiredPermissions: ['drl.signing.reconcile'],
      },
    ],
  );
  const allDrlMenuPerms = DRL_MOD.managementSubMenus.flatMap((m) => m.requiredPermissions);
  for (const retired of ['drl.config.manage', 'drl.approval.read', 'drl.unit.manage', 'ctsv.files.uploadDocument', 'drl.template.read']) {
    assert.ok(!allDrlMenuPerms.includes(retired), `drlModuleDescriptor must not reference retired/invalid ${retired}`);
  }
  const drlModSrc = readFileSync(new URL('../src/features/drl/drlModule.tsx', import.meta.url), 'utf8');
  assert.ok(drlModSrc.includes('...drlModuleDescriptor'), 'drlModule.tsx must spread drlModuleDescriptor directly');
});

test('ignores inactive auth functions, honors any-of requiredPermissions, and prefers nearest surviving ancestor on fallback', () => {
  const snapshot = {
    authzRevision: 'c5-u1',
    identity: { userId: '15', studentId: '25', staffId: '35' },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: {
      DRL: ['drl.round.approve'], // drl.round.read unticked, drl.round.approve still opens /quan-ly/drl/dot via any-of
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
  const groups = buildNavigationGroups([RELEASED_DRL_MOD], state, inactiveAuth);
  const paths = flattenNavItems(groups).map((i) => i.path);
  assert.ok(!paths.includes('/quan-tri/tai-khoan'), 'active:false must NOT grant Auth admin menu');
  assert.ok(!paths.includes('/quan-tri/danh-muc-quyen'), 'active:false must NOT grant Auth RBAC menu');
  assert.equal(resolveAppRoute('/quan-tri/tai-khoan', [DRL_MOD], state, inactiveAuth).kind, 'denied');

  // any-of requiredPermissions: drl.round.approve alone keeps /quan-ly/drl/dot accessible, while /ket-qua requires drl.round.read
  assert.ok(paths.includes('/quan-ly/drl/dot'));
  assert.ok(!paths.includes('/quan-ly/drl/ket-qua'));
  const dotRoute = resolveAppRoute('/quan-ly/drl/dot', [DRL_MOD], state, inactiveAuth);
  assert.equal(dotRoute.kind, 'area');
  assert.equal(dotRoute.activeSubMenu?.slug, 'dot');

  // Nearest surviving sibling in the same management subsystem: revoking /quan-ly/drl/doi-soat lands on /quan-ly/drl/dot (NOT /ca-nhan/drl)
  assert.equal(pickFallbackPath(groups, '/quan-ly/drl/doi-soat'), '/quan-ly/drl/dot');
});
