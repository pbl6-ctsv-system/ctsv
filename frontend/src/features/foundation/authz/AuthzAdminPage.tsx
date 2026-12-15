import { USERS_PATH } from '../../../shared/authz/adminPaths.mjs';
import { useCallback, useEffect, useId, useMemo, useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  EditorialTabs,
  SplitWorkspace,
  type EditorialTabItem,
} from '../../../shared/ui/kit';
import { AuditTab } from './AuditTab';
import { listPermissions, listRoles } from './authzAdminApi';
import { authzAdminTabUrl, parseAuthzAdminUrl, type GrantView } from './authzAdminModel';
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
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
}

export function AuthzAdminPage({
  client,
  canManageUsers,
  currentUrl,
  onNavigate,
}: AuthzAdminPageProps) {
  const baseId = useId();
  const parsedQuery = useMemo(() => parseAuthzAdminUrl(currentUrl), [currentUrl]);
  const [activeTab, setActiveTab] = useState<AuthzAdminTabId>(parsedQuery.tab);
  const [visitedTabs, setVisitedTabs] = useState<Record<AuthzAdminTabId, boolean>>(() => ({
    grants: parsedQuery.tab === 'grants',
    templates: parsedQuery.tab === 'templates',
    switches: parsedQuery.tab === 'switches',
    audit: parsedQuery.tab === 'audit',
  }));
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
  const [auditTarget, setAuditTarget] = useState({ grantId: '', visit: 0 });
  const [grantLink, setGrantLink] = useState<{ grantId: string } | null>(null);
  const [auditVersion, setAuditVersion] = useState(0);
  const [templateCatalogVersion, setTemplateCatalogVersion] = useState(0);
  const [grantDetailVersion, setGrantDetailVersion] = useState(0);

  const [grantCatalogRequested, setGrantCatalogRequested] = useState(false);
  const requestGrantCatalog = useCallback(() => setGrantCatalogRequested(true), []);
  const catalogNeeded = grantCatalogRequested || visitedTabs.templates || visitedTabs.switches;

  useEffect(() => {
    setActiveTab(parsedQuery.tab);
    setVisitedTabs((prev) => (prev[parsedQuery.tab] ? prev : { ...prev, [parsedQuery.tab]: true }));
  }, [parsedQuery.tab]);

  useEffect(() => {
    if (!catalogNeeded) {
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
  }, [client, catalogNeeded, rolesTick]);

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
    setRolesTick((t) => t + 1);
  }, []);

  const refreshPermissions = useCallback(() => {
    setPermsTick((t) => t + 1);
  }, []);

  const refreshAll = useCallback(() => {
    setRolesTick((t) => t + 1);
    setPermsTick((t) => t + 1);
  }, []);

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

  const selectTab = useCallback(
    (nextTab: AuthzAdminTabId) => {
      if (nextTab === activeTab) {
        return;
      }
      setActiveTab(nextTab);
      setVisitedTabs((prev) => (prev[nextTab] ? prev : { ...prev, [nextTab]: true }));
      setHeaderActions(null);
      setInspectorNode(null);
      onNavigate(authzAdminTabUrl(nextTab, parsedQuery.targetUserId, {
        view: parsedQuery.view,
        returnTo: parsedQuery.returnTo,
      }), true);
    },
    [activeTab, onNavigate, parsedQuery.targetUserId, parsedQuery.view, parsedQuery.returnTo],
  );

  const showGrantHistory = useCallback((grantId: string) => {
    setAuditTarget((prev) => ({ grantId, visit: prev.visit + 1 }));
    selectTab('audit');
  }, [selectTab]);

  const showCurrentGrant = useCallback((grantId: string) => {
    setGrantLink({ grantId });
    selectTab('grants');
  }, [selectTab]);
  const consumeGrantLink = useCallback(() => setGrantLink(null), []);

  const openUsers = useCallback(() => onNavigate(USERS_PATH), [onNavigate]);
  const clearGrantTarget = useCallback(() => {
    setGrantLink(null);
    onNavigate(authzAdminTabUrl('grants', undefined, { view: parsedQuery.view, returnTo: parsedQuery.returnTo }));
  }, [onNavigate, parsedQuery.view, parsedQuery.returnTo]);
  const switchGrantView = useCallback((view: GrantView) => {
    setGrantLink(null);
    onNavigate(authzAdminTabUrl('grants', parsedQuery.targetUserId, { view, returnTo: parsedQuery.returnTo }));
  }, [onNavigate, parsedQuery.targetUserId, parsedQuery.returnTo]);

  return (
    <SplitWorkspace wide inspector={inspectorNode} inspectorOpen={Boolean(inspectorNode)}>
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

      {visitedTabs.grants && (
        <div
          id={`${baseId}-panel-grants`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-grants`}
          hidden={activeTab !== 'grants'}
          className={edStyles.tabPanel}
        >
          <GrantsTab
            key={parsedQuery.targetUserId}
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

      {visitedTabs.templates && (
        <div
          id={`${baseId}-panel-templates`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-templates`}
          hidden={activeTab !== 'templates'}
          className={edStyles.tabPanel}
        >
          <TemplatesTab
            client={client}
            catalog={sharedCatalog}
            isActive={activeTab === 'templates'}
            catalogMutationVersion={templateCatalogVersion}
            onAuditMutated={notifyTemplateMutated}
          />
        </div>
      )}

      {visitedTabs.switches && (
        <div
          id={`${baseId}-panel-switches`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-switches`}
          hidden={activeTab !== 'switches'}
          className={edStyles.tabPanel}
        >
          <KillSwitchTab
            client={client}
            catalog={sharedCatalog}
            isActive={activeTab === 'switches'}
            onHeaderActionsChange={setHeaderActions}
            onCatalogMutated={notifyCatalogMutated}
          />
        </div>
      )}

      {visitedTabs.audit && (
        <div
          id={`${baseId}-panel-audit`}
          role="tabpanel"
          aria-labelledby={`${baseId}-tab-audit`}
          hidden={activeTab !== 'audit'}
          className={edStyles.tabPanel}
        >
          <AuditTab
            key={auditTarget.visit}
            canManageUsers={canManageUsers}
            initialGrantId={auditTarget.grantId}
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
