import type { ComponentType } from 'react';
import type { AuthClient } from '../types/api';

export type SubsystemCode = 'DRL' | 'MGHP' | 'HOC_BONG' | 'SHCN';

export type DynamicScope = 'CA_NHAN' | 'LOP' | 'DON_VI';

export type AccessMode = 'ACTIVE' | 'HISTORY_ONLY';

export interface AuthzIdentity {
  userId: string;
  studentId: string | null;
  staffId: string | null;
  fullName?: string | null;
}

export interface RoleAccessEntry {
  roleCode: string;
  mode: AccessMode;
}

export interface AreaAccessView {
  mode: AccessMode;
  roleAccess: readonly RoleAccessEntry[];
  navPermissions: readonly string[];
}

export interface AuthzBootstrapSnapshot {
  readonly authzRevision: string;
  readonly identity: Readonly<AuthzIdentity>;
  readonly authFunctions: readonly string[];
  readonly platformPermissions: readonly string[];
  readonly managementPermissions: Readonly<Partial<Record<SubsystemCode, readonly string[]>>>;
  readonly contextualAreas: Readonly<
    Partial<Record<SubsystemCode, Readonly<Partial<Record<DynamicScope, Readonly<AreaAccessView>>>>>>
  >;
  readonly degradedModules: readonly SubsystemCode[];
}

export type AuthzStoreStatus = 'unauthenticated' | 'bootstrapping' | 'ready' | 'access_denied' | 'error';

export interface AuthzStoreState {
  readonly status: AuthzStoreStatus;
  readonly snapshot: AuthzBootstrapSnapshot | null;
  readonly errorCode: string | null;
  readonly refreshErrorCode: string | null;
}

export interface AuthSelfFunction {
  code: string;
  active: boolean;
}

export interface AuthSelfProfile {
  accountId: string;
  username: string;
  displayName?: string | null;
  functions: readonly AuthSelfFunction[];
}

export interface ProblemDetailFieldError {
  field: string;
  message: string;
  code: string;
  scope?: string;
  ballotId?: string;
  groupId?: string;
  criterionId?: string;
  column?: string;
}

export interface ManagementSubMenuSpec {
  /** Optional visual subgroup; route matching and capability checks stay on this same flat entry. */
  readonly navigationGroup?: { readonly id: string; readonly label: string };
  /** Hide the menu entry while preserving permission checks on direct links. */
  readonly hideFromNavigation?: boolean;
  readonly id: string;
  readonly slug: string;
  readonly label: string;
  readonly description: string;
  readonly requiredPermissions: readonly string[];
}

export interface SubsystemModuleDescriptor {
  readonly code: SubsystemCode;
  readonly slug: string;
  readonly label: string;
  readonly description: string;
  /** Optional opt-in (`true`) to also show a root menu shortcut inside the subsystem dropdown; direct-route guards are unchanged. */
  readonly showManagementRoot?: boolean;
  readonly managementSubMenus: readonly ManagementSubMenuSpec[];
  /** Optional allowlist for navigation entries. It does not change direct-route authorization. */
  readonly releasedNavigation?: {
    readonly dynamicScopes: readonly DynamicScope[];
    readonly managementSubMenuIds: readonly string[];
  };
}

export interface SubsystemAreaPageProps {
  /** The existing tab client; optional so earlier module plug-ins remain compatible. */
  readonly client?: AuthClient;
  readonly scope: DynamicScope | 'QUAN_LY';
  readonly area: AreaAccessView | null;
  readonly managementPermissions: readonly string[];
  readonly managementSubMenus: readonly ManagementSubMenuSpec[];
  readonly activeSubMenu: ManagementSubMenuSpec | null;
  readonly subPath: string;
  readonly currentUrl: string;
  readonly degraded: boolean;
  readonly onNavigate: (href: string, replace?: boolean) => void;
  readonly onRetryDegraded: () => void;
}

export interface SubsystemModulePlugin extends SubsystemModuleDescriptor {
  readonly AreaPage: ComponentType<SubsystemAreaPageProps>;
}
