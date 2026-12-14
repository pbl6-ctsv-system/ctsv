import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import {
  auditActionTone,
  auditChanges,
  auditActorLabel,
  buildCreateGrantDeniedCodes,
  buildQueryString,
  buildUpdateGrantPayload,
  buildUpdateIdentityPayload,
  computeMatrixDirtyPairs,
  createIdempotencyKey,
  displayIdentityName,
  extractActiveCatalogModules,
  extractConflictDetail,
  extractFieldErrorMap,
  filterRoleModuleOptions,
  formatUnboundProfileOption,
  isStrongEtag,
  matrixPairKey,
  parseAuditSnapshot,
  parseAuthzAdminUrl,
  permissionDisplayLabel,
  samePermissionSnapshot,
  sortModuleCodes,
  toLocalDateTimeInput,
  toUtcIso,
  validateAuditWindow,
  validateGrantWindow,
  validateIdentityFields,
  validateReason,
} from '../src/features/foundation/authz/authzAdminModel.ts';

test('buildQueryString omits blank, null, and undefined params while preserving valid values', () => {
  assert.equal(
    buildQueryString({
      userId: '',
      roleCode: '   ',
      moduleCode: 'DRL',
      status: undefined,
      keyword: null,
      page: 0,
      size: 20,
      active: false,
    }),
    '?moduleCode=DRL&page=0&size=20&active=false',
  );
  assert.equal(buildQueryString({ a: '', b: '  ', c: undefined, d: null }), '');
});

test('validateReason enforces 5..500 characters after trim', () => {
  assert.notEqual(validateReason(''), '');
  assert.notEqual(validateReason('   abcd   '), '');
  assert.equal(validateReason('  abcde  '), '');
  assert.equal(validateReason('x'.repeat(500)), '');
  assert.notEqual(validateReason('x'.repeat(501)), '');
});

test('createIdempotencyKey generates distinct lowercase UUID v4 strings', () => {
  const uuidV4 = /^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/;
  const first = createIdempotencyKey();
  const second = createIdempotencyKey();
  assert.match(first, uuidV4);
  assert.match(second, uuidV4);
  assert.notEqual(first, second);
});

test('isStrongEtag accepts quoted strong tags and rejects weak or wildcard values', () => {
  assert.equal(isStrongEtag('"abc123_-"'), true);
  assert.equal(isStrongEtag('W/"abc123"'), false);
  assert.equal(isStrongEtag('*'), false);
  assert.equal(isStrongEtag(''), false);
  assert.equal(isStrongEtag(null), false);
});

test('validateGrantWindow checks effectiveFrom < effectiveTo and effectiveTo > now unless unlimited', () => {
  const nowMs = Date.parse('2026-12-10T00:00:00Z');
  const fromPast = toLocalDateTimeInput('2026-12-09T10:00:00Z');
  const toFuture = toLocalDateTimeInput('2026-12-15T10:00:00Z');
  const toPast = toLocalDateTimeInput('2026-12-09T23:00:00Z');

  assert.deepEqual(
    validateGrantWindow({ effectiveFromLocal: fromPast, effectiveToLocal: '', unlimited: true, nowMs }),
    {},
  );
  assert.deepEqual(
    validateGrantWindow({ effectiveFromLocal: fromPast, effectiveToLocal: toFuture, unlimited: false, nowMs }),
    {},
  );

  const missingFrom = validateGrantWindow({ effectiveFromLocal: '', effectiveToLocal: toFuture, unlimited: false, nowMs });
  assert.ok(missingFrom.effectiveFrom);

  const missingTo = validateGrantWindow({ effectiveFromLocal: fromPast, effectiveToLocal: '', unlimited: false, nowMs });
  assert.ok(missingTo.effectiveTo);

  const pastTo = validateGrantWindow({ effectiveFromLocal: fromPast, effectiveToLocal: toPast, unlimited: false, nowMs });
  assert.ok(pastTo.effectiveTo);

  const reversed = validateGrantWindow({
    effectiveFromLocal: toLocalDateTimeInput('2026-12-20T10:00:00Z'),
    effectiveToLocal: toFuture,
    unlimited: false,
    nowMs,
  });
  assert.ok(reversed.effectiveTo);

  // Mutation-check boundaries: effectiveFrom === effectiveTo and effectiveTo === nowMs must fail
  const equalBounds = validateGrantWindow({
    effectiveFromLocal: toFuture,
    effectiveToLocal: toFuture,
    unlimited: false,
    nowMs,
  });
  assert.ok(equalBounds.effectiveTo);

  const exactNowEnd = validateGrantWindow({
    effectiveFromLocal: fromPast,
    effectiveToLocal: toLocalDateTimeInput('2026-12-10T00:00:00Z'),
    unlimited: false,
    nowMs,
  });
  assert.ok(exactNowEnd.effectiveTo);
});

