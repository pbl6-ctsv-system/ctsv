// Stateful HTTP stub faithful to AUTHZ-05 for AUTHZ-07 real-browser Playwright verification (0 DB writes).
import assert from 'node:assert/strict';

export const BASE_ADMIN = '/api/ctsv/nen-tang/quan-tri/phan-quyen';
export const UUID_V4_LOWER =
  /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
export const STRONG_ETAG = /^"[^"\s,]+"$/;

export function createAdminFixtures(extraSubsystem = null) {
  let nextGrantId = 200;
  let nextUserId = 300;
  let etagCounter = 1;
  const nextEtag = (prefix) => `"${prefix}-v${etagCounter++}"`;

  // Mirrors real AuthzCatalogAdminService.java (backend returns SubsystemCode.values() for non-admin roles,
  // while dbo.quyen in V66 contains ONLY CTSV + DRL permissions — UI must derive active modules from GET /quyen!)
  const subsystemSupported = extraSubsystem
    ? ['DRL', 'MGHP', 'HOC_BONG', 'SHCN', extraSubsystem]
    : ['DRL', 'MGHP', 'HOC_BONG', 'SHCN'];

  const roles = [
    {
      roleCode: 'admin_ctsv',
      name: 'Quản trị hệ thống',
      assignmentType: 'GAN_TRUC_TIEP',
      defaultScope: 'TOAN_TRUONG',
      active: true,
      protected: true,
      supportedModuleCodes: ['CTSV'],
      permissionCount: 2,
      etag: '"role-admin_ctsv-v1"',
    },
    {
      roleCode: 'cv_ctsv',
      name: 'Chuyên viên CTSV',
      assignmentType: 'GAN_TRUC_TIEP',
      defaultScope: 'TOAN_TRUONG',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 5,
      etag: '"role-cv_ctsv-v1"',
    },
    {
      roleCode: 'pho_truong_phong',
      name: 'Phó Trưởng phòng CTSV',
      assignmentType: 'GAN_TRUC_TIEP',
      defaultScope: 'TOAN_TRUONG',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 2,
      etag: '"role-pho_truong_phong-v1"',
    },
    {
      roleCode: 'pho_hieu_truong',
      name: 'Phó Hiệu trưởng',
      assignmentType: 'GAN_TRUC_TIEP',
      defaultScope: 'TOAN_TRUONG',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 1,
      etag: '"role-pho_hieu_truong-v1"',
    },
    {
      roleCode: 'khoa',
      name: 'Đại diện Khoa',
      assignmentType: 'SUY_DIEN_DONG',
      defaultScope: 'DON_VI',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 2,
      etag: '"role-khoa-v1"',
    },
    {
      roleCode: 'gvcn',
      name: 'Giáo viên chủ nhiệm',
      assignmentType: 'SUY_DIEN_DONG',
      defaultScope: 'LOP',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 2,
      etag: '"role-gvcn-v1"',
    },
    {
      roleCode: 'lop_truong',
      name: 'Lớp trưởng',
      assignmentType: 'SUY_DIEN_DONG',
      defaultScope: 'LOP',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 2,
      etag: '"role-lop_truong-v1"',
    },
    {
      roleCode: 'sinh_vien',
      name: 'Sinh viên',
      assignmentType: 'SUY_DIEN_DONG',
      defaultScope: 'CA_NHAN',
      active: true,
      protected: false,
      supportedModuleCodes: subsystemSupported,
      permissionCount: 2,
      etag: '"role-sinh_vien-v1"',
    },
  ];

  const permissions = [
    {
      permissionCode: 'ctsv.roles.manage',
      moduleCode: 'CTSV',
      readOnly: false,
      active: true,
      protected: true,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-roles-v1"',
    },
    {
      permissionCode: 'ctsv.users.manage', moduleCode: 'CTSV', readOnly: false,
      active: true, protected: false, supportedScopes: ['TOAN_TRUONG'], etag: '"perm-users-v1"',
    },
    {
      permissionCode: 'ctsv.sync.manage',
      moduleCode: 'CTSV',
      readOnly: false,
      active: true,
      protected: false,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-sync-v1"',
    },
    {
      permissionCode: 'drl.round.manage',
      moduleCode: 'DRL',
      readOnly: false,
      active: true,
      protected: false,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-drl-round-v1"',
    },
    {
      permissionCode: 'drl.signing.reconcile',
      moduleCode: 'DRL',
      readOnly: false,
      active: true,
      protected: false,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-drl-reconcile-v1"',
    },
    {
      permissionCode: 'drl.record.adjust',
      moduleCode: 'DRL',
      readOnly: false,
      active: false,
      protected: false,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-drl-adjust-v1"',
    },
    {
      permissionCode: 'drl.round.read',
      moduleCode: 'DRL',
      readOnly: true,
      active: true,
      protected: false,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-drl-round-read-v1"',
    },
    {
      permissionCode: 'drl.round.approve',
      moduleCode: 'DRL',
      readOnly: false,
      active: true,
      protected: false,
      supportedScopes: ['TOAN_TRUONG'],
      etag: '"perm-drl-approve-v1"',
    },
    ...(extraSubsystem
      ? [
          {
            permissionCode: 'ext.round.manage',
            moduleCode: extraSubsystem,
            readOnly: false,
            active: true,
            protected: false,
            supportedScopes: ['TOAN_TRUONG'],
            etag: '"perm-ext-round-v1"',
          },
          {
            permissionCode: 'ext.decision.manage',
            moduleCode: extraSubsystem,
            readOnly: false,
            active: true,
            protected: false,
            supportedScopes: ['TOAN_TRUONG'],
            etag: '"perm-ext-decision-v1"',
          },
        ]
      : []),
  ];

  // Track per-role rowversion faithfully matching AuthzCatalogAdminService.java (PUT bumps vai_tro.rowversion!)
  const roleRowVersion = new Map(roles.map((r) => [r.roleCode, 1]));
  const opaqueTemplateEtag = (roleCode, moduleCode, rev) =>
    `"opaque_${roleCode}_${moduleCode}_rv${roleRowVersion.get(roleCode) ?? 1}_r${rev}"`;

  const templates = new Map([
    [
      'admin_ctsv:CTSV',
      {
        roleCode: 'admin_ctsv',
        moduleCode: 'CTSV',
        rev: 1,
        permissions: [
          {
            permissionCode: 'ctsv.roles.manage',
            requiredScope: 'TOAN_TRUONG',
            readOnly: false,
            granted: true,
            locked: true,
            permissionActive: true,
          },
          {
            permissionCode: 'ctsv.users.manage', requiredScope: 'TOAN_TRUONG', readOnly: false,
            granted: true, locked: false, permissionActive: true,
          },
          {
            permissionCode: 'ctsv.sync.manage',
            requiredScope: 'TOAN_TRUONG',
            readOnly: false,
            granted: true,
            locked: false,
            permissionActive: true,
          },
        ],
      },
    ],
    [
      'cv_ctsv:DRL',
      {
        roleCode: 'cv_ctsv',
        moduleCode: 'DRL',
        rev: 1,
        permissions: [
          {
            permissionCode: 'drl.round.manage',
            requiredScope: 'TOAN_TRUONG',
            readOnly: false,
            granted: true,
            locked: false,
            permissionActive: true,
          },
          {
            permissionCode: 'drl.signing.reconcile',
            requiredScope: 'TOAN_TRUONG',
            readOnly: false,
            granted: true,
            locked: false,
            permissionActive: true,
          },
          {
            permissionCode: 'drl.record.adjust',
            requiredScope: 'TOAN_TRUONG',
            readOnly: false,
            granted: true,
            locked: false,
            permissionActive: false,
          },
          {
            permissionCode: 'drl.round.read',
            requiredScope: 'TOAN_TRUONG',
            readOnly: true,
            granted: false,
            locked: false,
            permissionActive: true,
          },
        ],
      },
    ],
    ...(extraSubsystem
      ? [
          [
            `cv_ctsv:${extraSubsystem}`,
            {
              roleCode: 'cv_ctsv',
              moduleCode: extraSubsystem,
              rev: 1,
              permissions: [
                {
                  permissionCode: 'ext.round.manage',
                  requiredScope: 'TOAN_TRUONG',
                  readOnly: false,
                  granted: true,
                  locked: false,
                  permissionActive: true,
                },
                {
                  permissionCode: 'ext.decision.manage',
                  requiredScope: 'TOAN_TRUONG',
                  readOnly: false,
                  granted: false,
                  locked: false,
                  permissionActive: true,
                },
              ],
            },
          ],
        ]
      : []),
    [
      'pho_truong_phong:DRL',
      {
        roleCode: 'pho_truong_phong',
        moduleCode: 'DRL',
        rev: 1,
        permissions: [
          {
            permissionCode: 'drl.round.read',
            requiredScope: 'TOAN_TRUONG',
            readOnly: true,
            granted: true,
            locked: false,
            permissionActive: true,
          },
          {
            permissionCode: 'drl.round.approve',
            requiredScope: 'TOAN_TRUONG',
            readOnly: false,
            granted: true,
            locked: false,
            permissionActive: true,
          },
        ],
      },
    ],
  ]);

  const identities = [
    {
      userId: '1',
      fullName: 'Quản trị CTSV Gốc',
      email: 'admin@dut.udn.vn',
      active: true,
      staffId: null,
      studentId: null,
      accountIds: ['00000000-0000-4000-8000-000000000001'],
      authzVersion: 3,
      etag: '"id-1-v1"',
    },
    {
      userId: '10',
      fullName: 'Nguyễn Thị Chuyên Viên',
      email: 'chuyenvien.drl@dut.udn.vn',
      active: true,
      staffId: '201',
      studentId: null,
      accountIds: ['00000000-0000-4000-8000-000000000010'],
      authzVersion: 1,
      etag: '"id-10-v1"',
    },
    {
      userId: '11',
      fullName: 'Trần Văn Chưa Có Hồ Sơ CB',
      email: 'nostaff@dut.udn.vn',
      active: true,
      staffId: null,
      studentId: '501',
      accountIds: ['00000000-0000-4000-8000-000000000011'],
      authzVersion: 1,
      etag: '"id-11-v1"',
    },
    {
      userId: '12',
      fullName: 'Tài Khoản Đang Khóa',
      email: 'locked.user@dut.udn.vn',
      active: false,
      staffId: '299',
      studentId: null,
      accountIds: ['00000000-0000-4000-8000-000000000012'],
      authzVersion: 1,
      etag: '"id-12-v1"',
    },
  ];

  const unactivatedAccounts = [
    {
      accountId: '11111111-1111-4111-8111-111111111101',
      username: 'pending.p1.01',
      active: true,
      ctsvAccess: true,
      verifiedProfileLinks: [{ sourceSystem: 'HRM', profileType: 'staff', sourceId: 'CB-701' }],
    },
    ...Array.from({ length: 12 }, (_, idx) => ({
      accountId: `11111111-1111-4111-8111-1111111112${String(idx).padStart(2, '0')}`,
      username: `pending.extra.${String(idx + 2).padStart(2, '0')}`,
      active: true,
      ctsvAccess: idx % 2 === 0,
      verifiedProfileLinks: [],
    })),
  ];

  const unboundProfilesByAccount = new Map([
    [
      '11111111-1111-4111-8111-111111111101',
      [
        {
          profileId: '301',
          profileType: 'staff',
          sourceSystem: 'HRM',
          sourceId: 'CB-701',
          code: 'CB701',
          fullName: 'Lê Minh Cán Bộ Mới',
        },
      ],
    ],
    [
      '22222222-2222-4222-8222-222222222299',
      [
        {
          profileId: '301',
          profileType: 'staff',
          sourceSystem: 'HRM',
          sourceId: 'CB-NEW-1',
          code: 'CB301',
          fullName: 'Phạm Hồng Chuyên Viên Mới',
        },
        {
          profileId: '401',
          profileType: 'student',
          sourceSystem: 'DAOTAO',
          sourceId: 'SV-NEW-1',
          code: '102240401',
          fullName: 'Phạm Hồng Chuyên Viên Mới',
        },
      ],
    ],
  ]);

  const grants = [
    {
      grantId: '100',
      userId: '1',
      fullName: 'Quản trị CTSV Gốc',
      email: 'admin@dut.udn.vn',
      roleCode: 'admin_ctsv',
      roleName: 'Quản trị hệ thống',
      moduleCode: 'CTSV',
      grantStatus: 'ACTIVE',
      effectiveFrom: '2026-01-01T00:00:00Z',
      effectiveTo: null,
      denied: [],
      inactiveDenied: [],
      etag: '"grant-100-v1"',
    },
    {
      grantId: '101',
      userId: '10',
      fullName: 'Nguyễn Thị Chuyên Viên',
      email: 'chuyenvien.drl@dut.udn.vn',
      roleCode: 'cv_ctsv',
      roleName: 'Chuyên viên CTSV',
      moduleCode: 'DRL',
      grantStatus: 'ACTIVE',
      effectiveFrom: '2026-10-01T00:00:00Z',
      effectiveTo: '2027-06-30T00:00:00Z',
      denied: ['drl.signing.reconcile'],
      inactiveDenied: ['drl.legacy.old'],
      etag: '"grant-101-v1"',
    },
    {
      grantId: '102',
      userId: '10',
      fullName: 'Nguyễn Thị Chuyên Viên',
      email: 'chuyenvien.drl@dut.udn.vn',
      roleCode: 'pho_truong_phong',
      roleName: 'Phó Trưởng phòng CTSV',
      moduleCode: 'DRL',
      grantStatus: 'SCHEDULED',
      effectiveFrom: '2027-01-01T00:00:00Z',
      effectiveTo: '2027-08-01T00:00:00Z',
      denied: [],
      inactiveDenied: [],
      etag: '"grant-102-v1"',
    },
    {
      grantId: '103',
      userId: '10',
      fullName: 'Nguyễn Thị Chuyên Viên',
      email: 'chuyenvien.drl@dut.udn.vn',
      roleCode: 'cv_ctsv',
      roleName: 'Chuyên viên CTSV',
      moduleCode: 'DRL',
      grantStatus: 'ENDED',
      effectiveFrom: '2025-01-01T00:00:00Z',
      effectiveTo: '2025-12-31T00:00:00Z',
      denied: [],
      inactiveDenied: [],
      etag: '"grant-103-v1"',
    },
  ];

  const audits = [
    {
      id: '9001',
      actorUserId: '1',
      actorDisplayName: 'Quản trị CTSV Gốc',
      targetType: 'IDENTITY',
      targetId: '10',
      action: 'IDENTITY_CREATE',
      beforeSnapshot: null,
      afterSnapshot: JSON.stringify({
        userId: '10',
        fullName: '<REDACTED>',
        active: true,
      }),
      reason: 'Kích hoạt danh tính chuyên viên ĐRL',
      correlationId: 'corr-authz-07-1',
      createdAt: '2026-12-09T09:00:00Z',
    },
    {
      id: '9002',
      actorUserId: '1',
      actorDisplayName: 'Quản trị CTSV Gốc',
      targetType: 'GRANT',
      targetId: '101',
      action: 'GRANT_DENY_UPDATE',
      beforeSnapshot: JSON.stringify({ roleCode: 'cv_ctsv', moduleCode: 'DRL', deniedPermissionCodes: [] }),
      afterSnapshot: JSON.stringify({ roleCode: 'cv_ctsv', moduleCode: 'DRL', deniedPermissionCodes: ['drl.signing.reconcile'] }),
      reason: 'Cấp quyền chuyên viên ĐRL kèm bỏ tích đối soát',
      correlationId: 'corr-authz-07-2',
      createdAt: '2026-12-09T10:30:00Z',
    },
  ];

  function toGrantDetail(g, reused = null) {
    const tpl = templates.get(`${g.roleCode}:${g.moduleCode}`);
    const tplCodes = tpl ? tpl.permissions.filter((p) => p.granted).map((p) => p.permissionCode) : [];
    const killSwitched = tpl
      ? tpl.permissions.filter((p) => p.granted && !p.permissionActive).map((p) => p.permissionCode)
      : [];
    const projected = tplCodes.filter((c) => !g.denied.includes(c) && !killSwitched.includes(c));
    return {
      grantId: g.grantId,
      userId: g.userId,
      fullName: g.fullName,
      email: g.email,
      roleCode: g.roleCode,
      roleName: g.roleName,
      moduleCode: g.moduleCode,
      effectiveFrom: g.effectiveFrom,
      effectiveTo: g.effectiveTo,
      etag: g.etag,
      ...(reused !== null ? { reused } : {}),
      effectiveBreakdown: {
        grantStatus: g.grantStatus,
        templatePermissions: tplCodes,
        deniedPermissions: g.denied,
        inactiveDeniedPermissions: g.inactiveDenied,
        killSwitchedPermissions: killSwitched,
        projectedPermissions: projected,
        effectivePermissions: g.grantStatus === 'ACTIVE' ? projected : [],
      },
    };
  }

  function toGrantSummary(g) {
    return {
      grantId: g.grantId,
      userId: g.userId,
      fullName: g.fullName,
      email: g.email,
      roleCode: g.roleCode,
      roleName: g.roleName,
      moduleCode: g.moduleCode,
      grantStatus: g.grantStatus,
      effectiveFrom: g.effectiveFrom,
      effectiveTo: g.effectiveTo,
      deniedCount: g.denied.length + g.inactiveDenied.length,
      etag: g.etag,
    };
  }

  return {
    roles,
    permissions,
    templates,
    roleRowVersion,
    opaqueTemplateEtag,
    identities,
    unactivatedAccounts,
    unboundProfilesByAccount,
    grants,
    audits,
    nextGrantId: () => String(nextGrantId++),
    nextUserId: () => String(nextUserId++),
    nextEtag,
    toGrantDetail,
    toGrantSummary,
  };
}

