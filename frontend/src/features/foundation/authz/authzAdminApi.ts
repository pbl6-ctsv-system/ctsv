import { apiJson, type ApiJsonResult } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { buildQueryString, isStrongEtag } from './authzAdminModel';
import type {
  AuditEntryResponse,
  CreateGrantPayload,
  CreateIdentityPayload,
  GrantDetailResponse,
  GrantSummaryResponse,
  HasNextPageResponse,
  IdentityDetailResponse,
  IdentitySummaryResponse,
  PageResponse,
  PermissionSummaryResponse,
  ProfileType,
  RoleSummaryResponse,
  RoleTemplateResponse,
  UnactivatedAccountResponse,
  UnboundProfileResponse,
  UpdateGrantPayload,
  UpdateIdentityPayload,
  UserEffectivePermissionsResponse,
} from './authzAdminTypes';

const AUTHZ_ADMIN_BASE = '/api/ctsv/nen-tang/quan-tri/phan-quyen';

export interface EntityWithEtag<T> {
  data: T;
  etag: string;
  status: number;
  idempotencyReplayed: boolean | null;
}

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
    keyword?: string;
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<PageResponse<GrantSummaryResponse>> {
  const qs = buildQueryString(filters);
  const res = await apiJson<PageResponse<GrantSummaryResponse>>(
    client,
    `${AUTHZ_ADMIN_BASE}/cap-quyen${qs}`,
    { signal },
  );
  return res.data;
}

export async function createGrant(
  client: AuthClient,
  payload: CreateGrantPayload,
  idempotencyKey: string,
): Promise<EntityWithEtag<GrantDetailResponse>> {
  const res = await apiJson<GrantDetailResponse>(client, `${AUTHZ_ADMIN_BASE}/cap-quyen`, {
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
  const res = await apiJson<GrantDetailResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/cap-quyen/${encodeURIComponent(grantId)}`,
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
  const res = await apiJson<GrantDetailResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/cap-quyen/${encodeURIComponent(grantId)}`,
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
  const res = await apiJson<GrantDetailResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/cap-quyen/${encodeURIComponent(grantId)}/thu-hoi`,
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
  const res = await apiJson<GrantDetailResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/cap-quyen/${encodeURIComponent(grantId)}/ngoai-le-chan`,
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
  const res = await apiJson<UserEffectivePermissionsResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/nguoi-dung/${encodeURIComponent(userId)}/hieu-luc`,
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
  const res = await apiJson<RoleSummaryResponse[]>(client, `${AUTHZ_ADMIN_BASE}/vai-tro`, { signal });
  return res.data;
}

export async function getRoleTemplate(
  client: AuthClient,
  roleCode: string,
  moduleCode: string,
  signal?: AbortSignal,
): Promise<EntityWithEtag<RoleTemplateResponse>> {
  const res = await apiJson<RoleTemplateResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/vai-tro/${encodeURIComponent(roleCode)}/phan-he/${encodeURIComponent(moduleCode)}/quyen`,
    { signal },
  );
  return toEntityWithEtag(res);
}

export async function updateRoleTemplate(
  client: AuthClient,
  roleCode: string,
  moduleCode: string,
  ifMatch: string,
  permissionCodes: string[],
  reason: string,
): Promise<EntityWithEtag<RoleTemplateResponse>> {
  const res = await apiJson<RoleTemplateResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/vai-tro/${encodeURIComponent(roleCode)}/phan-he/${encodeURIComponent(moduleCode)}/quyen`,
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
  const res = await apiJson<PermissionSummaryResponse[]>(
    client,
    `${AUTHZ_ADMIN_BASE}/quyen${qs}`,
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
  const res = await apiJson<RoleSummaryResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/vai-tro/${encodeURIComponent(roleCode)}/trang-thai`,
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
  const res = await apiJson<PermissionSummaryResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/quyen/${encodeURIComponent(permissionCode)}/trang-thai`,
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
  const res = await apiJson<PageResponse<AuditEntryResponse>>(
    client,
    `${AUTHZ_ADMIN_BASE}/nhat-ky${qs}`,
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
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<PageResponse<IdentitySummaryResponse>> {
  const qs = buildQueryString(filters);
  const res = await apiJson<PageResponse<IdentitySummaryResponse>>(
    client,
    `${AUTHZ_ADMIN_BASE}/nguoi-dung${qs}`,
    { signal },
  );
  return res.data;
}

export async function getIdentity(
  client: AuthClient,
  userId: string,
  signal?: AbortSignal,
): Promise<EntityWithEtag<IdentityDetailResponse>> {
  const res = await apiJson<IdentityDetailResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/nguoi-dung/${encodeURIComponent(userId)}`,
    { signal },
  );
  return toEntityWithEtag(res);
}

export async function listUnactivatedAccounts(
  client: AuthClient,
  filters: {
    keyword?: string;
    page?: number;
    size?: number;
  },
  signal?: AbortSignal,
): Promise<HasNextPageResponse<UnactivatedAccountResponse>> {
  const qs = buildQueryString(filters);
  const res = await apiJson<HasNextPageResponse<UnactivatedAccountResponse>>(
    client,
    `${AUTHZ_ADMIN_BASE}/tai-khoan-chua-kich-hoat${qs}`,
    { signal },
  );
  return res.data;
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
  const res = await apiJson<PageResponse<UnboundProfileResponse>>(
    client,
    `${AUTHZ_ADMIN_BASE}/ho-so-chua-gan${qs}`,
    { signal },
  );
  return res.data;
}

export async function createIdentity(
  client: AuthClient,
  payload: CreateIdentityPayload,
  idempotencyKey: string,
): Promise<EntityWithEtag<IdentityDetailResponse>> {
  const res = await apiJson<IdentityDetailResponse>(client, `${AUTHZ_ADMIN_BASE}/nguoi-dung`, {
    method: 'POST',
    body: payload,
    idempotencyKey,
  });
  return toEntityWithEtag(res);
}

export async function updateIdentity(
  client: AuthClient,
  userId: string,
  ifMatch: string,
  payload: UpdateIdentityPayload,
): Promise<EntityWithEtag<IdentityDetailResponse>> {
  const res = await apiJson<IdentityDetailResponse>(
    client,
    `${AUTHZ_ADMIN_BASE}/nguoi-dung/${encodeURIComponent(userId)}`,
    {
      method: 'PATCH',
      ifMatch: requireValidIfMatch(ifMatch),
      body: payload,
    },
  );
  return toEntityWithEtag(res);
}
