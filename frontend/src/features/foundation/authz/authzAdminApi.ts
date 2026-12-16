import { ROLES_API } from '../../../shared/authz/adminPaths.mjs';
import type { ApiJsonResult } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { buildQueryString, isStrongEtag } from './authzAdminModel';
import { adminJson, catalogFor, invalidateCatalog } from './authzCatalogCache';
import type {
  AuditEntryResponse,
  CreateGrantPayload,
  EntityWithEtag,
  GrantDetailResponse,
  GrantSummaryResponse,
  IdentityDetailResponse,
  IdentitySummaryResponse,
  PageResponse,
  PermissionSummaryResponse,
  ProfileType,
  RoleSummaryResponse,
  RoleTemplateResponse,
  UnboundProfileResponse,
  UpdateGrantPayload,
  UpdateIdentityPayload,
  UserEffectivePermissionsResponse,
} from './authzAdminTypes';

const GRANTS_API = ROLES_API + '/cap-quyen';
const IDENTITIES_API = ROLES_API + '/nguoi-dung';
const ROLE_CATALOG_API = ROLES_API + '/vai-tro';
const PERMISSIONS_API = ROLES_API + '/quyen';

function roleTemplateUrl(roleCode: string, moduleCode: string) {
  return `${ROLE_CATALOG_API}/${encodeURIComponent(roleCode)}/phan-he/${encodeURIComponent(moduleCode)}/quyen`;
}

export { invalidateCatalog };
export type { EntityWithEtag };

function toEntityWithEtag<T extends { etag: string }>(res: ApiJsonResult<T>): EntityWithEtag<T> {
  const etag = isStrongEtag(res.etag) ? res.etag : res.data.etag;
  return {
    data: res.data,
    etag,
    status: res.status,
    idempotencyReplayed: res.idempotencyReplayed,
  };
}

function requireValidIfMatch(ifMatch: string): string {
  if (!isStrongEtag(ifMatch)) {
    throw new Error('Thiếu strong ETag (If-Match) hợp lệ. Vui lòng tải lại bản mới nhất.');
  }
  return ifMatch.trim();
}

// ---------------------------------------------------------------------------
// Group 3A — Direct Grants & per-grant DENY (7 endpoints)
// ---------------------------------------------------------------------------