test('buildUpdateGrantPayload locks effectiveFrom on ACTIVE and keeps clearEffectiveTo mutually exclusive with effectiveTo', () => {
  const activeGrant = {
    effectiveFrom: '2026-12-01T00:00:00Z',
    effectiveTo: '2026-12-31T00:00:00Z',
    grantStatus: 'ACTIVE',
  };

  // Switch bounded ACTIVE grant -> unlimited
  const clearPayload = buildUpdateGrantPayload({
    grant: activeGrant,
    nextFromLocal: toLocalDateTimeInput('2026-12-05T00:00:00Z'),
    nextToLocal: '',
    unlimited: true,
    reason: '  Gia hạn vô thời hạn  ',
  });
  assert.deepEqual(clearPayload, {
    clearEffectiveTo: true,
    reason: 'Gia hạn vô thời hạn',
  });
  assert.equal('effectiveFrom' in clearPayload, false);
  assert.equal('effectiveTo' in clearPayload, false);

  // Unchanged ACTIVE grant returns null
  const noChange = buildUpdateGrantPayload({
    grant: activeGrant,
    nextFromLocal: toLocalDateTimeInput('2026-12-01T00:00:00Z'),
    nextToLocal: toLocalDateTimeInput('2026-12-31T00:00:00Z'),
    unlimited: false,
    reason: 'Không thay đổi gì',
  });
  assert.equal(noChange, null);

  // Already-unlimited grant with unlimited=true must NOT emit clearEffectiveTo (returns null)
  const alreadyUnlimitedNoOp = buildUpdateGrantPayload({
    grant: {
      effectiveFrom: '2026-12-01T00:00:00Z',
      effectiveTo: null,
      grantStatus: 'ACTIVE',
    },
    nextFromLocal: toLocalDateTimeInput('2026-12-01T00:00:00Z'),
    nextToLocal: '',
    unlimited: true,
    reason: 'Không đổi gì trên bản vô thời hạn',
  });
  assert.equal(alreadyUnlimitedNoOp, null);

  // SCHEDULED grant allows changing effectiveFrom and effectiveTo
  const scheduledGrant = {
    effectiveFrom: '2026-12-15T00:00:00Z',
    effectiveTo: null,
    grantStatus: 'SCHEDULED',
  };
  const nextFrom = toLocalDateTimeInput('2026-12-16T00:00:00Z');
  const nextTo = toLocalDateTimeInput('2027-01-15T00:00:00Z');
  const scheduledPayload = buildUpdateGrantPayload({
    grant: scheduledGrant,
    nextFromLocal: nextFrom,
    nextToLocal: nextTo,
    unlimited: false,
    reason: 'Điều chỉnh lịch cấp',
  });
  assert.deepEqual(scheduledPayload, {
    effectiveFrom: toUtcIso(nextFrom),
    effectiveTo: toUtcIso(nextTo),
    reason: 'Điều chỉnh lịch cấp',
  });
  assert.equal('clearEffectiveTo' in scheduledPayload, false);
});

