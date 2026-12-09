import { useEffect, useMemo, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import workspace from '../../../shared/ui/WorkspacePage.module.css';
import {
  listPermissions,
  listRoles,
  updatePermissionStatus,
  updateRoleStatus,
} from './authzAdminApi';
import { ConfirmReasonDialog, InlineBanner, StatePanel } from './AuthzAdminComponents';
import {
  extractActiveCatalogModules,
  moduleShortLabel,
  permissionDisplayLabel,
} from './authzAdminModel';
import type { PermissionSummaryResponse, RoleSummaryResponse } from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';
import ksStyles from './KillSwitchTab.module.css';

type PendingToggle =
  | { kind: 'role'; item: RoleSummaryResponse; nextActive: boolean }
  | { kind: 'permission'; item: PermissionSummaryResponse; nextActive: boolean };

export function KillSwitchTab({ client }: { client: AuthClient }) {
  const [roles, setRoles] = useState<RoleSummaryResponse[]>([]);
  const [rolesLoading, setRolesLoading] = useState(true);
  const [rolesError, setRolesError] = useState<unknown>(null);
  const [rolesReloadTick, setRolesReloadTick] = useState(0);

  const [permissions, setPermissions] = useState<PermissionSummaryResponse[]>([]);
  const [permsLoading, setPermsLoading] = useState(true);
  const [permsError, setPermsError] = useState<unknown>(null);
  const [permsReloadTick, setPermsReloadTick] = useState(0);

  const [moduleFilter, setModuleFilter] = useState<string>('CTSV');
  const [permActive, setPermActive] = useState<string>('');
  const [search, setSearch] = useState('');

  const [pendingToggle, setPendingToggle] = useState<PendingToggle | null>(null);
  const [notice, setNotice] = useState('');

  useEffect(() => {
    const controller = new AbortController();
    setRolesLoading(true);
    setRolesError(null);
    listRoles(client, controller.signal)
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
    return () => controller.abort();
  }, [client, rolesReloadTick]);

  useEffect(() => {
    const controller = new AbortController();
    setPermsLoading(true);
    setPermsError(null);
    listPermissions(client, {}, controller.signal)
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
    return () => controller.abort();
  }, [client, permsReloadTick]);

  const moduleCodes = useMemo(
    () => extractActiveCatalogModules(permissions),
    [permissions],
  );

  useEffect(() => {
    if (moduleCodes.length > 0 && moduleFilter !== 'ALL' && !moduleCodes.includes(moduleFilter)) {
      setModuleFilter(moduleCodes[0]);
    } else if (!permsLoading && moduleCodes.length === 0 && moduleFilter !== 'ALL') {
      setModuleFilter('ALL');
    }
  }, [moduleCodes, moduleFilter, permsLoading]);

  const moduleStats = useMemo(() => {
    const map: Record<string, { total: number; off: number }> = {};
    for (const code of moduleCodes) {
      map[code] = { total: 0, off: 0 };
    }
    for (const perm of permissions) {
      const bucket = map[perm.moduleCode] ?? (map[perm.moduleCode] = { total: 0, off: 0 });
      bucket.total += 1;
      if (!perm.active) {
        bucket.off += 1;
      }
    }
    return map;
  }, [moduleCodes, permissions]);

  const totalOffRoles = useMemo(() => roles.filter((r) => !r.active).length, [roles]);
  const totalOffPerms = useMemo(() => permissions.filter((p) => !p.active).length, [permissions]);

  const normalizedSearch = search.trim().toLocaleLowerCase('vi');

  const visiblePermissions = useMemo(() => {
    return permissions.filter((perm) => {
      if (moduleFilter !== 'ALL' && perm.moduleCode !== moduleFilter) {
        return false;
      }
      if (permActive === 'true' && !perm.active) {
        return false;
      }
      if (permActive === 'false' && perm.active) {
        return false;
      }
      if (normalizedSearch) {
        const hay = `${permissionDisplayLabel(perm.permissionCode)} ${perm.permissionCode}`.toLocaleLowerCase('vi');
        if (!hay.includes(normalizedSearch)) {
          return false;
        }
      }
      return true;
    });
  }, [permissions, moduleFilter, permActive, normalizedSearch]);

  return (
    <div className={styles.tabPanel}>
      <div className={workspace.card}>
        <div className={styles.toolbar}>
          <div>
            <h2>Công tắc tắt / bật khẩn cấp (Kill-switch)</h2>
            <p className={styles.fieldHint}>
              Tắt khẩn cấp vai trò hoặc mã quyền có hiệu lực tức thì ở request kế tiếp trên toàn hệ
              thống, không làm mất bảng phân công đợt và không bắt người dùng đăng xuất. Các mục có
              nhãn Bảo vệ bị khóa cứng.
            </p>
          </div>
          <Button
            variant="secondary"
            onClick={() => {
              setRolesReloadTick((t) => t + 1);
              setPermsReloadTick((t) => t + 1);
            }}
          >
            <Icon name="refresh" size={14} /> Tải lại tất cả
          </Button>
        </div>

        {notice && (
          <InlineBanner
            tone="success"
            title={notice}
            action={
              <Button variant="secondary" className={styles.compactBtn} onClick={() => setNotice('')}>
                Đóng
              </Button>
            }
          />
        )}

        {/* Section 1: 4-column role breaker cards */}
        <section className={ksStyles.ksSection} aria-label="Công tắc khẩn cấp vai trò hệ thống">
          <div className={ksStyles.ksSectionHead}>
            <div className={ksStyles.ksSectionHeadTitle}>
              <h3>Vai trò hệ thống</h3>
              <span className={styles.cellSub}>
                {roles.length > 0
                  ? `${roles.length - totalOffRoles}/${roles.length} đang bật`
                  : rolesLoading
                    ? 'Đang tải…'
                    : rolesError
                      ? 'Lỗi tải'
                      : '0/0 đang bật'}
              </span>
              {totalOffRoles > 0 && (
                <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                  {totalOffRoles} đang tắt
                </span>
              )}
            </div>
            <span className={styles.fieldHint}>
              Tắt vai trò tạm dừng toàn bộ quyền gắn với vai trò đó trên mọi phân hệ.
            </span>
          </div>

          {rolesError != null && roles.length > 0 && (
            <InlineBanner
              tone="warning"
              title="Chưa làm mới được danh sách vai trò"
              action={
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={() => setRolesReloadTick((t) => t + 1)}
                >
                  Thử lại
                </Button>
              }
            >
              <span>{errorMessage(rolesError)}</span>
            </InlineBanner>
          )}

          {roles.length === 0 ? (
            <StatePanel
              loading={rolesLoading}
              error={rolesError}
              empty={!rolesLoading && !rolesError}
              emptyTitle="Chưa có vai trò hệ thống"
              emptyMessage="Hệ thống chưa khai báo vai trò nào trong danh mục."
              onRetry={() => setRolesReloadTick((t) => t + 1)}
            />
          ) : (
            <div className={ksStyles.ksRoleGrid}>
              {roles.map((role) => (
                <div
                  key={role.roleCode}
                  className={`${ksStyles.ksRoleTile} ${!role.active ? ksStyles.ksTileOff : ''} ${
                    role.protected ? ksStyles.ksTileProtected : ''
                  }`}
                >
                  <div className={ksStyles.ksTileInfo}>
                    <span className={styles.pillRow}>
                      <strong>{role.name}</strong>
                      {role.protected && (
                        <span className={`${styles.badgeInline} ${styles.badgeProtected}`}>
                          <Icon name="lock" size={11} /> Bảo vệ
                        </span>
                      )}
                    </span>
                    <span className={`${styles.cellSub} ${styles.mono}`}>{role.roleCode}</span>
                  </div>
                  <div className={ksStyles.ksTileFoot}>
                    <span className={styles.cellSub}>
                      {role.assignmentType === 'GAN_TRUC_TIEP' ? 'Cấp trực tiếp' : 'Theo phân công'}
                    </span>
                    <button
                      type="button"
                      role="switch"
                      aria-checked={role.active}
                      aria-label={`Công tắc vai trò ${role.name} (${role.roleCode})`}
                      disabled={role.protected}
                      className={`${ksStyles.switchBtn} ${role.active ? '' : ksStyles.switchBtnOff}`}
                      onClick={() =>
                        setPendingToggle({
                          kind: 'role',
                          item: role,
                          nextActive: !role.active,
                        })
                      }
                    >
                      <span>{role.active ? 'Đang bật' : 'Đang tắt'}</span>
                      <span className={ksStyles.switchTrack} aria-hidden="true">
                        <span className={ksStyles.switchThumb} />
                      </span>
                    </button>
                  </div>
                </div>
              ))}
            </div>
          )}
        </section>

        {/* Section 2: Module tabs + 2-column permission breaker cards */}
        <section className={ksStyles.ksSection} aria-label="Công tắc khẩn cấp danh mục mã quyền">
          <div className={ksStyles.ksSectionHead}>
            <div className={ksStyles.ksSectionHeadTitle}>
              <h3>Danh mục Mã quyền theo phân hệ</h3>
              <span className={styles.cellSub}>
                {permissions.length > 0
                  ? `${permissions.length - totalOffPerms}/${permissions.length} đang bật`
                  : permsLoading
                    ? 'Đang tải…'
                    : permsError
                      ? 'Lỗi tải'
                      : '0/0 đang bật'}
              </span>
              {totalOffPerms > 0 && (
                <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                  {totalOffPerms} đang tắt
                </span>
              )}
            </div>
          </div>

          <div className={ksStyles.ksModuleTabs} role="group" aria-label="Chọn phân hệ mã quyền">
            {moduleCodes.map((code) => {
              const stat = moduleStats[code] ?? { total: 0, off: 0 };
              const selected = moduleFilter === code;
              return (
                <button
                  key={code}
                  type="button"
                  className={`${ksStyles.ksModTab} ${selected ? ksStyles.ksModTabActive : ''}`}
                  aria-pressed={selected}
                  onClick={() => setModuleFilter(code)}
                >
                  <span>{moduleShortLabel(code)}</span>
                  <span className={ksStyles.ksTabCount}>{stat.total}</span>
                  {stat.off > 0 && (
                    <span className={ksStyles.ksTabOffBadge}>{stat.off} tắt</span>
                  )}
                </button>
              );
            })}
            <button
              type="button"
              className={`${ksStyles.ksModTab} ${moduleFilter === 'ALL' ? ksStyles.ksModTabActive : ''}`}
              aria-pressed={moduleFilter === 'ALL'}
              onClick={() => setModuleFilter('ALL')}
            >
              <span>Tất cả</span>
              <span className={ksStyles.ksTabCount}>{permissions.length}</span>
            </button>
          </div>

          <div className={ksStyles.ksPermControls}>
            <input
              type="search"
              className={ksStyles.ksSearchInput}
              aria-label="Tìm mã quyền hoặc tên chức năng"
              placeholder="Tìm tên chức năng hoặc mã quyền…"
              value={search}
              onChange={(e) => setSearch(e.currentTarget.value)}
            />
            <select
              className={ksStyles.ksSelect}
              aria-label="Lọc trạng thái công tắc mã quyền"
              value={permActive}
              onChange={(e) => setPermActive(e.currentTarget.value)}
            >
              <option value="">Trạng thái: Tất cả</option>
              <option value="true">Đang bật</option>
              <option value="false">Đang tắt khẩn cấp</option>
            </select>
            {(search || permActive) && (
              <Button
                variant="secondary"
                className={styles.compactBtn}
                onClick={() => {
                  setSearch('');
                  setPermActive('');
                }}
              >
                Xóa lọc
              </Button>
            )}
          </div>

          {permsError != null && permissions.length > 0 && (
            <InlineBanner
              tone="warning"
              title="Chưa làm mới được danh mục mã quyền"
              action={
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={() => setPermsReloadTick((t) => t + 1)}
                >
                  Thử lại
                </Button>
              }
            >
              <span>{errorMessage(permsError)}</span>
            </InlineBanner>
          )}

          {permissions.length === 0 && (permsLoading || permsError) ? (
            <StatePanel
              loading={permsLoading}
              error={permsError}
              onRetry={() => setPermsReloadTick((t) => t + 1)}
            />
          ) : visiblePermissions.length === 0 ? (
            <StatePanel
              empty
              emptyTitle="Không có mã quyền phù hợp"
              emptyMessage="Thử đổi tab phân hệ hoặc đặt lại bộ lọc tìm kiếm / trạng thái."
              emptyAction={
                (search || permActive) && (
                  <Button
                    variant="secondary"
                    className={styles.compactBtn}
                    onClick={() => {
                      setSearch('');
                      setPermActive('');
                    }}
                  >
                    Đặt lại bộ lọc
                  </Button>
                )
              }
            />
          ) : (
            <div className={ksStyles.ksPermGrid}>
              {visiblePermissions.map((perm) => {
                const label = permissionDisplayLabel(perm.permissionCode);
                return (
                  <div
                    key={perm.permissionCode}
                    className={`${ksStyles.ksPermItem} ${!perm.active ? ksStyles.ksTileOff : ''} ${
                      perm.protected ? ksStyles.ksTileProtected : ''
                    }`}
                  >
                    <div className={ksStyles.ksTileInfo}>
                      <div className={ksStyles.ksPermName}>
                        <strong>{label}</strong>
                        {moduleFilter === 'ALL' && (
                          <span className={`${styles.badgeInline} ${styles.badgeEnded}`}>
                            {moduleShortLabel(perm.moduleCode)}
                          </span>
                        )}
                        {perm.protected && (
                          <span className={`${styles.badgeInline} ${styles.badgeProtected}`}>
                            <Icon name="lock" size={11} /> Bảo vệ
                          </span>
                        )}
                      </div>
                      <span className={`${styles.cellSub} ${styles.mono}`}>
                        {perm.permissionCode}
                      </span>
                      <span className={styles.cellSub}>
                        {perm.readOnly ? 'Chỉ đọc' : 'Có thao tác ghi'}
                        {!perm.active ? ' · Đang tắt khẩn cấp' : ''}
                      </span>
                    </div>

                    <button
                      type="button"
                      role="switch"
                      aria-checked={perm.active}
                      aria-label={`Công tắc mã quyền ${perm.permissionCode} (${label})`}
                      disabled={perm.protected}
                      className={`${ksStyles.switchBtn} ${perm.active ? '' : ksStyles.switchBtnOff}`}
                      onClick={() =>
                        setPendingToggle({
                          kind: 'permission',
                          item: perm,
                          nextActive: !perm.active,
                        })
                      }
                    >
                      <span>{perm.active ? 'Đang bật' : 'Đang tắt'}</span>
                      <span className={ksStyles.switchTrack} aria-hidden="true">
                        <span className={ksStyles.switchThumb} />
                      </span>
                    </button>
                  </div>
                );
              })}
            </div>
          )}
        </section>
      </div>

      {pendingToggle && (
        <ConfirmReasonDialog
          title={
            pendingToggle.kind === 'role'
              ? `${pendingToggle.nextActive ? 'Bật lại' : 'Tắt khẩn cấp'} vai trò ${pendingToggle.item.name}`
              : `${pendingToggle.nextActive ? 'Bật lại' : 'Tắt khẩn cấp'} mã quyền ${pendingToggle.item.permissionCode}`
          }
          description={
            pendingToggle.nextActive
              ? 'Thao tác bật lại khôi phục hiệu lực ở request kế tiếp cho mọi người dùng đủ điều kiện.'
              : 'Thao tác tắt khẩn cấp sẽ chặn tức thì toàn hệ thống ở request kế tiếp, không làm mất bảng phân công các đợt và không bắt người dùng đăng xuất.'
          }
          confirmLabel={pendingToggle.nextActive ? 'Xác nhận bật lại' : 'Xác nhận tắt khẩn cấp'}
          confirmVariant={pendingToggle.nextActive ? 'primary' : 'danger'}
          onConfirm={async (reasonText) => {
            if (pendingToggle.kind === 'role') {
              const res = await updateRoleStatus(
                client,
                pendingToggle.item.roleCode,
                pendingToggle.item.etag,
                pendingToggle.nextActive,
                reasonText,
              );
              setRoles((prev) =>
                prev.map((r) => (r.roleCode === res.data.roleCode ? res.data : r)),
              );
              setNotice(
                `Đã ${res.data.active ? 'bật lại' : 'tắt khẩn cấp'} vai trò ${res.data.name}.`,
              );
              setRolesReloadTick((t) => t + 1);
            } else {
              const res = await updatePermissionStatus(
                client,
                pendingToggle.item.permissionCode,
                pendingToggle.item.etag,
                pendingToggle.nextActive,
                reasonText,
              );
              setPermissions((prev) =>
                prev.map((p) => (p.permissionCode === res.data.permissionCode ? res.data : p)),
              );
              setNotice(
                `Đã ${res.data.active ? 'bật lại' : 'tắt khẩn cấp'} mã quyền ${res.data.permissionCode}.`,
              );
              setPermsReloadTick((t) => t + 1);
            }
            setPendingToggle(null);
          }}
          onReloadConflict={() => {
            setRolesReloadTick((t) => t + 1);
            setPermsReloadTick((t) => t + 1);
          }}
          onClose={() => setPendingToggle(null)}
        />
      )}
    </div>
  );
}
