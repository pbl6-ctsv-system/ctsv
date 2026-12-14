import { useEffect, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { SideInspector, StatusTag, kitStyles } from '../../../shared/ui/kit';
import { getUserEffectivePermissions, listGrants } from './authzAdminApi';
import { displayIdentityName, formatViDateTime, GRANT_STATUS_LABELS, moduleShortLabel, permissionDisplayLabel } from './authzAdminModel';
import type { GrantSummaryResponse, PageResponse, UserEffectivePermissionsResponse } from './authzAdminTypes';
import styles from './AuthzAdminEditorial.module.css';

type Inspection = {
  userId: string;
  page: number;
  version: number;
  data?: UserEffectivePermissionsResponse;
  grants?: PageResponse<GrantSummaryResponse>;
  error?: unknown;
};

// The tab stays mounted when the shared inspector slot is used by another tab.
export function useUserInspection(client: AuthClient, userId: string, page: number, version: number) {
  const [result, setResult] = useState<Inspection | null>(null);
  useEffect(() => {
    setResult(null);
    if (!userId) {
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    Promise.all([
      getUserEffectivePermissions(client, userId, signal),
      listGrants(client, { userId, page, size: 10 }, signal),
    ])
      .then(([data, grants]) => {
        if (!signal.aborted) {
          setResult({ userId, page, version, data, grants });
        }
      })
      .catch((error) => {
        if (!signal.aborted) {
          setResult({ userId, page, version, error });
        }
      });
    return () => controller.abort();
  }, [client, userId, page, version]);

  return result?.userId === userId && result.page === page && result.version === version ? result : null;
}

export function UserInspector({
  userId, inspection, onPage, onRetry, onClose, onGrant, onCreate,
}: {
  userId: string;
  inspection: Inspection | null;
  onPage: (page: number) => void;
  onRetry: () => void;
  onClose: () => void;
  onGrant: (grant: GrantSummaryResponse) => void;
  onCreate: (user: UserEffectivePermissionsResponse) => void;
}) {
  const { data, grants, error, page = 0 } = inspection ?? {};
  const modules = Object.entries(data?.managementPermissions ?? {});
  return (
    <SideInspector
      ariaLabel="Quyền trực tiếp của người dùng"
      focusKey={userId}
      title={data ? displayIdentityName(data.fullName, data.email, userId) : 'Quyền trực tiếp'}
      statusBadge={data && <StatusTag tone={data.active ? 'ok' : 'err'} label={data.active ? 'Hoạt động' : 'Đã khóa'} />}
      loading={!inspection}
      error={error}
      onRetry={onRetry}
      onClose={onClose}
      footer={data?.active && (
        <button type="button" className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnFull}`}
          onClick={() => onCreate(data)}>
          Cấp thêm vai trò
        </button>
      )}
    >
      {data && grants && (
        <>
          {data.email && <span className={styles.cellSubMono} translate="no">{data.email}</span>}
          <div className={kitStyles.inspectorSection}>
            <div className={kitStyles.inspectorSectionHead}>Quyền trực tiếp đang có</div>
            <strong>Quản trị nền tảng</strong>
            <p className={styles.inspectorNote}>{data.platformPermissions.map(permissionDisplayLabel).join(' · ') || 'Không có'}</p>
            {modules.length === 0 && <p className={styles.inspectorMuted}>Không có quyền nghiệp vụ trực tiếp.</p>}
            {modules.map(([module, permissions]) => (
              <div key={module}>
                <strong>{moduleShortLabel(module)}</strong>
                <p className={styles.inspectorNote}>{permissions.map(permissionDisplayLabel).join(' · ') || 'Không có'}</p>
              </div>
            ))}
            <p className={styles.inspectorMuted}>Quyền theo phân công lớp, khoa và đợt được kiểm tra tại từng phân hệ.</p>
          </div>
          <div className={kitStyles.inspectorSection}>
            <div className={kitStyles.inspectorSectionHead}>Các lượt cấp ({grants.page.totalElements})</div>
            {!grants.items.length && <p className={styles.inspectorMuted}>Chưa có lượt cấp.</p>}
            <ul className={styles.grantList}>
              {grants.items.map((grant) => (
                <li key={grant.grantId} className={styles.changeRow}>
                  <button type="button" className={kitStyles.rowTriggerBtn} onClick={() => onGrant(grant)}>
                    {grant.roleName} · {moduleShortLabel(grant.moduleCode)}
                  </button>
                  <div><StatusTag tone={grant.grantStatus === 'ACTIVE' ? 'ok' : grant.grantStatus === 'SCHEDULED' ? 'warn' : 'muted'}
                    label={GRANT_STATUS_LABELS[grant.grantStatus]} /></div>
                  <span className={styles.cellSub}>{formatViDateTime(grant.effectiveFrom)} – {formatViDateTime(grant.effectiveTo)}</span>
                </li>
              ))}
            </ul>
            {grants.page.totalPages > 1 && (
              <div className={styles.inspectorActionGrid}>
                <button className={kitStyles.btn} type="button" disabled={!page} onClick={() => onPage(page - 1)}>Trang trước</button>
                <button className={kitStyles.btn} type="button" disabled={page + 1 >= grants.page.totalPages} onClick={() => onPage(page + 1)}>Trang sau</button>
              </div>
            )}
          </div>
        </>
      )}
    </SideInspector>
  );
}
