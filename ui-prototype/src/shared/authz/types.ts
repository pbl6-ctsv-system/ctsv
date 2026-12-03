export type ModuleCode = 'MGHP' | 'HOC_BONG' | 'SHCN' | 'DRL';
export type DynamicScope = 'CA_NHAN' | 'LOP' | 'DON_VI';
export type AreaMode = 'ACTIVE' | 'HISTORY_ONLY';
export interface AreaAccess {
  mode: AreaMode;
  roleAccess: { roleCode: string; mode: AreaMode }[];
  navPermissions: string[];
}
export interface Capabilities {
  authzRevision: string;
  identity: { userId: string; studentId: string | null; staffId: string | null };
  authFunctions: string[];
  platformPermissions: string[];
  managementPermissions: Partial<Record<ModuleCode, string[]>>;
  contextualAreas: Partial<Record<ModuleCode, Partial<Record<DynamicScope, AreaAccess>>>>;
  degradedModules?: ModuleCode[];
}
export type AuthzStatus = 'unauthenticated' | 'bootstrapping' | 'ready' | 'access_denied' | 'error';
export interface AuthzState { status: AuthzStatus; snapshot: Capabilities | null; refreshing: boolean; message: string }
