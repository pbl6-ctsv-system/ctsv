import { useEffect, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { getUserEffectivePermissions } from './authzAdminApi';
import { AdminDialog, StatePanel } from './AuthzAdminComponents';
import { displayIdentityName, moduleLabel } from './authzAdminModel';
import type { UserEffectivePermissionsResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export function UserEffectiveModal({
  client,
  userId,
  onClose,
}: {
  client: AuthClient;
  userId: string;
  onClose: () => void;
}) {
  const [data, setData] = useState<UserEffectivePermissionsResponse | null>(null);
  const [loading, setLoading] = useState<boolean>(true);
  const [error, setError] = useState<unknown>(null);
  const [reloadTick, setReloadTick] = useState<number>(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    getUserEffectivePermissions(client, userId, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setData(res);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, userId, reloadTick]);

  const managementEntries = useMemo(
    () => Object.entries(data?.managementPermissions ?? {}),
    [data],
  );

  return (
    <AdminDialog
      title="Đối soát quyền hiệu lực tài khoản"
      size="lg"
      onClose={onClose}
      footer={
        <Button variant="primary" onClick={onClose}>
          Đóng
        </Button>
      }
    >
      {loading || error || !data ? (
        <StatePanel
          loading={loading}
          error={error}
          onRetry={() => setReloadTick((t) => t + 1)}
        />
      ) : (
        <div className={styles.formStack}>
          <div className={styles.toolbar}>
            <div className={styles.cellStack}>
              <strong className={styles.cellPrimary}>
                {displayIdentityName(data.fullName, data.email, data.userId)}
              </strong>
              <span className={styles.cellSub}>
                {data.email ?? '—'} · ID #{data.userId}
                {data.staffId ? ` · Cán bộ #${data.staffId}` : ''}
                {data.studentId ? ` · Sinh viên #${data.studentId}` : ''}
              </span>
            </div>
            <span
              className={`${styles.badgeInline} ${data.active ? styles.badgeActive : styles.badgeDanger}`}
            >
              {data.active ? 'Đang hoạt động' : 'Đang vô hiệu hóa'}
            </span>
          </div>

          <section className={styles.subCard} aria-label="Quyền quản trị nền tảng">
            <div className={styles.subCardHeader}>
              <h3>Quyền quản trị nền tảng (platformPermissions)</h3>
              <span className={`${styles.badgeInline} ${styles.badgeProtected}`}>
                {data.platformPermissions.length}
              </span>
            </div>
            {data.platformPermissions.length === 0 ? (
              <span className={styles.fieldHint}>Không có quyền quản trị nền tảng CTSV.</span>
            ) : (
              <ul className={styles.codeList}>
                {data.platformPermissions.map((code) => (
                  <li key={code} className={styles.mono}>
                    {code}
                  </li>
                ))}
              </ul>
            )}
          </section>

          <section className={styles.subCard} aria-label="Quyền nghiệp vụ theo phân hệ">
            <div className={styles.subCardHeader}>
              <h3>Quyền nghiệp vụ theo từng phân hệ (managementPermissions)</h3>
              <span className={`${styles.badgeInline} ${styles.badgeActive}`}>
                {managementEntries.length} phân hệ
              </span>
            </div>
            {managementEntries.length === 0 ? (
              <span className={styles.fieldHint}>
                Chưa có quyền nghiệp vụ trực tiếp hiệu lực trên phân hệ nào.
              </span>
            ) : (
              <div className={styles.breakdownGrid}>
                {managementEntries.map(([modCode, perms]) => (
                  <div key={modCode} className={styles.subCard}>
                    <div className={styles.subCardHeader}>
                      <h4>{moduleLabel(modCode)}</h4>
                      <span className={`${styles.badgeInline} ${styles.badgeActive}`}>
                        {perms.length}
                      </span>
                    </div>
                    <ul className={styles.codeList}>
                      {perms.map((p) => (
                        <li key={p} className={styles.mono}>
                          {p}
                        </li>
                      ))}
                    </ul>
                  </div>
                ))}
              </div>
            )}
          </section>
        </div>
      )}
    </AdminDialog>
  );
}
