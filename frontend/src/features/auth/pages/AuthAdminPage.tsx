import { useId, useLayoutEffect, useRef } from 'react';
import { AUTH_ACCOUNTS_PATH, AUTH_CATALOG_PATH } from '../../../shared/authz/adminPaths.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { EditorialTabs } from '../../../shared/ui/kit';
import { AuthAccountsView } from './AuthAccountsView';
import { AuthRbacCatalogView } from './AuthRbacCatalogView';
import styles from './AuthAdminPage.module.css';

export { AuthRbacCatalogView };

function navigateStandalone(href: string, replace?: boolean) {
  if (replace) window.location.replace(href);
  else window.location.assign(href);
}

export function AuthAdminPage({
  client, view = 'auth', currentUrl = window.location.href, onNavigate = navigateStandalone,
  canSwitchView = false, onActivateCtsv,
}: {
  client: AuthClient;
  view?: string;
  currentUrl?: string;
  onNavigate?: (href: string, replace?: boolean) => void;
  canSwitchView?: boolean;
  onActivateCtsv?: (accountId: string) => void;
}) {
  const active = view === 'rbac' ? 'rbac' : 'auth';
  const id = useId();
  const last = useRef<Partial<Record<'auth' | 'rbac', string>>>({});
  useLayoutEffect(() => { last.current[active] = currentUrl; }, [active, currentUrl]);
  const accounts = active === 'auth' ? currentUrl : last.current.auth;
  const catalog = active === 'rbac' ? currentUrl : last.current.rbac;
  return (
    <>
      {canSwitchView && (
        <div className={styles.viewTabs}>
          <EditorialTabs<'auth' | 'rbac'> baseId={id} ariaLabel="Quản trị đăng nhập"
            tabs={[{ id: 'auth', label: 'Tài khoản' }, { id: 'rbac', label: 'Vai trò đăng nhập' }]}
            activeTab={active} onSelect={(next) => {
              if (next !== active) onNavigate(last.current[next] ?? (next === 'auth' ? AUTH_ACCOUNTS_PATH : AUTH_CATALOG_PATH));
            }} />
        </div>
      )}
      {accounts && (active === 'auth' || canSwitchView) && (
        <div className={styles.viewPane} hidden={active !== 'auth'} id={id + '-panel-auth'}
          role={canSwitchView ? 'tabpanel' : undefined} aria-labelledby={canSwitchView ? id + '-tab-auth' : undefined}>
          <AuthAccountsView client={client} isActive={active === 'auth'} currentUrl={accounts}
            canReadRoles={canSwitchView} onNavigate={onNavigate} onActivateCtsv={onActivateCtsv} />
        </div>
      )}
      {catalog && (active === 'rbac' || canSwitchView) && (
        <div className={styles.viewPane} hidden={active !== 'rbac'} id={id + '-panel-rbac'}
          role={canSwitchView ? 'tabpanel' : undefined} aria-labelledby={canSwitchView ? id + '-tab-rbac' : undefined}>
          <AuthRbacCatalogView client={client} currentUrl={catalog} isActive={active === 'rbac'} onNavigate={onNavigate}
            onViewAccounts={canSwitchView ? (roleId) =>
              onNavigate(AUTH_ACCOUNTS_PATH + '?roleId=' + encodeURIComponent(roleId)) : undefined} />
        </div>
      )}
    </>
  );
}
