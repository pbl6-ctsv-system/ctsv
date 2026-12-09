import { useEffect, useId, useMemo, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import workspace from '../../../shared/ui/WorkspacePage.module.css';
import { AuditTab } from './AuditTab';
import { parseAuthzAdminUrl } from './authzAdminModel';
import type { AuthzAdminTabId } from './authzAdminTypes';
import { GrantsTab } from './GrantsTab';
import { KillSwitchTab } from './KillSwitchTab';
import { TemplatesTab } from './TemplatesTab';
import styles from './AuthzAdmin.module.css';

interface TabDescriptor {
  readonly id: AuthzAdminTabId;
  readonly label: string;
}

const ADMIN_TABS: readonly TabDescriptor[] = [
  { id: 'grants', label: '1. Cấp quyền & Bỏ tích (DENY)' },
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
  const tabRefs = useRef<Record<AuthzAdminTabId, HTMLButtonElement | null>>({
    grants: null,
    templates: null,
    switches: null,
    audit: null,
  });

  useEffect(() => {
    setActiveTab(parsedQuery.tab);
    setPendingActivateAccountId(parsedQuery.activateAccountId);
  }, [parsedQuery.tab, parsedQuery.activateAccountId]);

  function selectTab(nextTab: AuthzAdminTabId, moveFocus = false) {
    setActiveTab(nextTab);
    onNavigate(`/quan-tri/phan-quyen?tab=${nextTab}`, true);
    if (moveFocus) {
      tabRefs.current[nextTab]?.focus();
    }
  }

  function handleTabKeyDown(event: React.KeyboardEvent<HTMLButtonElement>, index: number) {
    let nextIndex: number | null = null;
    if (event.key === 'ArrowRight') {
      nextIndex = (index + 1) % ADMIN_TABS.length;
    } else if (event.key === 'ArrowLeft') {
      nextIndex = (index - 1 + ADMIN_TABS.length) % ADMIN_TABS.length;
    } else if (event.key === 'Home') {
      nextIndex = 0;
    } else if (event.key === 'End') {
      nextIndex = ADMIN_TABS.length - 1;
    }
    if (nextIndex !== null) {
      event.preventDefault();
      selectTab(ADMIN_TABS[nextIndex].id, true);
    }
  }

  function handleConsumeActivateAccountId() {
    setPendingActivateAccountId('');
    if (parsedQuery.activateAccountId) {
      onNavigate('/quan-tri/phan-quyen?tab=grants', true);
    }
  }

  return (
    <div className={workspace.page}>
      <header className={workspace.heading}>
        <div>
          <p className={workspace.eyebrow}>QUẢN TRỊ NỀN TẢNG CTSV</p>
          <h1>Quản trị phân quyền 3 cấp</h1>
          <p className={workspace.summary}>
            Cấp quyền trực tiếp toàn trường, điều chỉnh ngoại lệ bỏ tích (DENY), cấu hình mẫu quyền
            8 vai trò, tắt khẩn cấp, tra cứu nhật ký và kích hoạt danh tính L1A.
          </p>
        </div>
        <span className={`${workspace.badge} ${workspace.badgeSuccess}`}>
          <Icon name="shield" size={14} /> admin_ctsv
        </span>
      </header>

      <div
        className={styles.tabList}
        role="tablist"
        aria-label="Bốn chức năng quản trị phân quyền 3 cấp"
      >
        {ADMIN_TABS.map((tab, index) => {
          const isSelected = activeTab === tab.id;
          return (
            <button
              key={tab.id}
              ref={(el) => {
                tabRefs.current[tab.id] = el;
              }}
              id={`${baseId}-tab-${tab.id}`}
              type="button"
              role="tab"
              aria-selected={isSelected}
              aria-controls={isSelected ? `${baseId}-panel-${tab.id}` : undefined}
              tabIndex={isSelected ? 0 : -1}
              className={`${styles.tabBtn} ${isSelected ? styles.tabBtnActive : ''}`}
              onClick={() => selectTab(tab.id)}
              onKeyDown={(e) => handleTabKeyDown(e, index)}
            >
              {tab.label}
            </button>
          );
        })}
      </div>

      <div
        id={`${baseId}-panel-${activeTab}`}
        role="tabpanel"
        aria-labelledby={`${baseId}-tab-${activeTab}`}
      >
        {activeTab === 'grants' && (
          <GrantsTab
            client={client}
            canManageAuth={canManageAuth}
            initialActivateAccountId={pendingActivateAccountId}
            onConsumeActivateAccountId={handleConsumeActivateAccountId}
            onNavigateAuthAccounts={
              canManageAuth ? () => onNavigate('/quan-tri/tai-khoan') : undefined
            }
          />
        )}
        {activeTab === 'templates' && <TemplatesTab client={client} />}
        {activeTab === 'switches' && <KillSwitchTab client={client} />}
        {activeTab === 'audit' && <AuditTab client={client} />}
      </div>
    </div>
  );
}