test('buildCreateGrantDeniedCodes only denies explicitly unchecked unlocked permissions (never non-template or locked)', () => {
  const ceiling = [
    { permissionCode: 'ctsv.roles.manage', granted: true, locked: true, permissionActive: true },
    { permissionCode: 'drl.round.manage', granted: true, locked: false, permissionActive: true },
    { permissionCode: 'drl.signing.reconcile', granted: true, locked: false, permissionActive: true },
    { permissionCode: 'drl.config.manage', granted: false, locked: false, permissionActive: true },
  ];

  // Unchecked nothing -> empty denied list even though drl.config.manage has granted=false
  assert.deepEqual(buildCreateGrantDeniedCodes(ceiling, []), []);

  // Attempt to deny locked + valid + non-template (granted=false) + unknown -> ONLY valid granted unlocked code survives
  assert.deepEqual(
    buildCreateGrantDeniedCodes(ceiling, [
      'ctsv.roles.manage',
      'drl.signing.reconcile',
      'drl.config.manage',
      'unknown.perm',
    ]),
    ['drl.signing.reconcile'],
  );
});

test('buildUpdateIdentityPayload omits unchanged fields, blocks null/empty detach, and supports first-time profile attach', () => {
  const boundUser = {
    fullName: 'Nguyễn Văn A',
    email: 'a@dut.udn.vn',
    active: true,
    staffId: '101',
    studentId: null,
  };

  // No changes -> null
  assert.equal(
    buildUpdateIdentityPayload({
      detail: boundUser,
      fullName: '  Nguyễn Văn A ',
      email: ' a@dut.udn.vn ',
      active: true,
      attachStaffId: '',
      attachStudentId: '',
      reason: 'Không có thay đổi',
    }),
    null,
  );

  // Changing email + attaching studentId for the first time (never sends existing staffId or empty profiles[])
  const patch = buildUpdateIdentityPayload({
    detail: boundUser,
    fullName: 'Nguyễn Văn A',
    email: 'a.new@dut.udn.vn',
    active: true,
    attachStaffId: '999', // must be ignored because staffId is already bound
    attachStudentId: '202',
    reason: 'Cập nhật email và gắn hồ sơ SV lần đầu',
  });
  assert.deepEqual(patch, {
    email: 'a.new@dut.udn.vn',
    profiles: [{ profileType: 'student', profileId: '202' }],
    reason: 'Cập nhật email và gắn hồ sơ SV lần đầu',
  });
  assert.equal('fullName' in patch, false);
  assert.equal('active' in patch, false);

  // Null fullName from legacy DEV rows handled cleanly without crashing
  assert.equal(displayIdentityName(null, 'dev.admin@example.invalid', '1'), 'dev.admin@example.invalid');
  assert.equal(displayIdentityName('   ', null, '7'), 'Người dùng #7');
  const legacyPatch = buildUpdateIdentityPayload({
    detail: { fullName: null, email: 'dev.admin@example.invalid', active: true, staffId: null, studentId: null },
    fullName: 'Quản trị DEV',
    email: 'dev.admin@example.invalid',
    active: true,
    attachStaffId: '',
    attachStudentId: '',
    reason: 'Bổ sung họ tên cho tài khoản DEV',
  });
  assert.deepEqual(legacyPatch, {
    fullName: 'Quản trị DEV',
    reason: 'Bổ sung họ tên cho tài khoản DEV',
  });

  const removeEmail = buildUpdateIdentityPayload({
    detail: boundUser, fullName: boundUser.fullName, email: '', active: boundUser.active,
    attachStaffId: '', attachStudentId: '', reason: 'Xóa email đã cũ',
  });
  assert.deepEqual(removeEmail, { email: null, reason: 'Xóa email đã cũ' });

  // Active toggle sends only active + reason
  const deactivatePatch = buildUpdateIdentityPayload({
    detail: boundUser,
    fullName: 'Nguyễn Văn A',
    email: 'a@dut.udn.vn',
    active: false,
    attachStaffId: '',
    attachStudentId: '',
    reason: 'Khóa mềm danh tính L1A',
  });
  assert.deepEqual(deactivatePatch, {
    active: false,
    reason: 'Khóa mềm danh tính L1A',
  });
});

