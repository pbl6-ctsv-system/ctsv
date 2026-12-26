const modules = ['DRL', 'SHCN', 'MGHP', 'HOC_BONG'] as const;
const roles = {CA_NHAN: 'sinh_vien', LOP: 'lop_truong'} as const;

export type ModuleCode = typeof modules[number];
export type Scope = keyof typeof roles;
export type Mode = 'ACTIVE' | 'HISTORY_ONLY';
export type Area = {
  mode: Mode;
  roleAccess: {roleCode: string; mode: Mode}[];
  navPermissions: string[];
};
export type Rights = {
  authzRevision: string;
  identity: {userId: string; studentId: string | null; staffId: string | null};
  degradedModules: string[];
  platformPermissions: string[];
  contextualAreas: Partial<Record<ModuleCode, Partial<Record<Scope, Area>>>>;
};

function record(value: unknown): Record<string,unknown> {
  if (!value || typeof value !== 'object' || Array.isArray(value)) throw new Error('INVALID_RIGHTS');
  return value as Record<string,unknown>;
}

function code(value: unknown): string {
  if (typeof value !== 'string' || !value.trim()) throw new Error('INVALID_RIGHTS');
  return value;
}

function codes(value: unknown): string[] {
  if (!Array.isArray(value)) throw new Error('INVALID_RIGHTS');
  return value.map(code);
}

function mode(value: unknown): Mode {
  if (value !== 'ACTIVE' && value !== 'HISTORY_ONLY') throw new Error('INVALID_RIGHTS');
  return value;
}

function parseArea(value: unknown): Area {
  const area = record(value);
  if (!Array.isArray(area.roleAccess)) throw new Error('INVALID_RIGHTS');
  const roleAccess = area.roleAccess.map(item => {
    const role = record(item);
    return {roleCode: code(role.roleCode), mode: mode(role.mode)};
  });
  return {mode: mode(area.mode), roleAccess, navPermissions: codes(area.navPermissions)};
}

export function parseRights(raw: unknown): Rights {
  const source = record(raw);
  const identity = record(source.identity);
  const areas = record(source.contextualAreas);
  const contextualAreas: Rights['contextualAreas'] = {};
  for (const module of modules) {
    if (areas[module] === undefined) continue;
    const scopes = record(areas[module]);
    const result: Partial<Record<Scope, Area>> = {};
    for (const scope of ['CA_NHAN', 'LOP'] as const) {
      if (scopes[scope] !== undefined) result[scope] = parseArea(scopes[scope]);
    }
    contextualAreas[module] = result;
  }
  return {
    authzRevision: code(source.authzRevision),
    identity: {
      userId: code(identity.userId),
      studentId: identity.studentId == null ? null : code(identity.studentId),
      staffId: identity.staffId == null ? null : code(identity.staffId),
    },
    platformPermissions: codes(source.platformPermissions),
    degradedModules: source.degradedModules === undefined ? [] : codes(source.degradedModules),
    contextualAreas,
  };
}

export function access(rights: Rights, module: ModuleCode, scope: Scope, permission: string):
    Mode | 'DENIED' | 'DEGRADED' {
  if (rights.degradedModules.includes(module)) return 'DEGRADED';
  const area = rights.contextualAreas[module]?.[scope];
  if (!rights.identity.studentId || !area?.navPermissions.includes(permission)) return 'DENIED';
  // LOP aggregates class leaders and advisors. The area alone cannot prove leader access.
  const matches = area.roleAccess.filter(role => role.roleCode === roles[scope]);
  if (matches.length !== 1) return 'DENIED';
  return area.mode === 'HISTORY_ONLY' ? area.mode : matches[0].mode;
}
