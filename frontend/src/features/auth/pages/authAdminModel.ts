import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { VerifiedProfileLink } from './AccountProfileFields';

export interface AuthRoleItem {
  id: string;
  code: string;
  name: string;
  active: boolean;
}

export interface AuthFunctionItem {
  id: string;
  code: string;
  name: string;
  active: boolean;
}

export interface AuthAccountSummary {
  assignedRoles?: AuthRoleItem[];
  accountId: string;
  username: string;
  active: boolean;
}

export interface AuthAccountDetail {
  accountId: string;
  username: string;
  active: boolean;
  roles: AuthRoleItem[];
  functions: AuthFunctionItem[];
  profileLinks: VerifiedProfileLink[];
}

export interface AuthRbacCatalog {
  roles: AuthRoleItem[];
  functions: AuthFunctionItem[];
  roleFunctions: Array<{ roleId: string; functionId: string }>;
  accountRoles: Array<{ accountId: string; roleId: string }> | null;
}

export function isEtagConflictError(err: unknown): boolean {
  return (
    err instanceof ApiError &&
    (err.status === 412 || err.code === 'ETAG_MISMATCH' || err.code === 'VERSION_CONFLICT')
  );
}

export function isValidNumericRoleId(id: string): boolean {
  return /^[1-9][0-9]*$/.test(id);
}

export function normalizeAccountDetail(raw: Record<string, unknown>): AuthAccountDetail {
  const rawRoles = Array.isArray(raw.roles) ? raw.roles : [];
  const roles: AuthRoleItem[] = rawRoles.map((r) => {
    if (typeof r === 'string') {
      return { id: '', code: r, name: r, active: true };
    }
    const obj = (r ?? {}) as Record<string, unknown>;
    return {
      id: obj.id != null ? String(obj.id) : '',
      code: String(obj.code ?? ''),
      name: String(obj.name ?? obj.code ?? ''),
      active: obj.active !== false,
    };
  });

  const rawFunctions = Array.isArray(raw.functions) ? raw.functions : [];
  const functions: AuthFunctionItem[] = rawFunctions.map((f) => {
    const obj = (f ?? {}) as Record<string, unknown>;
    return {
      id: obj.id != null ? String(obj.id) : '',
      code: String(obj.code ?? ''),
      name: String(obj.name ?? obj.code ?? ''),
      active: obj.active !== false,
    };
  });

  const rawLinks = Array.isArray(raw.profileLinks) ? raw.profileLinks : [];
  const profileLinks: VerifiedProfileLink[] = rawLinks.map((l) => {
    const obj = (l ?? {}) as Record<string, unknown>;
    return {
      sourceSystem: String(obj.sourceSystem ?? ''),
      profileType: String(obj.profileType ?? ''),
      sourceId: String(obj.sourceId ?? ''),
    };
  });

  return {
    accountId: String(raw.accountId ?? ''),
    username: String(raw.username ?? ''),
    active: raw.active === true,
    roles,
    functions,
    profileLinks,
  };
}

export function normalizeRbacCatalog(raw: Record<string, unknown> | null | undefined): AuthRbacCatalog {
  const roles: AuthRoleItem[] = Array.isArray(raw?.roles)
    ? raw.roles.map((r: Record<string, unknown>) => ({
        id: r?.id != null ? String(r.id) : '',
        code: String(r?.code ?? ''),
        name: String(r?.name ?? r?.code ?? ''),
        active: r?.active === true,
      }))
    : [];

  const functions: AuthFunctionItem[] = Array.isArray(raw?.functions)
    ? raw.functions.map((f: Record<string, unknown>) => ({
        id: f?.id != null ? String(f.id) : '',
        code: String(f?.code ?? ''),
        name: String(f?.name ?? f?.code ?? ''),
        active: f?.active === true,
      }))
    : [];

  const roleFunctions = Array.isArray(raw?.roleFunctions)
    ? raw.roleFunctions.map((rf: Record<string, unknown>) => ({
        roleId: String(rf?.roleId ?? ''),
        functionId: String(rf?.functionId ?? ''),
      }))
    : [];

  const accountRoles = Array.isArray(raw?.accountRoles)
    ? raw.accountRoles.map((ar: Record<string, unknown>) => ({
        accountId: String(ar?.accountId ?? ''),
        roleId: String(ar?.roleId ?? ''),
      }))
    : null;

  return { roles, functions, roleFunctions, accountRoles };
}

/**
 * Resolves the real DB-assigned roles for an account, including when the account is locked
 * (`active === false`) or a role has been deactivated (`role.active === false`).
 */
export function resolveAssignedAccountRoles(
  account: AuthAccountDetail,
  catalog: AuthRbacCatalog | null,
): AuthRoleItem[] {
  const catalogById = new Map<string, AuthRoleItem>();
  const catalogByCode = new Map<string, AuthRoleItem>();
  for (const role of catalog?.roles ?? []) {
    if (role.id) {
      catalogById.set(role.id, role);
    }
    if (role.code) {
      catalogByCode.set(role.code, role);
    }
  }

  if (catalog && catalog.accountRoles !== null) {
    const seen = new Set<string>();
    const assigned: AuthRoleItem[] = [];
    for (const ar of catalog.accountRoles) {
      if (ar.accountId && ar.accountId !== account.accountId) {
        continue;
      }
      if (!ar.roleId || seen.has(ar.roleId)) {
        continue;
      }
      seen.add(ar.roleId);
      const matched = catalogById.get(ar.roleId);
      assigned.push(
        matched ?? {
          id: ar.roleId,
          code: `ROLE_${ar.roleId}`,
          name: `Vai trò #${ar.roleId}`,
          active: false,
        },
      );
    }
    return assigned;
  }

  return account.roles.map((r) => {
    if (isValidNumericRoleId(r.id)) {
      return r;
    }
    const matched = r.code ? catalogByCode.get(r.code) : undefined;
    return matched ? { ...r, id: matched.id, name: matched.name, active: matched.active } : r;
  });
}