test('validateIdentityFields validates fullName and email length/format', () => {
  assert.deepEqual(validateIdentityFields({ fullName: 'Trần Minh', email: 'minh@dut.udn.vn' }), {});
  assert.ok(validateIdentityFields({ fullName: '   ', email: 'minh@dut.udn.vn' }).fullName);
  assert.ok(validateIdentityFields({ fullName: 'A'.repeat(513), email: 'minh@dut.udn.vn' }).fullName);
  assert.ok(validateIdentityFields({ fullName: 'Trần Minh', email: 'not-an-email' }).email);
  assert.ok(validateIdentityFields({ fullName: 'Trần Minh', email: 'a'.repeat(245) + '@dut.udn.vn' }).email);
});

test('validateAuditWindow enforces from <= to, max 90 days, and size <= 100', () => {
  const from = toLocalDateTimeInput('2026-09-10T00:00:00Z');
  const exact90 = toLocalDateTimeInput('2026-12-09T00:00:00Z');
  const over90 = toLocalDateTimeInput('2026-12-09T00:01:00Z');

  assert.deepEqual(validateAuditWindow({ fromLocal: '', toLocal: '', size: 20 }), {});
  assert.deepEqual(validateAuditWindow({ fromLocal: from, toLocal: from, size: 20 }), {});
  assert.deepEqual(validateAuditWindow({ fromLocal: from, toLocal: exact90, size: 100 }), {});
  assert.ok(validateAuditWindow({ fromLocal: from, toLocal: over90, size: 20 }).range);
  assert.ok(validateAuditWindow({ fromLocal: exact90, toLocal: from, size: 20 }).range);
  assert.ok(validateAuditWindow({ fromLocal: '', toLocal: '', size: 101 }).size);
});

test('parseAuditSnapshot pretty-prints valid JSON and safely falls back for raw/empty strings', () => {
  assert.deepEqual(parseAuditSnapshot(null), { kind: 'empty', text: '' });
  assert.deepEqual(parseAuditSnapshot('   '), { kind: 'empty', text: '' });

  const jsonSnap = parseAuditSnapshot('{"roleCode":"cv_ctsv","active":true}');
  assert.equal(jsonSnap.kind, 'json');
  assert.match(jsonSnap.text, /"roleCode": "cv_ctsv"/);

  const rawSnap = parseAuditSnapshot('not-valid-json{');
  assert.deepEqual(rawSnap, { kind: 'raw', text: 'not-valid-json{' });
});

test('parseAuthzAdminUrl handles tab selection and activateAccountId resume query', () => {
  assert.deepEqual(parseAuthzAdminUrl('/quan-tri/phan-quyen'), {
    tab: 'grants',
    activateAccountId: '',
  });
  assert.deepEqual(parseAuthzAdminUrl('/quan-tri/phan-quyen?tab=templates'), {
    tab: 'templates',
    activateAccountId: '',
  });
  assert.deepEqual(parseAuthzAdminUrl('/quan-tri/phan-quyen?tab=invalid'), {
    tab: 'grants',
    activateAccountId: '',
  });
  assert.deepEqual(
    parseAuthzAdminUrl('/quan-tri/phan-quyen?tab=audit&activateAccountId=11111111-2222-4333-8444-555555555555'),
    {
      tab: 'grants',
      activateAccountId: '11111111-2222-4333-8444-555555555555',
    },
  );
});

