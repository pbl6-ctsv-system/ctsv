import type { AreaAccess, DynamicScope } from '../../shared/authz/types.ts';
import { DEMO_ACCOUNTS } from '../../features/auth/demoAccounts.ts';
import examples from '../bootstrap-examples.json' with { type: 'json' };
import { createBindings, ROLES, permissionName } from './catalogue.ts';
import type { Binding } from './catalogue.ts';
import type { Capabilities, ModuleCode } from '../../shared/authz/types.ts';
import type { AuditEntry, EffectiveAccount, EffectiveBreakdown, GrantInfo, GrantModuleCode, GrantStatus, PermissionInfo, RoleCode, RoleInfo, UserOption } from '../../features/authz-admin/types.ts';
export interface Grant { grantId: string; userId: string; roleCode: RoleCode; moduleCode: GrantModuleCode; effectiveFrom: string; effectiveTo: string | null; deniedPermissionCodes: string[]; version: number }
export interface RoleState { active: boolean; version: number; templates: Partial<Record<GrantModuleCode, string[]>> }
export interface PermissionState { active: boolean; version: number }
export class AuthzState {
  clock: () => number;
  drlContextOverrides=new Map<string,Partial<Record<DynamicScope,AreaAccess|null>>>();
  users: UserOption[] = DEMO_ACCOUNTS.map(({userId,username,displayName,staffId,studentId,active,hasCtsvAccess}) => ({userId,username,displayName,staffId,studentId,active,hasCtsvAccess}));
  bindings: Binding[] = createBindings();
  roles = new Map<RoleCode, RoleState>();
  permissions = new Map<string, PermissionState>();
  grants: Grant[] = [];
  audits: AuditEntry[] = [];
  catalogVersion = 42;
  userVersions = new Map<string, number>([['101', 7]]);
  nextGrant = 600;
  constructor(clock: () => number = () => Date.now()) {
    this.clock = clock;
    this.users.push({ userId: '110', username: 'dev.no-staff', displayName: 'Tài khoản kiểm thử thiếu cán bộ', staffId: null, studentId: null, active: true, hasCtsvAccess: true },
      { userId: '111', username: 'dev.disabled', displayName: 'Tài khoản kiểm thử đã khóa', staffId: '211', studentId: null, active: false, hasCtsvAccess: true });
    for (const role of ROLES) {
      const templates: RoleState['templates'] = {};
      for (const binding of this.bindings.filter(b => b.roleCode === role.code)) (templates[binding.moduleCode] ??= []).push(binding.permissionCode);
      this.roles.set(role.code, { active: true, version: 1, templates });
    }
    for (const b of this.bindings) this.permissions.set(b.permissionCode, { active: true, version: 1 });
    const ago = new Date(clock() - 30 * 86400000).toISOString();
    const seed = (grantId: string, userId: string, roleCode: RoleCode, moduleCode: GrantModuleCode, deniedPermissionCodes: string[] = [], effectiveFrom = ago, effectiveTo: string | null = null) => this.grants.push({ grantId, userId, roleCode, moduleCode, deniedPermissionCodes, effectiveFrom, effectiveTo, version: 1 });
    seed('400','100','admin_ctsv','CTSV'); seed('401','109','admin_ctsv','CTSV',['ctsv.sync.manage']);
    seed('410','101','cv_ctsv','MGHP'); seed('412','101','cv_ctsv','DRL',['drl.round.manage','ctsv.files.uploadDocument','drl.signing.reconcile']);
    seed('413','102','cv_ctsv','DRL'); seed('414','104','pho_truong_phong','DRL');
    seed('415','103','cv_ctsv','MGHP',[],new Date(clock() + 14 * 86400000).toISOString());
    seed('416','105','cv_ctsv','HOC_BONG',[],ago,new Date(clock() - 7 * 86400000).toISOString());
    this.audits.push({ id: '1', actorUserId: '100', targetType: 'GRANT', targetId: '412', action: 'CREATE_GRANT', beforeSnapshot: null,
      afterSnapshot: this.grantDto(this.grants.find(g => g.grantId === '412')!), reason: 'Phân công chuyên viên theo phạm vi công việc', correlationId: 'mock-authz-seed-001', createdAt: new Date(clock() - 3600000).toISOString() });
  }
  revision(userId: string) { return `c${this.catalogVersion}-u${this.userVersions.get(userId) ?? 0}`; }
  status(grant: Grant): GrantStatus {
    const now = this.clock(); const from = Date.parse(grant.effectiveFrom); const to = grant.effectiveTo === null ? Infinity : Date.parse(grant.effectiveTo);
    return from >= to || to <= now ? 'ENDED' : from > now ? 'SCHEDULED' : 'ACTIVE';
  }
  ceiling(roleCode: RoleCode, moduleCode: GrantModuleCode) { return this.bindings.filter(b => b.roleCode === roleCode && b.moduleCode === moduleCode); }
  resolve(roleCode: RoleCode, moduleCode: GrantModuleCode, denied: string[] = [], readOnly = false) {
    const role = this.roles.get(roleCode);
    if (!role?.active) return [];
    return this.ceiling(roleCode, moduleCode).filter(b => role.templates[moduleCode]?.includes(b.permissionCode) && this.permissions.get(b.permissionCode)?.active && !denied.includes(b.permissionCode) && (!readOnly || b.readOnly)).map(b => b.permissionCode);
  }
  breakdown(grant: Grant): EffectiveBreakdown {
    const template = this.roles.get(grant.roleCode)?.templates[grant.moduleCode] ?? [];
    const templatePermissions = this.ceiling(grant.roleCode, grant.moduleCode).filter(b => template.includes(b.permissionCode)).map(b => b.permissionCode);
    const projectedPermissions = this.resolve(grant.roleCode, grant.moduleCode, grant.deniedPermissionCodes);
    return { grantStatus: this.status(grant), templatePermissions,
      deniedPermissions: grant.deniedPermissionCodes.filter(p => templatePermissions.includes(p)),
      inactiveDeniedPermissions: grant.deniedPermissionCodes.filter(p => !templatePermissions.includes(p)),
      killSwitchedPermissions: templatePermissions.filter(p => !this.roles.get(grant.roleCode)?.active || !this.permissions.get(p)?.active),
      projectedPermissions, effectivePermissions: this.status(grant) === 'ACTIVE' ? projectedPermissions : [] };
  }
  grantEtag(grant: Grant) { return `"g${grant.grantId}-v${grant.version}-c${this.catalogVersion}-${this.status(grant)}"`; }
  grantDto(grant: Grant): GrantInfo {
    const user = this.users.find(u => u.userId === grant.userId)!;
    return { grantId: grant.grantId, userId: grant.userId, username: user.username, displayName: user.displayName, roleCode: grant.roleCode,
      moduleCode: grant.moduleCode, effectiveFrom: grant.effectiveFrom, effectiveTo: grant.effectiveTo, etag: this.grantEtag(grant), effectiveBreakdown: this.breakdown(grant) };
  }
  effective(userId: string): EffectiveAccount {
    const platformPermissions: string[] = []; const managementPermissions: EffectiveAccount['managementPermissions'] = {};
    const user = this.users.find(u => u.userId === userId);
    if (!user?.active || !user.hasCtsvAccess) return { userId, platformPermissions, managementPermissions };
    for (const grant of this.grants.filter(g => g.userId === userId && this.status(g) === 'ACTIVE')) {
      const values = this.resolve(grant.roleCode, grant.moduleCode, grant.deniedPermissionCodes);
      for (const value of values) if (['ctsv.roles.manage','ctsv.sync.manage','ctsv.student.read','ctsv.foundation.verify'].includes(value) && !platformPermissions.includes(value)) platformPermissions.push(value);
      if (grant.moduleCode !== 'CTSV' && values.length) managementPermissions[grant.moduleCode] = [...new Set([...(managementPermissions[grant.moduleCode] ?? []), ...values])];
    }
    return { userId, platformPermissions, managementPermissions };
  }
  bootstrap(userId: string): Capabilities {
    const user = this.users.find(u => u.userId === userId)!;
    const sampleIndex = ['101','103','105','106'].indexOf(userId);
    const contextualAreas: Capabilities['contextualAreas'] = sampleIndex >= 0 ? structuredClone(examples[sampleIndex].contextualAreas) as Capabilities['contextualAreas'] : {};
    if (userId === '107') contextualAreas.DRL = {
      CA_NHAN: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }], navPermissions: [] },
      LOP: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'lop_truong', mode: 'ACTIVE' }], navPermissions: [] },
    };
    const overrides=this.drlContextOverrides.get(userId);
    if(overrides){const drl=contextualAreas.DRL??{};for(const scope of ['CA_NHAN','LOP','DON_VI'] as const)if(scope in overrides){if(overrides[scope]===null)delete drl[scope];else drl[scope]=structuredClone(overrides[scope]!);}if(Object.keys(drl).length)contextualAreas.DRL=drl;else delete contextualAreas.DRL;}
    for (const [module, areas] of Object.entries(contextualAreas)) {
      for (const [scope, area] of Object.entries(areas!)) {
        area!.roleAccess = area!.roleAccess.filter(r => this.resolve(r.roleCode as RoleCode, module as ModuleCode, [], r.mode === 'HISTORY_ONLY').length > 0);
        area!.navPermissions = [...new Set(area!.roleAccess.flatMap(r => this.resolve(r.roleCode as RoleCode, module as ModuleCode, [], r.mode === 'HISTORY_ONLY')))];
        if (!area!.navPermissions.length) delete areas![scope as keyof typeof areas];
        else area!.mode = area!.roleAccess.some(r => r.mode === 'ACTIVE') ? 'ACTIVE' : 'HISTORY_ONLY';
      }
      if (!Object.keys(areas!).length) delete contextualAreas[module as ModuleCode];
    }
    const effective = this.effective(userId);
    return { authzRevision: this.revision(userId), identity: { userId, studentId: user.studentId, staffId: user.staffId }, authFunctions: ['ctsv.access'],
      platformPermissions: effective.platformPermissions, managementPermissions: effective.managementPermissions, contextualAreas };
  }
  roleEtag(role: RoleCode) { return `"r-${role}-${this.roles.get(role)!.version}-c${this.catalogVersion}"`; }
  roleDtos(): RoleInfo[] {
    return ROLES.map(role => ({ roleCode: role.code, name: role.name, assignmentType: role.direct ? 'GAN_TRUC_TIEP' : 'SUY_DIEN_DONG',
      defaultScope: role.scope, active: this.roles.get(role.code)!.active, protected: Boolean(role.protected),
      supportedModuleCodes: role.code === 'admin_ctsv' ? ['CTSV'] : ['MGHP','HOC_BONG','SHCN','DRL'],
      permissionCount: Object.values(this.roles.get(role.code)!.templates).flat().length, etag: this.roleEtag(role.code) }));
  }
  permissionDtos(): PermissionInfo[] {
    return [...this.permissions].map(([permissionCode, state]) => ({ permissionCode, name: permissionName(permissionCode), moduleCode: permissionCode.startsWith('ctsv.') ? 'CTSV' : ({ hocbong: 'HOC_BONG' }[permissionCode.split('.')[0]] ?? permissionCode.split('.')[0].toUpperCase()),
      readOnly: this.bindings.find(b => b.permissionCode === permissionCode)!.readOnly, active: state.active, protected: permissionCode === 'ctsv.roles.manage',
      supportedScopes: [...new Set(this.bindings.filter(b => b.permissionCode === permissionCode).map(b => b.requiredScope))], etag: `"p-${permissionCode}-${state.version}"` }));
  }
}

