import { useEffect, useId, useRef, type ReactNode } from 'react';
import { EditorialTabs, SideInspector, StatePanel, StatusTag, kitStyles } from '../../../shared/ui/kit';
import { Icon } from '../../../shared/ui/Icon';
import { displayIdentityName, formatViDateTime, moduleShortLabel, permissionDisplayLabel, sortModuleCodes } from './authzAdminModel';
import type { GrantStatus, GrantSummaryResponse, UserEffectivePermissionsResponse } from './authzAdminTypes';
import type { useUserInspection } from './useUserInspection';
import styles from './UserInspector.module.css';

const grantStatuses = [
  { id: 'ACTIVE', label: 'Đang hiệu lực' },
  { id: 'SCHEDULED', label: 'Sắp tới' },
  { id: 'ENDED', label: 'Đã kết thúc' },
] as const;

const emptyGrantMessages: Record<GrantStatus, string> = {
  ACTIVE: 'Chưa có lượt cấp trực tiếp đang hiệu lực',
  SCHEDULED: 'Chưa có lượt cấp sắp tới',
  ENDED: 'Chưa có lượt cấp đã kết thúc',
};

function GrantRow({ grant, onGrant }: {
  grant: GrantSummaryResponse;
  onGrant: (grant: GrantSummaryResponse) => void;
}) {
  const module = moduleShortLabel(grant.moduleCode);
  const ended = grant.grantStatus === 'ENDED';
  const cancelled = ended && grant.effectiveFrom === grant.effectiveTo;
  const statusLabel = cancelled ? 'Đã hủy lịch' : ended ? 'Đã kết thúc' : undefined;
  const time = ended && !cancelled ? grant.effectiveTo : grant.effectiveFrom;
  const date = formatViDateTime(time);
  const timing = cancelled ? 'Dự kiến bắt đầu ' + date : ended ? date : 'Bắt đầu ' + date;

  return (
    <li>
      <button className={styles.grantTrigger} type="button" data-grant-id={grant.grantId}
        aria-label={[grant.roleName, module, statusLabel, timing, 'Xem lượt cấp'].filter(Boolean).join(' · ')}
        onClick={() => onGrant(grant)}>
        <span className={styles.grantScope}>
          <span className={styles.grantDate}>
            <time dateTime={time ?? undefined}>{timing}</time>
            {statusLabel && <span className={styles.endedStatus}>{statusLabel}</span>}
          </span>
          <strong>{grant.roleName}</strong>
          <span className={styles.hint}>{module}</span>
        </span>
        <span className={styles.grantAction} aria-hidden="true"><Icon name="chevron" size={15} /></span>
      </button>
    </li>
  );
}

function ActiveGrants({ items, onGrant }: {
  items: readonly GrantSummaryResponse[];
  onGrant: (grant: GrantSummaryResponse) => void;
}) {
  const headingId = useId();
  const roles = new Map<string, { name: string; grants: GrantSummaryResponse[] }>();
  for (const grant of items) {
    const role = roles.get(grant.roleCode);
    if (role) role.grants.push(grant);
    else roles.set(grant.roleCode, { name: grant.roleName, grants: [grant] });
  }

  return Array.from(roles, ([code, role]) => (
    <section className={styles.roleGroup} key={code} aria-labelledby={`${headingId}-${code}`}>
      <h3 id={`${headingId}-${code}`}>{role.name}</h3>
      <ul className={styles.grantList}>
        {role.grants.map((grant) => {
          const module = moduleShortLabel(grant.moduleCode);
          const timing = grant.effectiveTo ? 'Hạn đến ' + formatViDateTime(grant.effectiveTo) : 'Không thời hạn';
          return (
            <li key={grant.grantId}>
              <button className={styles.grantTrigger} type="button" data-grant-id={grant.grantId}
                aria-label={`${role.name} · ${module} · ${timing} · Xem quyền`}
                onClick={() => onGrant(grant)}>
                <span className={styles.grantScope}>
                  <span className={styles.moduleName}>{module}</span>
                  <span className={styles.hint}>{timing}</span>
                </span>
                <span className={styles.grantAction} aria-hidden="true">
                  Xem quyền <Icon name="chevron" size={14} />
                </span>
              </button>
            </li>
          );
        })}
      </ul>
    </section>
  ));
}

function EffectivePermissionSummary({ data, open, onToggle }: {
  data: UserEffectivePermissionsResponse;
  open: boolean;
  onToggle: (open: boolean) => void;
}) {
  const permissions = { ...data.managementPermissions };
  if (data.platformPermissions.length) permissions.CTSV = data.platformPermissions;
  const modules = sortModuleCodes(Object.keys(permissions));
  if (!modules.length) return null;

  return (
    <details className={styles.permissionSummary} open={open}
      onToggle={(event) => onToggle(event.currentTarget.open)}>
      <summary className={styles.summaryTrigger}>
        Quyền hiệu lực theo phân hệ <Icon name="chevron" size={14} />
      </summary>
      <div className={styles.summaryBody}>
        {modules.map((code) => (
          <div key={code}>
            <h3>{moduleShortLabel(code)} <span>{permissions[code].length} quyền</span></h3>
            <ul className={styles.permissions}>
              {permissions[code].map((permission) => <li key={permission}>{permissionDisplayLabel(permission)}</li>)}
            </ul>
          </div>
        ))}
        <p className={styles.hint}>Quyền theo phân công được kiểm tra tại từng phân hệ.</p>
      </div>
    </details>
  );
}