test('extractFieldErrorMap extracts ProblemDetail fieldErrors into a flat field-to-message map', () => {
  const mapped = extractFieldErrorMap({
    fieldErrors: [
      { field: 'email', message: 'Email đã tồn tại.', code: 'BUSINESS_STATE_CONFLICT' },
      { field: 'reason', message: 'Lý do quá ngắn.', code: 'VALIDATION_ERROR' },
      { field: '', message: 'Ignored empty field', code: 'VALIDATION_ERROR' },
    ],
  });
  assert.deepEqual(mapped, {
    email: 'Email đã tồn tại.',
    reason: 'Lý do quá ngắn.',
  });
  assert.deepEqual(extractFieldErrorMap(new Error('generic')), {});
});

test('extractConflictDetail returns server detail ONLY for 409 BUSINESS_STATE_CONFLICT', () => {
  assert.equal(
    extractConflictDetail({
      status: 409,
      code: 'BUSINESS_STATE_CONFLICT',
      detail: '  Địa chỉ email này đã được sử dụng.  ',
    }),
    'Địa chỉ email này đã được sử dụng.',
  );
  assert.equal(
    extractConflictDetail({
      status: 403,
      code: 'PERMISSION_DENIED',
      detail: 'Internal detail must not be surfaced for 403',
    }),
    '',
  );
  // Single-clause negative checks (kill && -> || mutation)
  assert.equal(
    extractConflictDetail({
      status: 409,
      code: 'GRANT_TIME_OVERLAP',
      detail: 'Raw overlap detail',
    }),
    '',
  );
  assert.equal(
    extractConflictDetail({
      status: 400,
      code: 'BUSINESS_STATE_CONFLICT',
      detail: 'Wrong status for BUSINESS_STATE_CONFLICT',
    }),
    '',
  );
  assert.equal(extractConflictDetail(new Error('generic')), '');
});

test('permissionDisplayLabel maps platform ctsv.* and module-agnostic suffixes without DRL hardcoding', () => {
  assert.equal(permissionDisplayLabel('ctsv.roles.manage'), 'Quản lý phân quyền');
  assert.equal(permissionDisplayLabel('ctsv.users.manage'), 'Quản lý người dùng');
  assert.equal(permissionDisplayLabel('ctsv.sync.manage'), 'Quản lý đồng bộ');
  assert.equal(permissionDisplayLabel('drl.round.manage'), 'Quản lý đợt');
  assert.equal(permissionDisplayLabel('subx.round.manage'), 'Quản lý đợt');
  assert.equal(permissionDisplayLabel('drl.signing.reconcile'), 'Đối soát ký số');
  assert.equal(permissionDisplayLabel('suby.approval.read'), 'Xem gói hồ sơ duyệt');
  assert.equal(permissionDisplayLabel('custom.unknown.code'), 'custom.unknown.code');
  assert.equal(permissionDisplayLabel('plaincode'), 'plaincode');

  const modelSource = fs.readFileSync(
    new URL('../src/features/foundation/authz/authzAdminModel.ts', import.meta.url),
    'utf8',
  );
  assert.equal(/\bdrl\./i.test(modelSource), false, 'authzAdminModel.ts must not hardcode drl.* permission codes');
});

test('sortModuleCodes and extractActiveCatalogModules derive only real populated modules in priority order without inventing empty subsystems', () => {
  assert.deepEqual(sortModuleCodes(['DRL', 'CTSV', 'DRL']), ['CTSV', 'DRL']);
  assert.deepEqual(sortModuleCodes(['Z_FUTURE', 'DRL', 'A_FUTURE', 'CTSV']), [
    'CTSV',
    'DRL',
    'A_FUTURE',
    'Z_FUTURE',
  ]);
  assert.deepEqual(
    extractActiveCatalogModules([
      { moduleCode: 'DRL' },
      { moduleCode: 'CTSV' },
      { moduleCode: 'DRL' },
      { moduleCode: '  ' },
    ]),
    ['CTSV', 'DRL'],
  );
  assert.deepEqual(
    extractActiveCatalogModules([{ moduleCode: 'SUB_X' }, { moduleCode: 'CTSV' }]),
    ['CTSV', 'SUB_X'],
  );
});

