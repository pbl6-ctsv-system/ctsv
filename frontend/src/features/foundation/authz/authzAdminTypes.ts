export type GrantStatus = 'ACTIVE' | 'SCHEDULED' | 'ENDED';

export type AuditTargetType = 'GRANT' | 'ROLE_TEMPLATE' | 'ROLE' | 'PERMISSION' | 'IDENTITY' | 'ACCOUNT';

export type ProfileType = 'staff' | 'student';

export type AuthzAdminTabId = 'grants' | 'templates' | 'switches' | 'audit';

export interface EntityWithEtag<T> {
  data: T;
  etag: string;
  status: number;
  idempotencyReplayed: boolean | null;
}

export interface OffsetPage {
  number: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface PageResponse<T> {
  items: T[];
  page: OffsetPage;
}

export interface EffectiveBreakdownResponse {
  grantStatus: GrantStatus;
  templatePermissions: string[];
  deniedPermissions: string[];
  inactiveDeniedPermissions: string[];
  killSwitchedPermissions: string[];
  projectedPermissions: string[];
  effectivePermissions: string[];
}

export interface GrantSummaryResponse {
  grantId: string;
  userId: string;
  fullName: string | null;
  email?: string | null;
  roleCode: string;
  roleName: string;
  moduleCode: string;
  grantStatus: GrantStatus;
  effectiveFrom: string;
  effectiveTo: string | null;
  deniedCount: number;
  etag: string;
}

export interface GrantDetailResponse {
  grantId: string;
  userId: string;
  fullName: string | null;
  email?: string | null;
  roleCode: string;
  roleName: string;
  moduleCode: string;
  effectiveFrom: string;
  effectiveTo: string | null;
  etag: string;
  reused?: boolean | null;
  effectiveBreakdown: EffectiveBreakdownResponse;
}

export interface UserEffectivePermissionsResponse {
  userId: string;
  fullName: string | null;
  email?: string | null;
  active: boolean;
  staffId: string | null;
  studentId: string | null;
  platformPermissions: string[];
  managementPermissions: Record<string, string[]>;
  grantCounts?: Partial<Record<GrantStatus, number>>;
  accountIds?: string[];
}

export interface RoleSummaryResponse {
  roleCode: string;
  name: string;
  assignmentType: 'GAN_TRUC_TIEP' | 'SUY_DIEN_DONG' | string;
  defaultScope: string;
  active: boolean;
  protected: boolean;
  supportedModuleCodes: string[];
  templates?: RoleTemplateResponse[];
  permissionCount: number;
  etag: string;
}

export interface RoleCeilingPermissionResponse {
  permissionCode: string;
  requiredScope: string;
  readOnly: boolean;
  granted: boolean;
  locked: boolean;
  permissionActive: boolean;
}

export interface RoleTemplateResponse {
  roleCode: string;
  moduleCode: string;
  etag: string;
  permissions: RoleCeilingPermissionResponse[];
}

export interface PermissionSummaryResponse {
  permissionCode: string;
  moduleCode: string;
  readOnly: boolean;
  active: boolean;
  protected: boolean;
  supportedScopes: string[];
  etag: string;
}

export interface AuditEntryResponse {
  id: string;
  actorUserId: string | null;
  actorDisplayName: string | null;
  targetType: AuditTargetType | string;
  targetId: string;
  action: string;
  beforeSnapshot: string | null;
  afterSnapshot: string | null;
  reason: string | null;
  correlationId: string | null;
  createdAt: string;
}

export interface ProfileAttachmentPayload {
  profileType: ProfileType;
  profileId: string;
}

export interface IdentitySummaryResponse {
  activeGrants?: { roleCode: string; roleName: string; moduleCode: string }[];
  userId: string;
  fullName: string | null;
  email?: string | null;
  active: boolean;
  staffId: string | null;
  studentId: string | null;
  accountIds?: string[];
  etag?: string;
  employmentConfirmationRequired?: boolean;
}

export interface IdentityDetailResponse extends IdentitySummaryResponse {
  email: string | null;
  accountIds: string[];
  etag: string;
  authzVersion: number;
}

export interface UnboundProfileResponse {
  profileId: string;
  profileType: ProfileType | string;
  sourceSystem: string;
  sourceId: string;
  code: string;
  fullName: string | null;
}

export interface CreateGrantPayload {
  userId: string;
  roleCode: string;
  moduleCode: string;
  effectiveFrom: string;
  effectiveTo?: string;
  deniedPermissionCodes: string[];
  reason: string;
  confirmEmployment?: true;
}

export interface UpdateGrantPayload {
  effectiveFrom?: string;
  effectiveTo?: string;
  clearEffectiveTo?: true;
  reason: string;
}

export interface UpdateIdentityPayload {
  fullName?: string;
  email?: string | null;
  active?: boolean;
  profiles?: ProfileAttachmentPayload[];
  reason: string;
}

export interface SharedAuthzCatalog {
  readonly roles: RoleSummaryResponse[];
  readonly rolesLoading: boolean;
  readonly rolesError: unknown;
  readonly permissions: PermissionSummaryResponse[];
  readonly permsLoading: boolean;
  readonly permsError: unknown;
  readonly refreshRoles: () => void;
  readonly refreshPermissions: () => void;
  readonly refreshAll: () => void;
  readonly patchRole: (updated: RoleSummaryResponse) => void;
  readonly patchPermission: (updated: PermissionSummaryResponse) => void;
}