function offsetPage(list, params) {
  const number = Number(params.get('page') ?? 0);
  const size = Number(params.get('size') ?? 20);
  return {
    items: list.slice(number * size, (number + 1) * size),
    page: { number, size, totalElements: list.length, totalPages: Math.ceil(list.length / size) },
  };
}

export async function registerAdminStubRoutes({
  page,
  fixtures,
  hooks,
  isAdmin,
  authAdmin = isAdmin,
  loginFixtures = [],
  recordedRequests,
}) {
  const authProfile = {
    accountId: '00000000-0000-4000-8000-000000000001',
    username: isAdmin ? 'admin.ctsv' : 'sv.noaccess',
    displayName: isAdmin ? 'Quản trị CTSV Gốc' : 'Sinh Viên Thường',
    functions: authAdmin
      ? [
          { code: 'auth.accounts.manage', active: true },
          { code: 'auth.rbac.read', active: true },
        ]
      : [],
  };

  const bootstrapBody = {
    authzRevision: 'c5-u3',
    identity: { userId: isAdmin ? '1' : '99', studentId: isAdmin ? null : '599', staffId: null },
    authFunctions: authAdmin ? ['ctsv.access', 'auth.accounts.manage', 'auth.rbac.read'] : ['ctsv.access'],
    platformPermissions: isAdmin ? ['ctsv.roles.manage', 'ctsv.users.manage', 'ctsv.sync.manage'] : [],
    managementPermissions: {},
    contextualAreas: isAdmin
      ? {}
      : {
          DRL: {
            CA_NHAN: {
              mode: 'ACTIVE',
              roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }],
              navPermissions: ['drl.self.read'],
            },
          },
        },
    degradedModules: [],
  };

  const stubAuthRoles = [
    { id: '1', code: 'CTSV_USER', name: 'Người dùng CTSV', active: true },
    { id: '2', code: 'AUTH_ADMIN', name: 'Quản trị tài khoản', active: true },
    { id: '3', code: 'LEGACY_ARCHIVED', name: 'Vai trò lưu trữ cũ', active: false },
  ];
  const stubAuthFunctions = [
    { id: '10', code: 'auth.accounts.manage', name: 'Quản trị tài khoản đăng nhập', active: true },
    { id: '11', code: 'ctsv.access', name: 'Truy cập cổng CTSV', active: true },
    { id: '12', code: 'auth.rbac.read', name: 'Tra cứu danh mục quyền Auth', active: true },
  ];
  const stubRoleFunctions = [
    { roleId: '1', functionId: '11' },
    { roleId: '2', functionId: '10' },
    { roleId: '2', functionId: '12' },
  ];
  const stubSourceProfiles = {
    student: [
      { sourceSystem: 'DAOTAO', profileType: 'student', sourceId: 'SV-101', name: 'Lê Minh Khôi', code: '102230101' },
      { sourceSystem: 'DAOTAO', profileType: 'student', sourceId: 'SV-102', name: 'Trần Bảo Ngọc', code: '102230102' },
    ],
    staff: [
      { sourceSystem: 'HRM', profileType: 'staff', sourceId: 'CB-201', name: 'Nguyễn Thị Chuyên Viên', code: 'CB201' },
      { sourceSystem: 'HRM', profileType: 'staff', sourceId: 'CB-202', name: 'Phạm Hoàng Nam', code: 'CB202' },
    ],
  };

  let authEtagSeq = 1;
  const authAccounts = new Map();
  const ensureAuthAccount = (accId, fallback) => {
    if (!authAccounts.has(accId)) {
      authAccounts.set(accId, {
        accountId: accId,
        username: fallback?.username ?? 'dev.admin',
        active: fallback?.active ?? true,
        profileLinks: fallback?.verifiedProfileLinks ? [...fallback.verifiedProfileLinks] : [],
        roleIds: fallback?.ctsvAccess === false ? [] : ['1'],
        etag: `"auth-acc-${accId.slice(-4)}-v${authEtagSeq++}"`,
      });
    }
    return authAccounts.get(accId);
  };
  ensureAuthAccount(authProfile.accountId, {
    username: authProfile.username,
    active: true,
    ctsvAccess: true,
  });
  authAccounts.get(authProfile.accountId).roleIds = ['1', '2'];
  for (const u of fixtures.unactivatedAccounts) {
    ensureAuthAccount(u.accountId, u);
  }

  for (const login of loginFixtures) {
    const record = ensureAuthAccount(login.accountId, {username: login.username, active: login.authActive, ctsvAccess: login.ctsvAccess});
    if (login.rootAdmin) record.roleIds.push('2');
  }

  const buildAccountAdminJson = (rec) => {
    // Mirrors AuthAdministration.java:274 -> locked accounts return active effective roles = []
    const activeRoles = rec.active
      ? rec.roleIds
          .map((rid) => stubAuthRoles.find((r) => r.id === rid))
          .filter((r) => r && r.active)
      : [];
    const fnIds = new Set(
      stubRoleFunctions
        .filter((rf) => activeRoles.some((r) => r.id === rf.roleId))
        .map((rf) => rf.functionId),
    );
    const activeFunctions = stubAuthFunctions.filter((f) => fnIds.has(f.id) && f.active);
    return {
      accountId: rec.accountId,
      username: rec.username,
      active: rec.active,
      roles: activeRoles,
      functions: activeFunctions,
      profileLinks: rec.profileLinks,
    };
  };

  await page.route((url) => url.pathname.startsWith('/api/'), async (route) => {
    const req = route.request();
    const url = new URL(req.url());
    const pathname = url.pathname;
    const method = req.method();
    const headers = req.headers();
    const bodyText = req.postData() ?? '';
    const bodyJson = bodyText ? JSON.parse(bodyText) : null;

    const sanitized =
      bodyJson &&
      Object.fromEntries(Object.entries(bodyJson).filter(([key]) => !/password/i.test(key) || key === 'passwordMode'));
    const safeHeaders = Object.fromEntries(
      Object.entries(headers).filter(([key]) => !/authorization|cookie/i.test(key)),
    );
    recordedRequests.push({ method, pathname, search: url.search, headers: safeHeaders, body: sanitized });

    if (hooks.onRequest) {
      const custom = hooks.onRequest({ method, pathname, url, headers, body: bodyJson, fixtures });
      if (custom) {
        return route.fulfill(custom);
      }
    }

    if (pathname === '/api/xac-thuc/dang-nhap' || pathname === '/api/xac-thuc/lam-moi-token') {
      return route.fulfill({
        json: { accessToken: 'synth-admin-jwt', expiresIn: 900, accountId: authProfile.accountId },
      });
    }
    if (pathname === '/api/xac-thuc/dang-xuat') {
      return route.fulfill({ status: 204 });
    }
    if (pathname === '/api/xac-thuc/toi') {
      return route.fulfill({ json: authProfile });
    }
    if (pathname === '/api/ctsv/nen-tang/toi/quyen-han') {
      return route.fulfill({
        headers: { 'X-Authz-Revision': bootstrapBody.authzRevision },
        json: bootstrapBody,
      });
    }

    // Verified source profile picker endpoint (used by AccountProfileFields)
    if (pathname === '/api/ctsv/nen-tang/ho-so-nguon' && method === 'GET') {
      const profileType = url.searchParams.get('profileType') ?? 'student';
      const q = (url.searchParams.get('q') ?? '').trim().toLowerCase();
      const rows = (stubSourceProfiles[profileType] ?? []).filter(
        (item) =>
          !q ||
          item.name.toLowerCase().includes(q) ||
          item.code.toLowerCase().includes(q) ||
          item.sourceId.toLowerCase().includes(q),
      );
      return route.fulfill({ json: { items: rows, totalElements: rows.length } });
    }

    const users = '/api/ctsv/nen-tang/quan-tri/nguoi-dung';
    if (pathname === users || pathname.startsWith(users + '/tai-khoan/')) {
      const rows = fixtures.unactivatedAccounts.map((a) => ({
        accountId: a.accountId,
        username: a.username,
        rootAdmin: false,
        status: 'INCOMPLETE',
        tab: 'system',
        allowedActions: ['completeAccount'],
        ctsvAccess: a.ctsvAccess,
        identityActive: null,
        authActive: true,
        profiles: a.verifiedProfileLinks.map((link) => ({
          profileType: link.profileType,
          profileId: link.profileType === 'student' ? '401' : '301',
          code: link.sourceId,
          sourcePresent: true,
          identityLinked: false,
          authVerified: true,
        })),
      }));
      for (const u of fixtures.identities) {
        const accountId = u.accountIds[0];
        if (!accountId || u.userId === '1') {
          continue;
        }
        rows.unshift({
          ...u,
          accountId,
          username: 'account.' + u.userId,
          tab: 'system',
          status: 'ACTIVE',
          rootAdmin: false,
          allowedActions: ['update'],
          authActive: true,
          identityActive: true,
          ctsvAccess: true,
          profiles: [],
        });
      }
      if (pathname === users) {
        const page = Number(url.searchParams.get('page') || 0);
        const size = Number(url.searchParams.get('size') || 20);
        const counts = { ACTIVE: 0, INCOMPLETE: 0, LOCKED: 0, NO_ACCOUNT: 0 };
        for (const row of rows) {
          counts[row.status]++;
        }
        return route.fulfill({
          json: {
            counts,
            items: rows.slice(page * size, (page + 1) * size),
            page: { number: page, size, hasNext: rows.length > (page + 1) * size },
          },
        });
      }
      const accountId = pathname.slice((users + '/tai-khoan/').length).split('/')[0];
      const row = rows.find((item) => item.accountId === accountId);
      if (!row) {
        return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
      }
      if (method === 'GET') {
        return route.fulfill({ headers: { ETag: '"account-v1"' }, json: row });
      }
      if (method === 'POST' && pathname.endsWith('/hoan-tat')) {
        assert.equal(headers['if-match'], '"account-v1"');
        assert.deepEqual(
          bodyJson.profiles,
          row.profiles.map(({ profileType, profileId }) => ({ profileType, profileId })),
        );
        const user = {
          userId: fixtures.nextUserId(),
          fullName: bodyJson.fullName,
          email: bodyJson.email,
          active: true,
          staffId: bodyJson.profiles.find((p) => p.profileType === 'staff')?.profileId ?? null,
          studentId: bodyJson.profiles.find((p) => p.profileType === 'student')?.profileId ?? null,
          accountIds: [accountId],
          authzVersion: 0,
          etag: fixtures.nextEtag('identity'),
        };
        fixtures.identities.unshift(user);
        fixtures.unactivatedAccounts.splice(
          fixtures.unactivatedAccounts.findIndex((a) => a.accountId === accountId),
          1,
        );
        return route.fulfill({ headers: { ETag: '"account-v2"' }, json: { ...row, ...user, status: 'ACTIVE' } });
      }
    }

    // AuthAdminPage endpoints for L0 account management & L1A creation handoff test
    if (pathname === '/api/xac-thuc/tai-khoan' && method === 'POST') {
      const createdAccountId = '22222222-2222-4222-8222-222222222299';
      // Push at index 13 (beyond page 0 size=10 -> exercises uniform resume scan over index 10..19!)
      fixtures.unactivatedAccounts.push({
        accountId: createdAccountId,
        username: bodyJson.username,
        active: true,
        ctsvAccess: true,
        verifiedProfileLinks: [{ sourceSystem: 'HRM', profileType: 'staff', sourceId: 'CB-NEW-1' }],
      });
      const rec = {
        accountId: createdAccountId,
        username: bodyJson.username,
        active: true,
        profileLinks: bodyJson.profileLinks ?? [],
        roleIds: ['1'],
        etag: `"auth-acc-new-v${authEtagSeq++}"`,
      };
      authAccounts.set(createdAccountId, rec);
      return route.fulfill({
        status: 201,
        headers: { ETag: rec.etag },
        json: buildAccountAdminJson(rec),
      });
    }

    const authAccSubMatch = pathname.match(
      /^\/api\/xac-thuc\/tai-khoan\/([^/]+)(?:\/(trang-thai|mat-khau|vai-tro\/([^/]+)))?$/,
    );
    if (authAccSubMatch) {
      const accId = authAccSubMatch[1];
      const subAction = authAccSubMatch[2] ?? '';
      const roleIdParam = authAccSubMatch[3] ?? '';
      const unact = fixtures.unactivatedAccounts.find((a) => a.accountId === accId);
      const rec = ensureAuthAccount(accId, unact);

      if (method === 'GET' && !subAction) {
        return route.fulfill({
          headers: { ETag: rec.etag },
          json: buildAccountAdminJson(rec),
        });
      }

      if (['PATCH', 'PUT', 'DELETE'].includes(method)) {
        const ifMatch = headers['if-match'] ?? '';
        if (ifMatch !== rec.etag) {
          return route.fulfill({
            status: 412,
            json: { code: 'VERSION_CONFLICT', detail: 'Tài khoản đã được cập nhật ở phiên khác.' },
          });
        }
        rec.etag = `"auth-acc-${accId.slice(-4)}-v${authEtagSeq++}"`;

        if (method === 'PATCH' && !subAction) {
          rec.profileLinks = Array.isArray(bodyJson?.profileLinks) ? bodyJson.profileLinks : [];
          return route.fulfill({ headers: { ETag: rec.etag }, json: buildAccountAdminJson(rec) });
        }
        if (method === 'PUT' && subAction === 'trang-thai') {
          rec.active = bodyJson?.active === true;
          if (unact) {
            unact.active = rec.active;
          }
          return route.fulfill({ headers: { ETag: rec.etag }, json: buildAccountAdminJson(rec) });
        }
        if (method === 'PUT' && subAction === 'mat-khau') {
          return route.fulfill({ status: 204, headers: { ETag: rec.etag }, body: '' });
        }
        if (subAction.startsWith('vai-tro/') && roleIdParam) {
          if (method === 'PUT') {
            if (!rec.roleIds.includes(roleIdParam)) {
              rec.roleIds.push(roleIdParam);
            }
          } else if (method === 'DELETE') {
            rec.roleIds = rec.roleIds.filter((id) => id !== roleIdParam);
          }
          return route.fulfill({ headers: { ETag: rec.etag }, json: buildAccountAdminJson(rec) });
        }
      }
    }

    if (pathname === '/api/xac-thuc/tai-khoan' && method === 'GET') {
      const q = (url.searchParams.get('q') ?? '').trim().toLowerCase();
      const active = url.searchParams.get('active');
      const roleId = url.searchParams.get('roleId');
      const showRoles = bootstrapBody.authFunctions.includes('auth.rbac.read');
      if (roleId && !showRoles) return route.fulfill({ status: 403, json: { code: 'FORBIDDEN' } });
      const allAccounts = Array.from(authAccounts.values())
        .filter((a) => active == null || a.active === (active === 'true'))
        .filter((a) => !roleId || a.roleIds.includes(roleId))
        .map((a) => ({
          accountId: a.accountId, username: a.username, active: a.active,
          ...(showRoles && { assignedRoles: stubAuthRoles.filter((role) => a.roleIds.includes(role.id)) }),
        }))
        .filter((a) => !q || a.username.toLowerCase().includes(q));
      const p = Number(url.searchParams.get('page') ?? 0);
      const s = Number(url.searchParams.get('size') ?? 20);
      return route.fulfill({
        json: {
          items: allAccounts.slice(p * s, p * s + s),
          ...(showRoles && { roleOptions: stubAuthRoles }),
          page: p,
          size: s,
          totalElements: allAccounts.length,
        },
      });
    }
    if (pathname.startsWith('/api/xac-thuc/phan-quyen')) {
      const targetAccountId = url.searchParams.get('accountId');
      const targetRec = targetAccountId ? authAccounts.get(targetAccountId) : null;
      const accountRoles = targetRec
        ? targetRec.roleIds.map((roleId) => ({ accountId: targetRec.accountId, roleId }))
        : [];
      return route.fulfill({
        json: {
          roles: stubAuthRoles,
          functions: stubAuthFunctions,
          roleFunctions: stubRoleFunctions,
          accountRoles,
        },
      });
    }

    // AUTHZ-05 Admin APIs
    if (!pathname.startsWith(BASE_ADMIN)) {
      return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND', authzAction: 'NONE' } });
    }
    const sub = pathname.slice(BASE_ADMIN.length);

    if (sub === '/vai-tro' && method === 'GET') {
      if (url.searchParams.get('includeTemplates') !== 'true') return route.fulfill({ json: fixtures.roles });
      const roles = fixtures.roles.map((role) => ({
        ...role,
        // Other pairs exercise the on-demand fallback for newly registered modules.
        templates: role.supportedModuleCodes.filter((m) => ['DRL', 'CTSV'].includes(m)).map((moduleCode) => {
          const template = fixtures.templates.get(role.roleCode + ':' + moduleCode);
          return {
            roleCode: role.roleCode, moduleCode,
            permissions: template?.permissions ?? [],
            etag: fixtures.opaqueTemplateEtag(role.roleCode, moduleCode, template?.rev ?? 1),
          };
        }),
      }));
      return route.fulfill({ json: roles });
    }
    const tplMatch = sub.match(/^\/vai-tro\/([^/]+)\/phan-he\/([^/]+)\/quyen$/);
    if (tplMatch) {
      const roleCode = decodeURIComponent(tplMatch[1]);
      const moduleCode = decodeURIComponent(tplMatch[2]);
      const key = `${roleCode}:${moduleCode}`;
      let tpl = fixtures.templates.get(key);
      if (!tpl) {
        tpl = { roleCode, moduleCode, rev: 1, permissions: [] };
        fixtures.templates.set(key, tpl);
      }
      const currentEtag = fixtures.opaqueTemplateEtag(roleCode, moduleCode, tpl.rev);
      if (method === 'GET') {
        return route.fulfill({
          headers: { ETag: currentEtag },
          json: {
            roleCode: tpl.roleCode,
            moduleCode: tpl.moduleCode,
            etag: currentEtag,
            permissions: tpl.permissions,
          },
        });
      }
      if (method === 'PUT') {
        const ifMatch = headers['if-match'];
        assert.match(ifMatch ?? '', STRONG_ETAG, 'PUT template must send strong If-Match');
        if (ifMatch !== currentEtag) {
          return route.fulfill({
            status: 412,
            json: { errorCode: 'ETAG_MISMATCH', authzAction: 'NONE' },
          });
        }
        const nextSet = new Set(bodyJson.permissionCodes ?? []);
        tpl.permissions = tpl.permissions.map((p) => ({
          ...p,
          granted: p.locked || nextSet.has(p.permissionCode),
        }));
        // Real backend bumps dbo.vai_tro.rowversion on every template PUT -> changes composite ETag for ALL modules of this roleCode!
        fixtures.roleRowVersion.set(roleCode, (fixtures.roleRowVersion.get(roleCode) ?? 1) + 1);
        tpl.rev += 1;
        const updatedEtag = fixtures.opaqueTemplateEtag(roleCode, moduleCode, tpl.rev);
        return route.fulfill({
          headers: { ETag: updatedEtag },
          json: {
            roleCode: tpl.roleCode,
            moduleCode: tpl.moduleCode,
            etag: updatedEtag,
            permissions: tpl.permissions,
          },
        });
      }
    }

    if (sub === '/quyen' && method === 'GET') {
      const mod = url.searchParams.get('moduleCode');
      const act = url.searchParams.get('active');
      let list = [...fixtures.permissions];
      if (mod) list = list.filter((p) => p.moduleCode === mod);
      if (act === 'true') list = list.filter((p) => p.active);
      if (act === 'false') list = list.filter((p) => !p.active);
      return route.fulfill({ json: list });
    }
    const roleStatusMatch = sub.match(/^\/vai-tro\/([^/]+)\/trang-thai$/);
    if (roleStatusMatch && method === 'PATCH') {
      const role = fixtures.roles.find((r) => r.roleCode === roleStatusMatch[1]);
      if (!role) return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
      if (headers['if-match'] !== role.etag) {
        return route.fulfill({ status: 412, json: { errorCode: 'ETAG_MISMATCH' } });
      }
      role.active = Boolean(bodyJson.active);
      role.etag = fixtures.nextEtag(`role-${role.roleCode}`);
      return route.fulfill({ headers: { ETag: role.etag }, json: role });
    }
    const permStatusMatch = sub.match(/^\/quyen\/([^/]+)\/trang-thai$/);
    if (permStatusMatch && method === 'PATCH') {
      const perm = fixtures.permissions.find((p) => p.permissionCode === permStatusMatch[1]);
      if (!perm) return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
      if (headers['if-match'] !== perm.etag) {
        return route.fulfill({ status: 412, json: { errorCode: 'ETAG_MISMATCH' } });
      }
      perm.active = Boolean(bodyJson.active);
      perm.etag = fixtures.nextEtag(`perm-${perm.permissionCode}`);
      return route.fulfill({ headers: { ETag: perm.etag }, json: perm });
    }

    if (sub === '/nhat-ky' && method === 'GET') {
      for (const [k, v] of url.searchParams.entries()) {
        assert.notEqual(v.trim(), '', `Audit query param ${k} must not be blank`);
      }
      const targetType = url.searchParams.get('targetType');
      let list = [...fixtures.audits];
      const targetId = url.searchParams.get('targetId');
      if (targetId) list = list.filter((a) => a.targetId === targetId);
      if (targetType) list = list.filter((a) => a.targetType === targetType);
      const action = url.searchParams.get('action');
      const keyword = url.searchParams.get('keyword')?.toLocaleLowerCase('vi-VN');
      const actor = url.searchParams.get('actorUserId');
      const from = url.searchParams.get('from');
      const to = url.searchParams.get('to');
      if (actor) list = list.filter((a) => a.actorUserId === actor);
      if (action) list = list.filter((a) => a.action === action);
      if (from) list = list.filter((a) => Date.parse(a.createdAt) >= Date.parse(from));
      if (to) list = list.filter((a) => Date.parse(a.createdAt) < Date.parse(to));
      if (keyword) list = list.filter((a) => [a.actorDisplayName, a.action, a.reason, a.targetId, a.targetType]
        .some((v) => v?.toLocaleLowerCase('vi-VN').includes(keyword)));
      return route.fulfill({ json: offsetPage(list, url.searchParams) });
    }

    if (sub === '/cap-quyen' && method === 'GET') {
      const uid = url.searchParams.get('userId');
      const roleCode = url.searchParams.get('roleCode');
      const moduleCode = url.searchParams.get('moduleCode');
      const status = url.searchParams.get('status');
      const number = Number(url.searchParams.get('page') ?? 0);
      const size = Number(url.searchParams.get('size') ?? 20);
      let list = [...fixtures.grants];
      if (uid) list = list.filter((g) => g.userId === uid);
      if (roleCode) list = list.filter((g) => g.roleCode === roleCode);
      if (moduleCode) list = list.filter((g) => g.moduleCode === moduleCode);
      if (status) list = list.filter((g) => g.grantStatus === status);
      const profileType = url.searchParams.get('profileType');
      if (profileType) list = list.filter((grant) => {
        const identity = fixtures.identities.find((person) => person.userId === grant.userId);
        return profileType === 'staff' ? identity?.staffId != null : identity?.studentId != null;
      });
      const keyword = url.searchParams.get('keyword')?.toLocaleLowerCase('vi-VN');
      if (keyword) list = list.filter((g) => g.fullName?.toLocaleLowerCase('vi-VN').includes(keyword));
      return route.fulfill({
        json: {
          items: list.slice(number * size, (number + 1) * size).map(fixtures.toGrantSummary),
          page: { number, size, totalElements: list.length, totalPages: Math.ceil(list.length / size) },
        },
      });
    }

    if (sub === '/cap-quyen' && method === 'POST') {
      assert.match(
        headers['idempotency-key'] ?? '',
        UUID_V4_LOWER,
        'POST /cap-quyen must send lowercase UUID v4 Idempotency-Key',
      );
      const user = fixtures.identities.find((u) => u.userId === bodyJson.userId);
      const role = fixtures.roles.find((r) => r.roleCode === bodyJson.roleCode);
      const sameInstant = (a, b) =>
        (a == null && b == null) || (a != null && b != null && Date.parse(a) === Date.parse(b));
      const exact = fixtures.grants.find(
        (g) =>
          g.grantStatus !== 'ENDED' &&
          g.userId === bodyJson.userId &&
          g.roleCode === bodyJson.roleCode &&
          g.moduleCode === bodyJson.moduleCode &&
          sameInstant(g.effectiveFrom, bodyJson.effectiveFrom) &&
          sameInstant(g.effectiveTo ?? null, bodyJson.effectiveTo ?? null),
      );
      if (exact) {
        const detail = fixtures.toGrantDetail(exact, true);
        return route.fulfill({ status: 200, headers: { ETag: exact.etag }, json: detail });
      }
      const overlap = fixtures.grants.find(
        (g) =>
          g.grantStatus !== 'ENDED' &&
          g.userId === bodyJson.userId &&
          g.roleCode === bodyJson.roleCode &&
          g.moduleCode === bodyJson.moduleCode &&
          (!g.effectiveTo || Date.parse(bodyJson.effectiveFrom) < Date.parse(g.effectiveTo)) &&
          (!bodyJson.effectiveTo || Date.parse(g.effectiveFrom) < Date.parse(bodyJson.effectiveTo)),
      );
      if (overlap) {
        return route.fulfill({
          status: 409,
          json: { errorCode: 'GRANT_TIME_OVERLAP', authzAction: 'NONE' },
        });
      }
      const template = fixtures.templates.get(`${bodyJson.roleCode}:${bodyJson.moduleCode}`);
      if (!template?.permissions.some((p) => p.granted)) {
        return route.fulfill({
          status: 409,
          json: { errorCode: 'BUSINESS_STATE_CONFLICT', detail: 'Vai trò chưa có quyền nào trong mẫu của phân hệ này.' },
        });
      }
      const created = {
        grantId: fixtures.nextGrantId(),
        userId: user.userId,
        fullName: user.fullName,
        email: user.email,
        roleCode: role.roleCode,
        roleName: role.name,
        moduleCode: bodyJson.moduleCode,
        grantStatus: Date.parse(bodyJson.effectiveFrom) > Date.now() ? 'SCHEDULED' : 'ACTIVE',
        effectiveFrom: bodyJson.effectiveFrom,
        effectiveTo: bodyJson.effectiveTo ?? null,
        denied: bodyJson.deniedPermissionCodes ?? [],
        inactiveDenied: [],
        etag: fixtures.nextEtag('grant-new'),
      };
      fixtures.grants.unshift(created);
      return route.fulfill({
        status: 201,
        headers: { ETag: created.etag, Location: `${BASE_ADMIN}/cap-quyen/${created.grantId}` },
        json: fixtures.toGrantDetail(created, null),
      });
    }

    const grantDetailMatch = sub.match(/^\/cap-quyen\/([^/]+)$/);
    if (grantDetailMatch) {
      const g = fixtures.grants.find((x) => x.grantId === grantDetailMatch[1]);
      if (!g) return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
      if (method === 'GET') {
        return route.fulfill({ headers: { ETag: g.etag }, json: fixtures.toGrantDetail(g) });
      }
      if (method === 'PATCH') {
        assert.match(headers['if-match'] ?? '', STRONG_ETAG);
        if (headers['if-match'] !== g.etag) {
          return route.fulfill({ status: 412, json: { errorCode: 'ETAG_MISMATCH' } });
        }
        if (g.grantStatus === 'ACTIVE') {
          assert.equal('effectiveFrom' in bodyJson, false, 'ACTIVE PATCH must not send effectiveFrom');
        }
        if (bodyJson.clearEffectiveTo === true) {
          assert.equal(
            'effectiveTo' in bodyJson,
            false,
            'clearEffectiveTo and effectiveTo are mutually exclusive',
          );
          g.effectiveTo = null;
        } else if (bodyJson.effectiveTo) {
          g.effectiveTo = bodyJson.effectiveTo;
        }
        if (bodyJson.effectiveFrom) g.effectiveFrom = bodyJson.effectiveFrom;
        g.etag = fixtures.nextEtag(`grant-${g.grantId}`);
        return route.fulfill({ headers: { ETag: g.etag }, json: fixtures.toGrantDetail(g) });
      }
    }

    const grantDenyMatch = sub.match(/^\/cap-quyen\/([^/]+)\/ngoai-le-chan$/);
    if (grantDenyMatch && method === 'PUT') {
      const g = fixtures.grants.find((x) => x.grantId === grantDenyMatch[1]);
      if (headers['if-match'] !== g.etag) {
        return route.fulfill({ status: 412, json: { errorCode: 'ETAG_MISMATCH' } });
      }
      const nextDenied = bodyJson.deniedPermissionCodes ?? [];
      g.denied = nextDenied.filter((c) => !g.inactiveDenied.includes(c));
      g.inactiveDenied = g.inactiveDenied.filter((c) => nextDenied.includes(c));
      g.etag = fixtures.nextEtag(`grant-${g.grantId}`);
      return route.fulfill({ headers: { ETag: g.etag }, json: fixtures.toGrantDetail(g) });
    }

    const grantRevokeMatch = sub.match(/^\/cap-quyen\/([^/]+)\/thu-hoi$/);
    if (grantRevokeMatch && method === 'POST') {
      const g = fixtures.grants.find((x) => x.grantId === grantRevokeMatch[1]);
      if (g.roleCode === 'admin_ctsv') {
        return route.fulfill({ status: 409, json: { errorCode: 'SELF_LOCKOUT_FORBIDDEN' } });
      }
      if (headers['if-match'] !== g.etag) {
        return route.fulfill({ status: 412, json: { errorCode: 'ETAG_MISMATCH' } });
      }
      g.effectiveTo = g.grantStatus === 'SCHEDULED' ? g.effectiveFrom : new Date().toISOString();
      g.grantStatus = 'ENDED';
      g.etag = fixtures.nextEtag(`grant-${g.grantId}`);
      return route.fulfill({ headers: { ETag: g.etag }, json: fixtures.toGrantDetail(g) });
    }

    const effMatch = sub.match(/^\/nguoi-dung\/([^/]+)\/hieu-luc$/);
    if (effMatch && method === 'GET') {
      const u = fixtures.identities.find((x) => x.userId === effMatch[1]);
      if (!u) return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
      const grantCounts = { ACTIVE: 0, SCHEDULED: 0, ENDED: 0 };
      for (const grant of fixtures.grants) {
        if (grant.userId === u.userId) grantCounts[grant.grantStatus]++;
      }
      return route.fulfill({
        json: {
          grantCounts,
          ...(bootstrapBody.platformPermissions.includes('ctsv.users.manage') && u.userId !== '1'
            ? { accountIds: u.accountIds } : {}),
          userId: u.userId,
          fullName: u.fullName,
          email: u.email,
          active: u.active,
          staffId: u.staffId,
          studentId: u.studentId,
          platformPermissions: u.userId === '1' ? ['ctsv.roles.manage', 'ctsv.users.manage', 'ctsv.sync.manage'] : [],
          managementPermissions: u.userId === '10' ? { DRL: ['drl.round.manage'] } : {},
        },
      });
    }

    if (sub === '/tai-khoan-chua-kich-hoat' && method === 'GET') {
      const kw = (url.searchParams.get('keyword') ?? '').toLowerCase();
      const pageNum = Number(url.searchParams.get('page') ?? '0');
      const size = Number(url.searchParams.get('size') ?? '10');
      const filtered = kw
        ? fixtures.unactivatedAccounts.filter((a) => a.accountId === kw || a.username.toLowerCase().includes(kw))
        : fixtures.unactivatedAccounts;
      const start = pageNum * size;
      const slice = filtered.slice(start, start + size);
      const hasNext = start + size < filtered.length;
      return route.fulfill({
        json: { items: slice, page: { number: pageNum, size, hasNext } },
      });
    }

    if (sub === '/ho-so-chua-gan' && method === 'GET') {
      const accId = url.searchParams.get('accountId');
      const pType = url.searchParams.get('profileType');
      const items = (fixtures.unboundProfilesByAccount.get(accId) ?? []).filter(
        (p) => p.profileType === pType,
      );
      return route.fulfill({
        json: { items, page: { number: 0, size: 50, totalElements: items.length, totalPages: 1 } },
      });
    }

    if (sub === '/nguoi-dung' && method === 'GET') {
      const kw = (url.searchParams.get('keyword') ?? '').toLowerCase();
      const act = url.searchParams.get('active');
      const pType = url.searchParams.get('profileType');
      const recipientRole = url.searchParams.get('roleCode');
      const recipientModule = url.searchParams.get('moduleCode');
      const recipientId = url.searchParams.get('userId');
      let list = [...fixtures.identities];
      if (['cv_ctsv', 'pho_truong_phong'].includes(recipientRole) && ['DRL', 'HOC_BONG'].includes(recipientModule)) {
        list = list.filter((u) => u.userId === '10' && u.active && (!recipientId || u.userId === recipientId))
          .map((u) => ({ ...u, employmentConfirmationRequired: false }));
      }
      if (kw) {
        list = list.filter(
          (u) => u.fullName?.toLowerCase().includes(kw) || u.email?.toLowerCase().includes(kw),
        );
      }
      if (act === 'true') list = list.filter((u) => u.active);
      if (act === 'false') list = list.filter((u) => !u.active);
      if (pType === 'staff') list = list.filter((u) => u.staffId !== null);
      if (pType === 'student') list = list.filter((u) => u.studentId !== null);
      const role = url.searchParams.get('grantRoleCode');
      const module = url.searchParams.get('grantModuleCode');
      const granted = url.searchParams.get('hasActiveGrant');
      if (role || module || granted) {
        list = list.filter((u) => fixtures.grants.some((g) => g.userId === u.userId && g.grantStatus === 'ACTIVE'
          && (!role || g.roleCode === role) && (!module || g.moduleCode === module)) === (granted !== 'false'));
      }
      if (!recipientRole && !recipientModule) {
        list = list.map((user) => ({
          ...user,
          activeGrants: fixtures.grants.filter((g) => g.userId === user.userId && g.grantStatus === 'ACTIVE')
            .map(({ roleCode, roleName, moduleCode }) => ({ roleCode, roleName, moduleCode })),
        }));
      }
      return route.fulfill({ json: offsetPage(list, url.searchParams) });
    }

    if (sub === '/nguoi-dung' && method === 'POST') {
      assert.match(headers['idempotency-key'] ?? '', UUID_V4_LOWER);
      assert.ok(Array.isArray(bodyJson.profiles), 'POST /nguoi-dung must always include profiles array');
      const staff = bodyJson.profiles.find((p) => p.profileType === 'staff');
      const student = bodyJson.profiles.find((p) => p.profileType === 'student');
      const created = {
        userId: fixtures.nextUserId(),
        fullName: bodyJson.fullName,
        email: bodyJson.email,
        active: true,
        staffId: staff ? staff.profileId : null,
        studentId: student ? student.profileId : null,
        accountIds: [bodyJson.accountId],
        authzVersion: 0,
        etag: fixtures.nextEtag('id-new'),
      };
      fixtures.identities.unshift(created);
      const idx = fixtures.unactivatedAccounts.findIndex((a) => a.accountId === bodyJson.accountId);
      if (idx >= 0) fixtures.unactivatedAccounts.splice(idx, 1);
      return route.fulfill({ status: 201, headers: { ETag: created.etag }, json: created });
    }

    const idDetailMatch = sub.match(/^\/nguoi-dung\/([^/]+)$/);
    if (idDetailMatch) {
      const user = fixtures.identities.find((u) => u.userId === idDetailMatch[1]);
      if (!user) return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
      if (method === 'GET') {
        return route.fulfill({ headers: { ETag: user.etag }, json: user });
      }
      if (method === 'PATCH') {
        assert.match(headers['if-match'] ?? '', STRONG_ETAG);
        assert.equal(
          'profiles' in bodyJson && bodyJson.profiles.length === 0,
          false,
          'PATCH must not send empty profiles[]',
        );
        if (bodyJson.email === 'duplicate@dut.udn.vn') {
          // Real AuthzWebAdvice.java:331 NEVER returns errors[] on 409; specific conflict text lives in detail
          return route.fulfill({
            status: 409,
            json: {
              errorCode: 'BUSINESS_STATE_CONFLICT',
              detail: 'Địa chỉ email này đã được sử dụng bởi người dùng CTSV khác.',
              authzAction: 'NONE',
            },
          });
        }
        if (headers['if-match'] !== user.etag) {
          return route.fulfill({ status: 412, json: { errorCode: 'ETAG_MISMATCH' } });
        }
        if (bodyJson.fullName) user.fullName = bodyJson.fullName;
        if ('email' in bodyJson) {
          user.email = bodyJson.email;
        }
        if (typeof bodyJson.active === 'boolean') user.active = bodyJson.active;
        if (Array.isArray(bodyJson.profiles)) {
          for (const p of bodyJson.profiles) {
            if (p.profileType === 'staff') user.staffId = p.profileId;
            if (p.profileType === 'student') user.studentId = p.profileId;
          }
        }
        user.etag = fixtures.nextEtag(`id-${user.userId}`);
        for (const grant of fixtures.grants.filter((g) => g.userId === user.userId)) {
          grant.fullName = user.fullName;
          grant.email = user.email;
        }
        return route.fulfill({ headers: { ETag: user.etag }, json: user });
      }
    }

    return route.fulfill({ status: 404, json: { errorCode: 'RESOURCE_NOT_FOUND' } });
  });

  return authProfile;
}
