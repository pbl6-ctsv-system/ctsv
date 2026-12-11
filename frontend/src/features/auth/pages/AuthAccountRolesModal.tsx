import { useEffect, useId, useMemo, useRef, useState } from 'react';
import { ApiError } from '../../../shared/auth/auth-client.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { ModalDialog, NoticeBanner, StatePanel, StatusTag, kitStyles } from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import { AccountMutationErrorBanner } from './AuthAccountModals';
import {
  isValidNumericRoleId,
  normalizeAccountDetail,
  normalizeRbacCatalog,
  resolveAssignedAccountRoles,
  type AuthAccountDetail,
  type AuthRbacCatalog,
  type AuthRoleItem,
} from './authAdminModel';
import styles from './AuthAdminPage.module.css';

export function AccountRolesModal({
  client,
  account,
  etag,
  onReloadAccount,
  onClose,
  onSaved,
}: {
  client: AuthClient;
  account: AuthAccountDetail;
  etag: string;
  onReloadAccount: () => void;
  onClose: () => void;
  onSaved: (
    updated: AuthAccountDetail,
    nextEtag: string,
    message: string,
    options?: { keepOpen?: boolean },
  ) => void;
}) {
  const roleSelectId = useId();
  const [catalog, setCatalog] = useState<AuthRbacCatalog | null>(null);
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [rbacForbidden, setRbacForbidden] = useState(false);
  const [reloadTick, setReloadTick] = useState(0);

  const [selectedRoleId, setSelectedRoleId] = useState('');
  const [pendingAction, setPendingAction] = useState<{
    grant: boolean;
    role: AuthRoleItem;
  } | null>(null);
  const [submitError, setSubmitError] = useState<unknown>(null);
  const [statusMessage, setStatusMessage] = useState('');
  const [busy, setBusy] = useState(false);
  const inFlightRef = useRef(false);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError(null);
    setRbacForbidden(false);
    const params = new URLSearchParams({ accountId: account.accountId });
    client
      .request(`${AUTH_API}/phan-quyen?${params.toString()}`, { signal: controller.signal })
      .then((res) => res.json())
      .then((data) => {
        if (!controller.signal.aborted) {
          setCatalog(normalizeRbacCatalog(data as Record<string, unknown>));
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          if (err instanceof ApiError && err.status === 403) {
            setRbacForbidden(true);
            setCatalog(null);
          } else {
            setLoadError(err);
          }
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, account.accountId, reloadTick]);

  const assignedRoles = useMemo(
    () => resolveAssignedAccountRoles(account, catalog),
    [account, catalog],
  );
  const assignedIds = useMemo(() => new Set(assignedRoles.map((r) => r.id)), [assignedRoles]);
  const assignedCodes = useMemo(() => new Set(assignedRoles.map((r) => r.code)), [assignedRoles]);
  const grantableRoles = useMemo(
    () =>
      (catalog?.roles ?? []).filter(
        (r) => r.active && !assignedIds.has(r.id) && !assignedCodes.has(r.code),
      ),
    [catalog, assignedIds, assignedCodes],
  );
  const selectedRole = grantableRoles.find((r) => r.id === selectedRoleId) ?? null;

  async function executeRoleChange(grant: boolean, role: AuthRoleItem) {
    if (inFlightRef.current || !isValidNumericRoleId(role.id)) {
      return;
    }
    inFlightRef.current = true;
    setSubmitError(null);
    setStatusMessage('');
    setBusy(true);
    try {
      const response = await client.request(
        `${AUTH_API}/tai-khoan/${account.accountId}/vai-tro/${role.id}`,
        {
          method: grant ? 'PUT' : 'DELETE',
          headers: { 'If-Match': etag },
        },
      );
      const data = await response.json();
      const nextEtag = response.headers.get('ETag') ?? '';
      const message = grant
        ? `Đã cấp vai trò ${role.name} cho ${account.username}.`
        : `Đã thu hồi vai trò ${role.name} của ${account.username}.`;
      setPendingAction(null);
      setSelectedRoleId('');
      setStatusMessage(message);
      onSaved(normalizeAccountDetail(data), nextEtag, message, { keepOpen: true });
      setReloadTick((t) => t + 1);
    } catch (err) {
      setSubmitError(err);
    } finally {
      inFlightRef.current = false;
      setBusy(false);
    }
  }

  return (
    <ModalDialog
      title={`Vai trò đăng nhập · ${account.username}`}
      busy={busy}
      onClose={onClose}
      footer={
        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
          disabled={busy}
          onClick={onClose}
        >
          Đóng
        </button>
      }
    >
      <div className={styles.formStack}>
        <NoticeBanner tone={account.active ? 'info' : 'warn'}>
          <span>
            {account.active
              ? 'Vai trò tại đây kiểm soát quyền đăng nhập và truy cập cổng. Quyền nghiệp vụ CTSV được cấp riêng tại mục Phân quyền CTSV.'
              : 'Tài khoản đang bị khóa nên quyền đăng nhập tạm ngừng hiệu lực. Bạn vẫn có thể xem và thu hồi các vai trò đang gán trước khi mở khóa lại.'}
          </span>
        </NoticeBanner>

        {statusMessage && <NoticeBanner tone="ok" title={statusMessage} />}

        {submitError != null && (
          <AccountMutationErrorBanner
            error={submitError}
            fallbackTitle="Cập nhật vai trò thất bại"
            onReloadAccount={() => {
              onReloadAccount();
              setReloadTick((t) => t + 1);
              setSubmitError(null);
              setPendingAction(null);
            }}
          />
        )}

        {pendingAction && (
          <div className={styles.confirmBox} role="region" aria-label="Xác nhận thay đổi vai trò">
            <span>
              {pendingAction.grant
                ? `Xác nhận cấp vai trò “${pendingAction.role.name}” cho ${account.username}?`
                : `Xác nhận thu hồi vai trò “${pendingAction.role.name}” của ${account.username}? Các phiên đăng nhập hiện tại sẽ bị thu hồi.`}
            </span>
            <div className={styles.confirmBoxActions}>
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                disabled={busy}
                onClick={() => setPendingAction(null)}
              >
                Hủy
              </button>
              <button
                type="button"
                className={`${kitStyles.btn} ${
                  pendingAction.grant ? kitStyles.btnPrimary : kitStyles.btnDanger
                } ${kitStyles.btnCompact}`}
                disabled={busy}
                onClick={() => void executeRoleChange(pendingAction.grant, pendingAction.role)}
              >
                {busy
                  ? 'Đang xử lý…'
                  : pendingAction.grant
                    ? 'Xác nhận cấp vai trò'
                    : 'Xác nhận thu hồi'}
              </button>
            </div>
          </div>
        )}

        {rbacForbidden && (
          <NoticeBanner tone="warn" title="Không có quyền đọc danh mục vai trò Auth">
            <span>
              Tài khoản hiện tại không có quyền tra cứu danh mục vai trò để cấp thêm hoặc xem vai
              trò khi tài khoản bị khóa.
            </span>
          </NoticeBanner>
        )}

        <section className={styles.formSection} aria-label="Vai trò đang có">
          <h3 className={styles.formSectionTitle}>Vai trò đang gán ({assignedRoles.length})</h3>
          {loading && !catalog ? (
            <StatePanel loading />
          ) : loadError != null && !catalog ? (
            <StatePanel error={loadError} onRetry={() => setReloadTick((t) => t + 1)} />
          ) : assignedRoles.length === 0 ? (
            <p className={styles.inspectorEmptyText}>Tài khoản chưa được gán vai trò nào.</p>
          ) : (
            <div className={styles.roleList}>
              {assignedRoles.map((r) => (
                <div key={r.id || r.code} className={styles.roleRow}>
                  <div className={styles.cellStack}>
                    <div className={styles.tagList}>
                      <span className={styles.cellPrimary}>{r.name}</span>
                      {!r.active && <StatusTag tone="muted" label="Ngừng sử dụng" />}
                    </div>
                    <span className={styles.monoCell} translate="no">
                      {r.code}
                    </span>
                  </div>
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnDangerGhost} ${kitStyles.btnCompact}`}
                    disabled={busy || !etag || !isValidNumericRoleId(r.id)}
                    onClick={() => setPendingAction({ grant: false, role: r })}
                  >
                    Thu hồi
                  </button>
                </div>
              ))}
            </div>
          )}
        </section>

        {!rbacForbidden && (
          <section className={styles.formSection} aria-label="Cấp thêm vai trò">
            <h3 className={styles.formSectionTitle}>Cấp thêm vai trò</h3>
            {loading && !catalog ? (
              <StatePanel loading />
            ) : loadError != null && !catalog ? (
              <StatePanel error={loadError} onRetry={() => setReloadTick((t) => t + 1)} />
            ) : grantableRoles.length === 0 ? (
              <p className={styles.inspectorEmptyText}>
                Không còn vai trò khả dụng nào để cấp thêm.
              </p>
            ) : (
              <div className={styles.roleGrantRow}>
                <div className={`${styles.field} ${styles.roleGrantSelect}`}>
                  <label htmlFor={roleSelectId}>Vai trò hệ thống</label>
                  <select
                    id={roleSelectId}
                    value={selectedRoleId}
                    disabled={busy}
                    onChange={(e) => setSelectedRoleId(e.currentTarget.value)}
                  >
                    <option value="">Chọn vai trò cần cấp</option>
                    {grantableRoles.map((r) => (
                      <option key={r.id} value={r.id}>
                        {r.name}
                      </option>
                    ))}
                  </select>
                </div>
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
                  disabled={busy || !etag || !selectedRole}
                  onClick={() => {
                    if (selectedRole) {
                      setPendingAction({ grant: true, role: selectedRole });
                    }
                  }}
                >
                  Cấp vai trò
                </button>
              </div>
            )}
          </section>
        )}
      </div>
    </ModalDialog>
  );
}