test('filterRoleModuleOptions lists only supported modules present in the permission catalog', () => {
  assert.deepEqual(
    filterRoleModuleOptions(['DRL', 'MGHP', 'HOC_BONG', 'SHCN'], ['CTSV', 'DRL']),
    ['DRL'],
  );
  assert.deepEqual(
    filterRoleModuleOptions(['SUB_B', 'DRL', 'SUB_A'], ['CTSV', 'SUB_B', 'DRL', 'SUB_A']),
    ['DRL', 'SUB_A', 'SUB_B'],
  );
  // Empty active catalog (transient load error) falls back safely to sorted supported modules
  assert.deepEqual(filterRoleModuleOptions(['SUB_B', 'DRL'], []), []);
  assert.deepEqual(filterRoleModuleOptions(['DRL', 'SHCN'], ['CTSV']), []);
  assert.deepEqual(filterRoleModuleOptions(['CTSV'], ['DRL']), []);
  assert.deepEqual(filterRoleModuleOptions(['CTSV'], ['CTSV', 'DRL']), ['CTSV']);
});

test('samePermissionSnapshot checks full ceiling equality independent of array order', () => {
  const base = [
    { permissionCode: 'a.read', requiredScope: 'TOAN_TRUONG', readOnly: true, granted: true, locked: false, permissionActive: true },
    { permissionCode: 'a.write', requiredScope: 'TOAN_TRUONG', readOnly: false, granted: false, locked: false, permissionActive: true },
  ];
  const reordered = [base[1], base[0]];
  assert.equal(samePermissionSnapshot(base, reordered), true);

  // Any single field mutation must return false (prevents silent concurrent overwrite on 2nd PUT)
  assert.equal(samePermissionSnapshot(base, [{ ...base[0], granted: false }, base[1]]), false);
  assert.equal(samePermissionSnapshot(base, [{ ...base[0], locked: true }, base[1]]), false);
  assert.equal(samePermissionSnapshot(base, [{ ...base[0], permissionActive: false }, base[1]]), false);
  assert.equal(samePermissionSnapshot(base, [{ ...base[0], readOnly: false }, base[1]]), false);
  assert.equal(samePermissionSnapshot(base, [{ ...base[0], requiredScope: 'LOP' }, base[1]]), false);
  assert.equal(samePermissionSnapshot(base, [base[0]]), false);
});

