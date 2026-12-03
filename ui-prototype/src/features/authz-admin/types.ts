import type { ModuleCode } from '../../shared/authz/types.ts';
export type GrantModuleCode = 'CTSV' | ModuleCode;
export type RoleCode = 'admin_ctsv' | 'pho_hieu_truong' | 'pho_truong_phong' | 'cv_ctsv' | 'khoa' | 'gvcn' | 'lop_truong' | 'sinh_vien';
export type GrantStatus = 'ACTIVE' | 'SCHEDULED' | 'ENDED';
export interface UserOption { userId: string; username: string; displayName: string; staffId: string | null; studentId: string | null; active: boolean; hasCtsvAccess: boolean }
export interface Collection<T> { items: T[]; page: { number: number; size: number; totalElements: number; totalPages: number }; allowedActions: string[]; meta: Record<string, string> }
export interface RoleInfo { roleCode: RoleCode; name: string; assignmentType: 'GAN_TRUC_TIEP' | 'SUY_DIEN_DONG'; defaultScope: string; active: boolean; protected: boolean; supportedModuleCodes: GrantModuleCode[]; permissionCount: number; etag: string }
export interface CeilingPermission { permissionCode: string; requiredScope: string; readOnly: boolean; granted: boolean; locked: boolean; permissionActive: boolean; defaultDenied: boolean }
export interface PermissionInfo { permissionCode: string; name: string; moduleCode: string; readOnly: boolean; active: boolean; protected: boolean; supportedScopes: string[]; etag: string }
export interface EffectiveBreakdown { grantStatus: GrantStatus; templatePermissions: string[]; deniedPermissions: string[]; inactiveDeniedPermissions: string[]; killSwitchedPermissions: string[]; projectedPermissions: string[]; effectivePermissions: string[] }
export interface GrantInfo { grantId: string; userId: string; username: string; displayName: string; roleCode: RoleCode; moduleCode: GrantModuleCode; effectiveFrom: string; effectiveTo: string | null; etag: string; effectiveBreakdown: EffectiveBreakdown }
export interface EffectiveAccount { userId: string; platformPermissions: string[]; managementPermissions: Partial<Record<ModuleCode, string[]>> }
export interface AuditEntry { id: string; actorUserId: string; targetType: string; targetId: string; action: string; beforeSnapshot: unknown; afterSnapshot: unknown; reason: string; correlationId: string; createdAt: string }
export interface CreateGrant { userId: string; roleCode: RoleCode; moduleCode: GrantModuleCode; effectiveFrom: string; effectiveTo?: string | null; deniedPermissionCodes?: string[] | null; reason: string }