export function UserInspector({
  userId, inspection, summaryOpen, onSummaryToggle, onPage, onStatusChange, onClose, onGrant, onCreate, restoreGrantFocus,
  canCreate = true, returnAction,
}: {
  userId: string;
  inspection: ReturnType<typeof useUserInspection>;
  summaryOpen: boolean;
  onSummaryToggle: (open: boolean) => void;
  onPage: (page: number) => void;
  onStatusChange: (status: GrantStatus) => void;
  onClose: () => void;
  onGrant: (grant: GrantSummaryResponse) => void;
  onCreate: (user: UserEffectivePermissionsResponse) => void;
  restoreGrantFocus: (section: HTMLElement) => void;
  canCreate?: boolean;
  returnAction?: ReactNode;
}) {
  const tabsId = useId();
  const grantSectionRef = useRef<HTMLElement>(null);
  useEffect(() => {
    // Let the drawer finish assigning its initial focus before returning to a recreated grant button.
    const frame = requestAnimationFrame(() => {
      if (grantSectionRef.current) restoreGrantFocus(grantSectionRef.current);
    });
    return () => cancelAnimationFrame(frame);
  }, [restoreGrantFocus]);
  const {
    data, grants, tabTotals, identityError, grantsError, grantsLoading, page = 0, status = 'ACTIVE',
  } = inspection ?? {};
  const activeTab = status === 'ACTIVE';
  const totalPages = grants?.page.totalPages ?? 0;
  const tabs = grantStatuses.map((tab) => ({ ...tab, count: tabTotals?.[tab.id] }));
  const title = data ? displayIdentityName(data.fullName, data.email, userId) : 'Quyền trực tiếp';
  const subtitle = [
    data?.email !== title ? data?.email : null,
    data?.staffId ? 'Cán bộ' : null,
    data?.studentId ? 'Sinh viên' : null,
  ].filter(Boolean).join(' · ');
  return (
    <SideInspector
      ariaLabel="Quyền trực tiếp của người dùng"
      className={styles.panel}
      focusKey={userId}
      title={title}
      subtitle={subtitle || (data?.fullName ? `Danh tính #${userId}` : undefined)}
      statusBadge={data && <StatusTag tone={data.active ? 'ok' : 'err'}
        label={data.active ? 'Danh tính hoạt động' : 'Danh tính đã khóa'} />}
      onClose={onClose}
      footer={canCreate && data?.active && (
        <button type="button" className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnFull}`}
          onClick={() => onCreate(data)}>
          Cấp thêm vai trò
        </button>
      )}
    >
      {returnAction && (
        <div className={styles.accessLink}>
          <span>Kiểm tra truy cập</span>
          {returnAction}
        </div>
      )}
      {identityError != null && (
        <section aria-label="Thông tin danh tính">
          <StatePanel error={identityError} onRetry={inspection?.retryIdentity} />
        </section>
      )}
      {data && !data.active && (
        <p className={styles.hint}>Cần mở khóa danh tính CTSV trước khi cấp thêm vai trò.</p>
      )}
      <section ref={grantSectionRef} aria-label="Lượt cấp trực tiếp">
        <div className={styles.statusBar}>
          <EditorialTabs<GrantStatus> baseId={tabsId} ariaLabel="Trạng thái lượt cấp"
            tabs={tabs} activeTab={status} onSelect={onStatusChange} />
        </div>
        <div className={styles.grantPanel} role="tabpanel" id={`${tabsId}-panel-${status}`}
          aria-labelledby={`${tabsId}-tab-${status}`}>
          <StatePanel
            loading={!inspection || grantsLoading}
            error={grantsError}
            empty={grants?.items.length === 0}
            emptyTitle={page > 0 ? 'Không còn lượt cấp trên trang này' : emptyGrantMessages[status]}
            onRetry={inspection?.retryGrants}
          />
          {activeTab && !!grants?.items.length && <ActiveGrants items={grants.items} onGrant={onGrant} />}
          {!activeTab && !!grants?.items.length && (
            <ul className={styles.grantList}>
              {grants.items.map((grant) => <GrantRow key={grant.grantId} grant={grant} onGrant={onGrant} />)}
            </ul>
          )}
          {(page > 0 || totalPages > 1) && (
            <div className={styles.pagination}>
              <button className={kitStyles.btn} type="button" disabled={!page} onClick={() => onPage(page - 1)}>Trang trước</button>
              <button className={kitStyles.btn} type="button" disabled={page + 1 >= totalPages} onClick={() => onPage(page + 1)}>Trang sau</button>
            </div>
          )}
          {activeTab && data && (
            <EffectivePermissionSummary data={data} open={summaryOpen} onToggle={onSummaryToggle} />
          )}
        </div>
      </section>
    </SideInspector>
  );
}