test('computeMatrixDirtyPairs computes added/removed deltas, skips unchanged/unloaded pairs, and preserves locked codes', () => {
  const roles = [
    {
      roleCode: 'admin_ctsv',
      name: 'Quản trị CTSV',
      assignmentType: 'GAN_TRUC_TIEP',
      defaultScope: 'TOAN_TRUONG',
      active: true,
      protected: true,
      supportedModuleCodes: ['CTSV'],
      permissionCount: 2,
      etag: '"r1"',
    },
    {
      roleCode: 'cv_ctsv',
      name: 'Chuyên viên CTSV',
      assignmentType: 'GAN_TRUC_TIEP',
      defaultScope: 'TOAN_TRUONG',
      active: true,
      protected: false,
      supportedModuleCodes: ['DRL', 'SUB_X'],
      permissionCount: 3,
      etag: '"r2"',
    },
  ];

  const pairs = {
    [matrixPairKey('admin_ctsv', 'CTSV')]: {
      roleCode: 'admin_ctsv',
      moduleCode: 'CTSV',
      etag: '"tpl-admin-ctsv"',
      permissions: [
        { permissionCode: 'ctsv.roles.manage', requiredScope: 'TOAN_TRUONG', readOnly: false, granted: true, locked: true, permissionActive: true },
        { permissionCode: 'ctsv.sync.manage', requiredScope: 'TOAN_TRUONG', readOnly: false, granted: true, locked: false, permissionActive: true },
      ],
    },
    [matrixPairKey('cv_ctsv', 'DRL')]: {
      roleCode: 'cv_ctsv',
      moduleCode: 'DRL',
      etag: '"tpl-cv-drl"',
      permissions: [
        { permissionCode: 'drl.round.manage', requiredScope: 'TOAN_TRUONG', readOnly: false, granted: true, locked: false, permissionActive: true },
        { permissionCode: 'drl.approval.read', requiredScope: 'TOAN_TRUONG', readOnly: true, granted: false, locked: false, permissionActive: true },
      ],
    },
    // cv_ctsv:SUB_X intentionally unloaded!
  };

  const dirty = computeMatrixDirtyPairs(roles, pairs, {
    // Attempt to remove locked ctsv.roles.manage while keeping ctsv.sync.manage -> locked forced back -> no delta -> skipped!
    'admin_ctsv:CTSV': ['ctsv.sync.manage'],
    // Swap drl.round.manage off and drl.approval.read on + inject out-of-ceiling code (must be ignored)
    'cv_ctsv:DRL': ['drl.approval.read', 'out.of.ceiling'],
    // Draft on unloaded future-module pair must be skipped safely
    'cv_ctsv:SUB_X': ['subx.round.manage'],
  });

  assert.equal(dirty.length, 1);
  assert.equal(dirty[0].key, 'cv_ctsv:DRL');
  assert.equal(dirty[0].etag, '"tpl-cv-drl"');
  assert.deepEqual(dirty[0].added, ['drl.approval.read']);
  assert.deepEqual(dirty[0].removed, ['drl.round.manage']);
  assert.deepEqual(dirty[0].nextAllowed, ['drl.approval.read']);

  // Mutation-check single-direction edits (kill `added.length === 0 && removed.length === 0` -> `||`)
  const addOnly = computeMatrixDirtyPairs(roles, pairs, {
    'cv_ctsv:DRL': ['drl.round.manage', 'drl.approval.read'],
  });
  assert.equal(addOnly.length, 1);
  assert.deepEqual(addOnly[0].added, ['drl.approval.read']);
  assert.deepEqual(addOnly[0].removed, []);

  const removeOnly = computeMatrixDirtyPairs(roles, pairs, {
    'cv_ctsv:DRL': [],
  });
  assert.equal(removeOnly.length, 1);
  assert.deepEqual(removeOnly[0].added, []);
  assert.deepEqual(removeOnly[0].removed, ['drl.round.manage']);

  // Mutation-check: loaded dirty pair outside default moduleOrder (kills removing supportedModuleCodes append loop)
  const pairsWithDynamicMod = {
    ...pairs,
    [matrixPairKey('cv_ctsv', 'SUB_X')]: {
      roleCode: 'cv_ctsv',
      moduleCode: 'SUB_X',
      etag: '"tpl-cv-subx"',
      permissions: [
        { permissionCode: 'subx.round.manage', requiredScope: 'TOAN_TRUONG', readOnly: false, granted: false, locked: false, permissionActive: true },
      ],
    },
  };
  const dynamicDirty = computeMatrixDirtyPairs(roles, pairsWithDynamicMod, {
    'cv_ctsv:SUB_X': ['subx.round.manage'],
  });
  assert.equal(dynamicDirty.length, 1);
  assert.equal(dynamicDirty[0].key, 'cv_ctsv:SUB_X');
  assert.deepEqual(dynamicDirty[0].added, ['subx.round.manage']);
});

