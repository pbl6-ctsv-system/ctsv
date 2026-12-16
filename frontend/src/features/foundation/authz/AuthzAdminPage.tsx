import { USERS_PATH } from '../../../shared/authz/adminPaths.mjs';
import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  EditorialTabs,
  SplitWorkspace,
  type EditorialTabItem,
} from '../../../shared/ui/kit';
import { AuditTab } from './AuditTab';
import { invalidateCatalog, listPermissions, listRoles } from './authzAdminApi';
import type { GrantView } from './authzAdminModel';
import { useAdminLocations } from './adminLocation';
import type {
  AuthzAdminTabId,
  PermissionSummaryResponse,
  RoleSummaryResponse,
  SharedAuthzCatalog,
} from './authzAdminTypes';
import { GrantsTab } from './GrantsTab';
import { KillSwitchTab } from './KillSwitchTab';
import { TemplatesTab } from './TemplatesTab';
import edStyles from './AuthzAdminEditorial.module.css';

const ADMIN_TABS: readonly EditorialTabItem<AuthzAdminTabId>[] = [
  { id: 'grants', label: '1. Cấp quyền & Ngoại lệ' },
  { id: 'templates', label: '2. Ma trận quyền vai trò' },
  { id: 'switches', label: '3. Tắt / Bật khẩn cấp' },
  { id: 'audit', label: '4. Nhật ký phân quyền' },
];

export interface AuthzAdminPageProps {
  client: AuthClient;
  canManageUsers: boolean;
  authzRevision: string;
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
}