export async function listGrants(
  client: AuthClient,
  filters: {
    userId?: string;
    roleCode?: string;
    moduleCode?: string;
    status?: string;
    profileType?: string;
    keyword?: string;
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<PageResponse<GrantSummaryResponse>> {
  const qs = buildQueryString(filters);
  const res = await adminJson<PageResponse<GrantSummaryResponse>>(
    client,
    `${GRANTS_API}${qs}`,
    { signal },
  );
  return res.data;
}

export async function createGrant(
  client: AuthClient,
  payload: CreateGrantPayload,
  idempotencyKey: string,
): Promise<EntityWithEtag<GrantDetailResponse>> {
  const res = await adminJson<GrantDetailResponse>(client, GRANTS_API, {
    method: 'POST',
    body: payload,
    idempotencyKey,
  });
  return toEntityWithEtag(res);
}

export async function getGrant(
  client: AuthClient,
  grantId: string,
  signal?: AbortSignal,
): Promise<EntityWithEtag<GrantDetailResponse>> {
  const res = await adminJson<GrantDetailResponse>(
    client,
    `${GRANTS_API}/${encodeURIComponent(grantId)}`,
    { signal },
  );
  return toEntityWithEtag(res);
}

export async function updateGrant(
  client: AuthClient,
  grantId: string,
  ifMatch: string,
  payload: UpdateGrantPayload,
): Promise<EntityWithEtag<GrantDetailResponse>> {
  const res = await adminJson<GrantDetailResponse>(
    client,
    `${GRANTS_API}/${encodeURIComponent(grantId)}`,
    {
      method: 'PATCH',
      ifMatch: requireValidIfMatch(ifMatch),
      body: payload,
    },
  );
  return toEntityWithEtag(res);
}

export async function revokeGrant(
  client: AuthClient,
  grantId: string,
  ifMatch: string,
  reason: string,
): Promise<EntityWithEtag<GrantDetailResponse>> {
  const res = await adminJson<GrantDetailResponse>(
    client,
    `${GRANTS_API}/${encodeURIComponent(grantId)}/thu-hoi`,
    {
      method: 'POST',
      ifMatch: requireValidIfMatch(ifMatch),
      body: { reason: reason.trim() },
    },
  );
  return toEntityWithEtag(res);
}

export async function updateGrantDeniedPermissions(
  client: AuthClient,
  grantId: string,
  ifMatch: string,
  deniedPermissionCodes: string[],
  reason: string,
): Promise<EntityWithEtag<GrantDetailResponse>> {
  const res = await adminJson<GrantDetailResponse>(
    client,
    `${GRANTS_API}/${encodeURIComponent(grantId)}/ngoai-le-chan`,
    {
      method: 'PUT',
      ifMatch: requireValidIfMatch(ifMatch),
      body: { deniedPermissionCodes, reason: reason.trim() },
    },
  );
  return toEntityWithEtag(res);
}

export async function getUserEffectivePermissions(
  client: AuthClient,
  userId: string,
  signal?: AbortSignal,
): Promise<UserEffectivePermissionsResponse> {
  const res = await adminJson<UserEffectivePermissionsResponse>(
    client,
    `${IDENTITIES_API}/${encodeURIComponent(userId)}/hieu-luc`,
    { signal },
  );
  return res.data;
}

// ---------------------------------------------------------------------------
// Group 3B — Role Templates (3 endpoints)
// ---------------------------------------------------------------------------

export async function listRoles(
  client: AuthClient,
  signal?: AbortSignal,
): Promise<RoleSummaryResponse[]> {
  signal?.throwIfAborted();
  invalidateCatalog(client);
  const res = await adminJson<RoleSummaryResponse[]>(client, ROLE_CATALOG_API + '?includeTemplates=true', { signal });
  if (res.catalog) {
    for (const role of res.data) {
      for (const data of role.templates ?? []) {
        if (role.roleCode !== data.roleCode || !role.supportedModuleCodes.includes(data.moduleCode)
          || !isStrongEtag(data.etag) || !Array.isArray(data.permissions)) continue;
        res.catalog.templates.set(roleTemplateUrl(data.roleCode, data.moduleCode), {
          data, etag: data.etag, status: 200, idempotencyReplayed: null,
        });
      }
    }
  }
  return res.data;
}

export async function getRoleTemplate(
  client: AuthClient,
  roleCode: string,
  moduleCode: string,
  signal?: AbortSignal,
  force = false,
): Promise<EntityWithEtag<RoleTemplateResponse>> {
  signal?.throwIfAborted();
  const url = roleTemplateUrl(roleCode, moduleCode);
  const catalog = catalogFor(client);
  const cached = catalog.templates.get(url);
  if (cached && !force) return cached;

  catalog.templates.delete(url);
  const ticket = Symbol();
  catalog.pending.set(url, ticket);
  try {
    const res = await adminJson<RoleTemplateResponse>(client, url, { signal });
    const result = toEntityWithEtag(res);
    if (catalog.pending.get(url) === ticket && res.data.roleCode === roleCode
      && res.data.moduleCode === moduleCode && isStrongEtag(result.etag) && Array.isArray(res.data.permissions)) {
      res.catalog?.templates.set(url, result);
    }
    return result;
  } finally {
    if (catalog.pending.get(url) === ticket) catalog.pending.delete(url);
  }
}

export async function updateRoleTemplate(
  client: AuthClient,
  roleCode: string,
  moduleCode: string,
  ifMatch: string,
  permissionCodes: string[],
  reason: string,
): Promise<EntityWithEtag<RoleTemplateResponse>> {
  const res = await adminJson<RoleTemplateResponse>(
    client,
    roleTemplateUrl(roleCode, moduleCode),
    {
      method: 'PUT',
      ifMatch: requireValidIfMatch(ifMatch),
      body: { permissionCodes, reason: reason.trim() },
    },
  );
  return toEntityWithEtag(res);
}

// ---------------------------------------------------------------------------
// Group 3C — Permissions, Kill-switches & Audit Log (4 endpoints)
// ---------------------------------------------------------------------------

export async function listPermissions(
  client: AuthClient,
  filters: {
    moduleCode?: string;
    applicableModuleCode?: string;
    requiredScope?: string;
    active?: string;
  } = {},
  signal?: AbortSignal,
): Promise<PermissionSummaryResponse[]> {
  const qs = buildQueryString(filters);
  const res = await adminJson<PermissionSummaryResponse[]>(
    client,
    `${PERMISSIONS_API}${qs}`,
    { signal },
  );
  return res.data;
}

export async function updateRoleStatus(
  client: AuthClient,
  roleCode: string,
  ifMatch: string,
  active: boolean,
  reason: string,
): Promise<EntityWithEtag<RoleSummaryResponse>> {
  const res = await adminJson<RoleSummaryResponse>(
    client,
    `${ROLE_CATALOG_API}/${encodeURIComponent(roleCode)}/trang-thai`,
    {
      method: 'PATCH',
      ifMatch: requireValidIfMatch(ifMatch),
      body: { active, reason: reason.trim() },
    },
  );
  return toEntityWithEtag(res);
}

export async function updatePermissionStatus(
  client: AuthClient,
  permissionCode: string,
  ifMatch: string,
  active: boolean,
  reason: string,
): Promise<EntityWithEtag<PermissionSummaryResponse>> {
  const res = await adminJson<PermissionSummaryResponse>(
    client,
    `${PERMISSIONS_API}/${encodeURIComponent(permissionCode)}/trang-thai`,
    {
      method: 'PATCH',
      ifMatch: requireValidIfMatch(ifMatch),
      body: { active, reason: reason.trim() },
    },
  );
  return toEntityWithEtag(res);
}

export async function listAuditLogs(
  client: AuthClient,
  filters: {
    action?: string;
    keyword?: string;
    actorUserId?: string;
    targetType?: string;
    targetId?: string;
    from?: string;
    to?: string;
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<PageResponse<AuditEntryResponse>> {
  const qs = buildQueryString(filters);
  const res = await adminJson<PageResponse<AuditEntryResponse>>(
    client,
    `${ROLES_API}/nhat-ky${qs}`,
    { signal },
  );
  return res.data;
}

// ---------------------------------------------------------------------------
// Group L1A (§5.4) — Identity Directory, User Picker & Activation (6 endpoints)
// ---------------------------------------------------------------------------

export async function listIdentities(
  client: AuthClient,
  filters: {
    keyword?: string;
    active?: string;
    profileType?: string;
    grantRoleCode?: string;
    grantModuleCode?: string;
    hasActiveGrant?: boolean;
    roleCode?: string;
    moduleCode?: string;
    userId?: string;
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<PageResponse<IdentitySummaryResponse>> {
  const qs = buildQueryString(filters);
  const res = await adminJson<PageResponse<IdentitySummaryResponse>>(
    client,
    `${IDENTITIES_API}${qs}`,
    { signal },
  );
  return res.data;
}

export async function getIdentity(
  client: AuthClient,
  userId: string,
  signal?: AbortSignal,
): Promise<EntityWithEtag<IdentityDetailResponse>> {
  const res = await adminJson<IdentityDetailResponse>(
    client,
    `${IDENTITIES_API}/${encodeURIComponent(userId)}`,
    { signal },
  );
  return toEntityWithEtag(res);
}

export async function listUnboundProfiles(
  client: AuthClient,
  params: {
    accountId: string;
    profileType: ProfileType;
    keyword?: string;
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<PageResponse<UnboundProfileResponse>> {
  const qs = buildQueryString(params);
  const res = await adminJson<PageResponse<UnboundProfileResponse>>(
    client,
    `${ROLES_API}/ho-so-chua-gan${qs}`,
    { signal },
  );
  return res.data;
}

export async function updateIdentity(
  client: AuthClient,
  userId: string,
  ifMatch: string,
  payload: UpdateIdentityPayload,
): Promise<EntityWithEtag<IdentityDetailResponse>> {
  const res = await adminJson<IdentityDetailResponse>(
    client,
    `${IDENTITIES_API}/${encodeURIComponent(userId)}`,
    {
      method: 'PATCH',
      ifMatch: requireValidIfMatch(ifMatch),
      body: payload,
    },
  );
  return toEntityWithEtag(res);
}