test('auditActionTone classifies create, update, and danger actions including kill-switch toggle direction', () => {
  assert.equal(auditActionTone('GRANT_CREATE'), 'create');
  assert.equal(auditActionTone('IDENTITY_CREATE'), 'create');
  assert.equal(auditActionTone('GRANT_REVOKE'), 'danger');
  assert.equal(auditActionTone('GRANT_CANCEL'), 'danger');
  assert.equal(auditActionTone('GRANT_UPDATE'), 'update');
  assert.equal(auditActionTone('ROLE_TEMPLATE_UPDATE'), 'update');
  assert.equal(auditActionTone('PERMISSION_STATUS_UPDATE', '{"active":false}'), 'danger');
  assert.equal(auditActionTone('PERMISSION_STATUS_UPDATE', '{"active":true}'), 'create');
  assert.equal(auditActionTone('ROLE_STATUS_UPDATE', 'malformed{'), 'update');
});

test('validateIdentityFields handles null/legacy empty fields safely and formatUnboundProfileOption falls back cleanly', () => {
  // Null inputs must never throw TypeError
  const nullErrors = validateIdentityFields({ fullName: null, email: null });
  assert.ok(nullErrors.fullName);
  assert.ok(nullErrors.email);

  // Legacy user with NULL fullName/email can be soft-disabled without forcing name entry
  const legacyAllowed = validateIdentityFields({
    fullName: '',
    email: '',
    allowEmptyFullName: true,
    allowEmptyEmail: true,
  });
  assert.deepEqual(legacyAllowed, {});

  // Non-empty invalid email is still rejected even when allowEmptyEmail is true
  const invalidEmail = validateIdentityFields({
    fullName: '',
    email: 'not-an-email',
    allowEmptyFullName: true,
    allowEmptyEmail: true,
  });
  assert.equal(invalidEmail.fullName, undefined);
  assert.ok(invalidEmail.email);

  // Option label fallback when unbound profile ho_ten IS NULL
  assert.equal(
    formatUnboundProfileOption({
      code: 'CB009',
      fullName: null,
      sourceSystem: 'DAO_TAO',
      sourceId: 'EXT-9',
    }),
    'CB009 · Chưa có họ tên (DAO_TAO:EXT-9)',
  );
  assert.equal(
    formatUnboundProfileOption({
      code: '102210001',
      fullName: '  Nguyễn Văn A  ',
      sourceSystem: 'DAO_TAO',
      sourceId: 'SV-1',
    }),
    '102210001 · Nguyễn Văn A (DAO_TAO:SV-1)',
  );
});

test('audit compares only changed fields and maps permission changes by meaning', () => {
  const changes = (before, after) => auditChanges(JSON.stringify(before), JSON.stringify(after));
  assert.deepEqual(changes({ deniedPermissionCodes: [] }, { deniedPermissionCodes: ['drl.signing.reconcile'] }),
    [{ label: 'Đối soát ký số', before: 'Theo mẫu', after: 'Chặn riêng' }]);
  assert.deepEqual(changes({ permissionCodes: ['drl.round.manage'] }, { permissionCodes: [] }),
    [{ label: 'Quản lý đợt', before: 'Có trong mẫu', after: 'Ngoài mẫu' }]);
  assert.deepEqual(changes({ active: true, email: 'old', authzVersion: 1 }, { active: false, email: 'new', authzVersion: 2 }),
    [{ label: 'Trạng thái', before: 'Đang bật', after: 'Đã tắt' }]);
  assert.deepEqual(auditChanges('broken', '{}'), []);
  assert.deepEqual(auditChanges(null, '{"active":true}'), [{ label: 'Trạng thái', before: 'Chưa có', after: 'Đang bật' }]);
  assert.deepEqual(changes({ effectiveTo: '2026-12-01T01:00:00Z' }, { effectiveTo: null })[0].after, 'Không giới hạn');
  assert.equal(auditActorLabel({ actorDisplayName: '  Lê Lan ', actorUserId: '11' }), 'Lê Lan');
  assert.equal(auditActorLabel({ actorUserId: '11' }), 'Người dùng #11');
  assert.equal(auditActorLabel({ actorUserId: null }), 'Hệ thống');
});
