import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useState, type ReactNode } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  FilterBar,
  NoticeBanner,
  SearchBox,
  SegmentedControl,
  StatePanel,
  StatusTag,
  kitStyles,
} from '../../../shared/ui/kit';
import {
  listPermissions,
  listRoles,
  updatePermissionStatus,
  updateRoleStatus,
} from './authzAdminApi';
import { ConfirmReasonDialog } from './AuthzAdminComponents';
import {
  extractActiveCatalogModules,
  moduleShortLabel,
  permissionDisplayLabel,
} from './authzAdminModel';
import type { PermissionSummaryResponse, RoleSummaryResponse } from './authzAdminTypes';
import ksStyles from './KillSwitchTab.module.css';

type PendingToggle =
  | { kind: 'role'; item: RoleSummaryResponse; nextActive: boolean }
  | { kind: 'permission'; item: PermissionSummaryResponse; nextActive: boolean };

export function KillSwitchTab({
  client,
  onHeaderActionsChange,
}: {
  client: AuthClient;
  onHeaderActionsChange?: (node: ReactNode) => void;
}) {
  const searchInputId = useId();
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

  const hasPermFilters = Boolean(search.trim() || permActive);

  const handleReloadAll = useCallback(() => {
    setRolesReloadTick((t) => t + 1);
    setPermsReloadTick((t) => t + 1);
  }, []);

  useLayoutEffect(() => {
    onHeaderActionsChange?.(
      <button
        type="button"
        className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
        disabled={rolesLoading || permsLoading}
        onClick={handleReloadAll}
      >
        <Icon name="refresh" size={14} /> Tải lại
      </button>,
    );
    return () => onHeaderActionsChange?.(null);
  }, [onHeaderActionsChange, rolesLoading, permsLoading, handleReloadAll]);

  return (
    <>
      {notice && (
          <NoticeBanner
            tone="ok"
            title={notice}
            action={
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                onClick={() => setNotice('')}
              >
                Đóng
              </button>
            }
          />
        )}

        <div className={ksStyles.ksStack}>
          {/* Section 1: 4-column role breaker tiles */}
          <section className={ksStyles.ksSection} aria-label="Công tắc khẩn cấp vai trò hệ thống">
            <div className={ksStyles.ksSectionHead}>
              <div className={ksStyles.ksSectionTitleRow}>
                <h2 className={ksStyles.ksSectionTitle}>Vai trò hệ thống</h2>
                <span className={ksStyles.ksSectionMeta}>
                  {roles.length > 0
                    ? `${roles.length - totalOffRoles}/${roles.length} đang bật`
                    : rolesLoading
                      ? 'Đang tải…'
                      : rolesError
                        ? 'Lỗi tải'
                        : '0/0 đang bật'}
                </span>
                {totalOffRoles > 0 && (
                  <StatusTag tone="err" label={`${totalOffRoles} đang tắt`} />
                )}
              </div>
            </div>

            {rolesError != null && roles.length > 0 && (
              <NoticeBanner
                tone="warn"
                title="Chưa làm mới được danh sách vai trò"
                action={
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    onClick={() => setRolesReloadTick((t) => t + 1)}
                  >
                    Thử lại
                  </button>
                }
              >
                <span>{errorMessage(rolesError)}</span>
              </NoticeBanner>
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
                    className={`${ksStyles.ksRoleTile}${
                      !role.active ? ` ${ksStyles.ksTileOff}` : ''
                    }${role.protected ? ` ${ksStyles.ksTileProtected}` : ''}`}
                  >
                    <div className={ksStyles.ksTileInfo}>
                      <div className={ksStyles.ksRoleTop}>
                        <strong className={ksStyles.ksRoleName}>{role.name}</strong>
                        {role.protected && (
                          <span
                            role="img"
                            className={ksStyles.ksLockIcon}
                            title="Vai trò được bảo vệ, không thể tắt khẩn cấp"
                            aria-label="Vai trò bảo vệ"
                          >
                            <Icon name="lock" size={13} />
                          </span>
                        )}
                      </div>
                      <span className={ksStyles.ksCode} translate="no">
                        {role.roleCode}
                      </span>
                    </div>

                    <div className={ksStyles.ksTileFoot}>
                      <span className={ksStyles.ksMetaText}>
                        {role.assignmentType === 'GAN_TRUC_TIEP'
                          ? 'Cấp trực tiếp'
                          : 'Theo phân công'}
                      </span>
                      <button
                        type="button"
                        role="switch"
                        aria-checked={role.active}
                        aria-label={`Công tắc vai trò ${role.name} (${role.roleCode})`}
                        disabled={role.protected}
                        className={`${ksStyles.switchBtn}${
                          role.active ? '' : ` ${ksStyles.switchBtnOff}`
                        }`}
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

          {/* Section 2: Scalable subsystem rail + 2-column permission switches */}
          <section className={ksStyles.ksSection} aria-label="Công tắc khẩn cấp danh mục mã quyền">
            <div className={ksStyles.ksSectionHead}>
              <div className={ksStyles.ksSectionTitleRow}>
                <h2 className={ksStyles.ksSectionTitle}>Mã quyền theo phân hệ</h2>
                <span className={ksStyles.ksSectionMeta}>
                  {permissions.length > 0
                    ? `${permissions.length - totalOffPerms}/${permissions.length} đang bật`
                    : permsLoading
                      ? 'Đang tải…'
                      : permsError
                        ? 'Lỗi tải'
                        : '0/0 đang bật'}
                </span>
                {totalOffPerms > 0 && (
                  <StatusTag tone="err" label={`${totalOffPerms} đang tắt`} />
                )}
              </div>
            </div>

            <div
              className={ksStyles.ksModuleRail}
              role="group"
              aria-label="Chọn phân hệ mã quyền"
            >
              {moduleCodes.map((code) => {
                const stat = moduleStats[code] ?? { total: 0, off: 0 };
                const selected = moduleFilter === code;
                return (
                  <button
                    key={code}
                    type="button"
                    className={`${ksStyles.ksModPill}${
                      selected ? ` ${ksStyles.ksModPillActive}` : ''
                    }`}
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
                className={`${ksStyles.ksModPill}${
                  moduleFilter === 'ALL' ? ` ${ksStyles.ksModPillActive}` : ''
                }`}
                aria-pressed={moduleFilter === 'ALL'}
                onClick={() => setModuleFilter('ALL')}
              >
                <span>Tất cả</span>
                <span className={ksStyles.ksTabCount}>{permissions.length}</span>
              </button>
            </div>

            <FilterBar
              end={
                <SegmentedControl
                  ariaLabel="Lọc trạng thái công tắc mã quyền"
                  value={permActive}
                  options={[
                    { value: '', label: 'Tất cả' },
                    { value: 'true', label: 'Đang bật' },
                    { value: 'false', label: 'Đang tắt' },
                  ]}
                  onChange={setPermActive}
                />
              }
            >
              <SearchBox
                id={searchInputId}
                label="Tìm mã quyền hoặc tên chức năng"
                placeholder="Tìm tên chức năng hoặc mã quyền…"
                value={search}
                className={ksStyles.searchBoxKs}
                onChange={setSearch}
              />

              {hasPermFilters && (
                <button
                  type="button"
                  className={kitStyles.filterResetBtn}
                  onClick={() => {
                    setSearch('');
                    setPermActive('');
                  }}
                >
                  <Icon name="close" size={13} />
                  <span>Xóa lọc</span>
                </button>
              )}
            </FilterBar>

            {permsError != null && permissions.length > 0 && (
              <NoticeBanner
                tone="warn"
                title="Chưa làm mới được danh mục mã quyền"
                action={
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    onClick={() => setPermsReloadTick((t) => t + 1)}
                  >
                    Thử lại
                  </button>
                }
              >
                <span>{errorMessage(permsError)}</span>
              </NoticeBanner>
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
                emptyMessage="Thử đổi phân hệ hoặc đặt lại bộ lọc tìm kiếm / trạng thái."
                emptyAction={
                  hasPermFilters ? (
                    <button
                      type="button"
                      className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                      onClick={() => {
                        setSearch('');
                        setPermActive('');
                      }}
                    >
                      Đặt lại bộ lọc
                    </button>
                  ) : undefined
                }
              />
            ) : (
              <div className={ksStyles.ksPermFrame}>
                <div className={ksStyles.ksPermGrid}>
                  {visiblePermissions.map((perm) => {
                    const label = permissionDisplayLabel(perm.permissionCode);
                    return (
                      <div
                        key={perm.permissionCode}
                        className={`${ksStyles.ksPermItem}${
                          !perm.active ? ` ${ksStyles.ksTileOff}` : ''
                        }${perm.protected ? ` ${ksStyles.ksTileProtected}` : ''}`}
                      >
                        <div className={ksStyles.ksTileInfo}>
                          <div className={ksStyles.ksPermName}>
                            <strong>{label}</strong>
                            {perm.protected && (
                              <span
                                role="img"
                                className={ksStyles.ksLockIcon}
                                title="Mã quyền lõi được bảo vệ, không thể tắt khẩn cấp"
                                aria-label="Mã quyền bảo vệ"
                              >
                                <Icon name="lock" size={12} />
                              </span>
                            )}
                            {moduleFilter === 'ALL' && (
                              <span className={ksStyles.ksModuleChip}>
                                {moduleShortLabel(perm.moduleCode)}
                              </span>
                            )}
                          </div>
                          <span className={ksStyles.ksCode} translate="no">
                            {perm.permissionCode}
                          </span>
                          <span className={ksStyles.ksPermMeta}>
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
                          className={`${ksStyles.switchBtn}${
                            perm.active ? '' : ` ${ksStyles.switchBtnOff}`
                          }`}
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
                  prev.map((p) =>
                    p.permissionCode === res.data.permissionCode ? res.data : p,
                  ),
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
    </>
  );
}
