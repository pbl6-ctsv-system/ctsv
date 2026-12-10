import { useCallback, useEffect, useId, useMemo, useState, type ReactNode } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import {
  EditorialTabs,
  SplitWorkspace,
  type EditorialTabItem,
} from '../../../shared/ui/kit';
import { AuditTab } from './AuditTab';
import { parseAuthzAdminUrl } from './authzAdminModel';
import type { AuthzAdminTabId } from './authzAdminTypes';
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
  canManageAuth: boolean;
  currentUrl: string;
  onNavigate: (href: string, replace?: boolean) => void;
}

export function AuthzAdminPage({
  client,
  canManageAuth,
  currentUrl,
  onNavigate,
}: AuthzAdminPageProps) {
  const baseId = useId();
  const parsedQuery = useMemo(() => parseAuthzAdminUrl(currentUrl), [currentUrl]);
  const [activeTab, setActiveTab] = useState<AuthzAdminTabId>(parsedQuery.tab);
  const [pendingActivateAccountId, setPendingActivateAccountId] = useState<string>(
    parsedQuery.activateAccountId,
  );
  const [headerActions, setHeaderActions] = useState<ReactNode>(null);
  const [inspectorNode, setInspectorNode] = useState<ReactNode>(null);

  useEffect(() => {
    setActiveTab(parsedQuery.tab);
    setPendingActivateAccountId(parsedQuery.activateAccountId);
  }, [parsedQuery.tab, parsedQuery.activateAccountId]);

  const selectTab = useCallback(
    (nextTab: AuthzAdminTabId) => {
      setActiveTab(nextTab);
      setHeaderActions(null);
      setInspectorNode(null);
      onNavigate(`/quan-tri/phan-quyen?tab=${nextTab}`, true);
    },
    [onNavigate],
  );

  const handleConsumeActivateAccountId = useCallback(() => {
    setPendingActivateAccountId('');
    if (parsedQuery.activateAccountId) {
      onNavigate('/quan-tri/phan-quyen?tab=grants', true);
    }
  }, [parsedQuery.activateAccountId, onNavigate]);

  const handleNavigateAuthAccounts = useCallback(() => {
    onNavigate('/quan-tri/tai-khoan');
  }, [onNavigate]);

  const panelId = `${baseId}-panel-${activeTab}`;
  const tabId = `${baseId}-tab-${activeTab}`;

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

      <div id={panelId} role="tabpanel" aria-labelledby={tabId} className={edStyles.tabPanel}>
        {activeTab === 'grants' && (
          <GrantsTab
            client={client}
            canManageAuth={canManageAuth}
            initialActivateAccountId={pendingActivateAccountId}
            onConsumeActivateAccountId={handleConsumeActivateAccountId}
            onNavigateAuthAccounts={canManageAuth ? handleNavigateAuthAccounts : undefined}
            onHeaderActionsChange={setHeaderActions}
            onInspectorChange={setInspectorNode}
          />
        )}
        {activeTab === 'templates' && <TemplatesTab client={client} />}
        {activeTab === 'switches' && (
          <KillSwitchTab client={client} onHeaderActionsChange={setHeaderActions} />
        )}
        {activeTab === 'audit' && (
          <AuditTab
            client={client}
            onHeaderActionsChange={setHeaderActions}
            onInspectorChange={setInspectorNode}
          />
        )}
      </div>
    </SplitWorkspace>
  );
}