export function AuthzAdminPage({
  client,
  canManageUsers,
  authzRevision,
  currentUrl,
  onNavigate,
}: AuthzAdminPageProps) {
  const baseId = useId();
  const { parsed: parsedQuery, openTab, locations } = useAdminLocations(currentUrl, onNavigate);
  const activeTab = parsedQuery.tab;
  const grantsLocation = parsedQuery.view === 'grants' ? locations.grants : locations.people;
  const [headerActions, setHeaderActions] = useState<ReactNode>(null);
  const [inspectorNode, setInspectorNode] = useState<ReactNode>(null);

  // Shared catalog (roles + permissions) fetched independently ONCE when any catalog-consuming tab opens
  const [roles, setRoles] = useState<RoleSummaryResponse[]>([]);
  const [rolesLoading, setRolesLoading] = useState(true);
  const [rolesError, setRolesError] = useState<unknown>(null);
  const [rolesTick, setRolesTick] = useState(0);

  const [permissions, setPermissions] = useState<PermissionSummaryResponse[]>([]);
  const [permsLoading, setPermsLoading] = useState(true);
  const [permsError, setPermsError] = useState<unknown>(null);
  const [permsTick, setPermsTick] = useState(0);

  // Cross-tab freshness versions: incremented ONLY after mutations so read-only tab switching stays 0-call
  const [grantLink, setGrantLink] = useState<{ grantId: string } | null>(null);
  const [auditVersion, setAuditVersion] = useState(0);
  const [templateCatalogVersion, setTemplateCatalogVersion] = useState(0);
  const [grantDetailVersion, setGrantDetailVersion] = useState(0);

  const [grantCatalogRequested, setGrantCatalogRequested] = useState(false);
  const requestGrantCatalog = useCallback(() => setGrantCatalogRequested(true), []);
  const catalogNeeded = grantCatalogRequested || Boolean(locations.templates || locations.switches);
  const roleFiltersNeeded = Boolean((locations.people || locations.grants) && !parsedQuery.targetUserId);
  const rolesNeeded = catalogNeeded || roleFiltersNeeded;
  const catalogVersion = authzRevision.split('-')[0];
  const lastCatalog = useRef(catalogVersion);

  useLayoutEffect(() => {
    if (catalogVersion === lastCatalog.current) return;
    lastCatalog.current = catalogVersion;
    invalidateCatalog(client);
    setRolesLoading(true);
    setPermsLoading(true);
    setRolesTick((v) => v + 1);
    setPermsTick((v) => v + 1);
    setTemplateCatalogVersion((v) => v + 1);
    setGrantDetailVersion((v) => v + 1);
    setAuditVersion((v) => v + 1);
  }, [catalogVersion, client]);

  useEffect(() => {
    if (!rolesNeeded) {
      return;
    }
    const controller = new AbortController();
    setRolesLoading(true);
    setRolesError(null);
    queueMicrotask(() => {
      if (controller.signal.aborted) return;
      void listRoles(client, controller.signal)
        .then((res) => {
          if (!controller.signal.aborted) {
            setRoles(res);
          }
        })
        .catch((err) => {
          if (!controller.signal.aborted) {
            if (err?.status === 401 || err?.status === 403) setRoles([]);
            setRolesError(err);
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) {
            setRolesLoading(false);
          }
        });
    });
    return () => controller.abort();
  }, [client, rolesNeeded, rolesTick]);

  useEffect(() => {
    if (!catalogNeeded) {
      return;
    }
    const controller = new AbortController();
    setPermsLoading(true);
    setPermsError(null);
    queueMicrotask(() => {
      if (controller.signal.aborted) return;
      void listPermissions(client, {}, controller.signal)
        .then((res) => {
          if (!controller.signal.aborted) {
            setPermissions(res);
          }
        })
        .catch((err) => {
          if (!controller.signal.aborted) {
            if (err?.status === 401 || err?.status === 403) setPermissions([]);
            setPermsError(err);
          }
        })
        .finally(() => {
          if (!controller.signal.aborted) {
            setPermsLoading(false);
          }
        });
    });
    return () => controller.abort();
  }, [client, catalogNeeded, permsTick]);

  const refreshRoles = useCallback(() => {
    invalidateCatalog(client);
    setRolesLoading(true);
    setRolesTick((t) => t + 1);
  }, [client]);

  const refreshPermissions = useCallback(() => {
    invalidateCatalog(client);
    setPermsLoading(true);
    setPermsTick((t) => t + 1);
  }, [client]);

  const refreshAll = useCallback(() => {
    invalidateCatalog(client);
    setRolesLoading(true);
    setPermsLoading(true);
    setRolesTick((t) => t + 1);
    setPermsTick((t) => t + 1);
  }, [client]);

  const patchRole = useCallback((updated: RoleSummaryResponse) => {
    setRoles((prev) => prev.map((r) => (r.roleCode === updated.roleCode ? updated : r)));
  }, []);

  const patchPermission = useCallback((updated: PermissionSummaryResponse) => {
    setPermissions((prev) =>
      prev.map((p) => (p.permissionCode === updated.permissionCode ? updated : p)),
    );
  }, []);

  const sharedCatalog = useMemo<SharedAuthzCatalog>(
    () => ({
      roles,
      rolesLoading,
      rolesError,
      permissions,
      permsLoading,
      permsError,
      refreshRoles,
      refreshPermissions,
      refreshAll,
      patchRole,
      patchPermission,
    }),
    [
      roles,
      rolesLoading,
      rolesError,
      permissions,
      permsLoading,
      permsError,
      refreshRoles,
      refreshPermissions,
      refreshAll,
      patchRole,
      patchPermission,
    ],
  );

  const notifyGrantMutated = useCallback(() => {
    setAuditVersion((v) => v + 1);
    setGrantDetailVersion((v) => v + 1);
  }, []);

  const notifyTemplateMutated = useCallback(() => {
    setAuditVersion((v) => v + 1);
    setGrantDetailVersion((v) => v + 1);
  }, []);

  const notifyCatalogMutated = useCallback(() => {
    setTemplateCatalogVersion((v) => v + 1);
    setGrantDetailVersion((v) => v + 1);
    setAuditVersion((v) => v + 1);
  }, []);

  const selectTab = useCallback((next: AuthzAdminTabId) => {
    if (next !== activeTab) openTab(next);
  }, [activeTab, openTab]);

  const showGrantHistory = useCallback((grantId: string) => {
    openTab('audit', undefined, {
      targetType: 'GRANT', targetId: grantId, auditId: null, action: null, keyword: null,
      actorUserId: null, page: null, from: null, to: null, range: null,
    });
  }, [openTab]);

  const showCurrentGrant = useCallback((grantId: string) => {
    setGrantLink({ grantId });
    selectTab('grants');
  }, [selectTab]);
  const consumeGrantLink = useCallback(() => setGrantLink(null), []);
  const openUsers = useCallback(() => onNavigate(USERS_PATH), [onNavigate]);
  const clearGrantTarget = useCallback(() => {
    setGrantLink(null);
    grantsLocation?.update({ userId: null, person: null, grantId: null, userPage: null, userStatus: null, userSize: null }, true);
  }, [grantsLocation]);
  const switchGrantView = useCallback((view: GrantView) => {
    setGrantLink(null);
    openTab('grants', view);
  }, [openTab]);

  return (
    <SplitWorkspace wide={activeTab === 'templates'} inspector={inspectorNode} inspectorOpen={Boolean(inspectorNode)}>
      <header className={edStyles.pageHeader}>
        <div className={edStyles.pageTitleRow}>
          <h1 className={edStyles.pageTitle}>Phân quyền CTSV</h1>
        </div>
        {headerActions && <div className={edStyles.headerActions}>{headerActions}</div>}
      </header>

      <EditorialTabs
        baseId={baseId}
        ariaLabel="Bốn chức năng quản trị phân quyền 3 cấp"
        tabs={ADMIN_TABS}
        activeTab={activeTab}
        onSelect={selectTab}
      />

      {grantsLocation && (
        <div
          id={`${baseId}-panel-grants`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-grants`}
          hidden={activeTab !== 'grants'}
          className={edStyles.tabPanel}
        >
          <GrantsTab
            location={grantsLocation}
            peopleLocation={locations.people}
            directoryLocation={locations.grants}
            client={client}
            catalog={sharedCatalog}
            onRequestCatalog={requestGrantCatalog}
            isActive={activeTab === 'grants'}
            view={parsedQuery.view ?? 'people'}
            onViewChange={switchGrantView}
            linkedUserId={parsedQuery.targetUserId}
            returnToAccount={canManageUsers ? parsedQuery.returnTo : undefined}
            onNavigate={onNavigate}
            onClearLinkedUser={clearGrantTarget}
            grantDetailVersion={grantDetailVersion}
            grantLink={grantLink}
            onGrantLinkApplied={consumeGrantLink}
            onShowHistory={showGrantHistory}
            onOpenUsers={canManageUsers ? openUsers : undefined}
            onHeaderActionsChange={setHeaderActions}
            onInspectorChange={setInspectorNode}
            onGrantMutated={notifyGrantMutated}
          />
        </div>
      )}

      {locations.templates && (
        <div
          id={`${baseId}-panel-templates`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-templates`}
          hidden={activeTab !== 'templates'}
          className={edStyles.tabPanel}
        >
          <TemplatesTab
            location={locations.templates}
            client={client}
            catalog={sharedCatalog}
            isActive={activeTab === 'templates'}
            catalogMutationVersion={templateCatalogVersion}
            onAuditMutated={notifyTemplateMutated}
          />
        </div>
      )}

      {locations.switches && (
        <div
          id={`${baseId}-panel-switches`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-switches`}
          hidden={activeTab !== 'switches'}
          className={edStyles.tabPanel}
        >
          <KillSwitchTab
            location={locations.switches}
            client={client}
            catalog={sharedCatalog}
            isActive={activeTab === 'switches'}
            onHeaderActionsChange={setHeaderActions}
            onCatalogMutated={notifyCatalogMutated}
          />
        </div>
      )}

      {locations.audit && (
        <div
          id={`${baseId}-panel-audit`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-audit`}
          hidden={activeTab !== 'audit'}
          className={edStyles.tabPanel}
        >
          <AuditTab
            location={locations.audit}
            onNavigate={onNavigate}
            canManageUsers={canManageUsers}
            onShowGrant={showCurrentGrant}
            client={client}
            isActive={activeTab === 'audit'}
            auditVersion={auditVersion}
            onHeaderActionsChange={setHeaderActions}
            onInspectorChange={setInspectorNode}
          />
        </div>
      )}
    </SplitWorkspace>
  );
}
