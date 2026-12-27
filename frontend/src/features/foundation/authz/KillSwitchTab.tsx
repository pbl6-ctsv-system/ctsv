import { isAdminPermissionVisible } from './permissionVisibility.mjs';
import { useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  FilterBar,
  FilterChips,
  NoticeBanner,
  SearchBox,
  SegmentedControl,
  StatePanel,
  StatusTag,
  kitStyles,
  type FilterChip,
} from '../../../shared/ui/kit';
import type { AdminLocation } from './adminLocation';
import { updatePermissionStatus, updateRoleStatus } from './authzAdminApi';
import { ConfirmReasonDialog } from './AuthzAdminComponents';
import {
  extractActiveCatalogModules,
  moduleShortLabel,
  permissionDisplayLabel,
} from './authzAdminModel';
import type {
  PermissionSummaryResponse,
  RoleSummaryResponse,
  SharedAuthzCatalog,
} from './authzAdminTypes';
import ksStyles from './KillSwitchTab.module.css';

type PendingToggle =
  | { kind: 'role'; item: RoleSummaryResponse; nextActive: boolean }
  | { kind: 'permission'; item: PermissionSummaryResponse; nextActive: boolean };

function CatalogHeading({ title, total, off, loading, error, onRetry }: {
  title: string;
  total: number;
  off: number;
  loading: boolean;
  error: unknown;
  onRetry: () => void;
}) {
  return (
    <>
      <div className={ksStyles.ksSectionTitleRow}>
        <h2 className={ksStyles.ksSectionTitle}>{title}</h2>
        <span className={ksStyles.ksSectionMeta}>
          {total > 0 ? `${total - off}/${total} đang bật` : loading ? 'Đang tải…' : error ? 'Lỗi tải' : 'Chưa có dữ liệu'}
        </span>
        {off > 0 && <StatusTag tone="err" label={`${off} đang tắt`} />}
      </div>
      {error != null && total > 0 && (
        <NoticeBanner
          tone="warn"
          title="Chưa làm mới được danh mục"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={onRetry}
            >
              Thử lại
            </button>
          }
        >
          <span>{errorMessage(error)}</span>
        </NoticeBanner>
      )}
    </>
  );
}

function CatalogSwitch({ active, disabled, refreshing, label, onClick }: {
  active: boolean;
  disabled: boolean;
  refreshing: boolean;
  label: string;
  onClick: () => void;
}) {
  return (
    <button
      type="button"
      role="switch"
      aria-checked={active}
      aria-label={label}
      disabled={disabled}
      aria-disabled={disabled || refreshing}
      className={`${ksStyles.switchBtn}${active ? '' : ` ${ksStyles.switchBtnOff}`}`}
      onClick={() => { if (!disabled && !refreshing) onClick(); }}
    >
      <span>{active ? 'Đang bật' : 'Đang tắt'}</span>
      <span className={ksStyles.switchTrack} aria-hidden="true">
        <span className={ksStyles.switchThumb} />
      </span>
    </button>
  );
}

export function KillSwitchTab({
  client,
  catalog,
  location: { params, update },
  isActive = true,
  onHeaderActionsChange,
  onCatalogMutated,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  location: AdminLocation;
  isActive?: boolean;
  onHeaderActionsChange?: (node: ReactNode) => void;
  onCatalogMutated?: () => void;
}) {
  const searchInputId = useId();
  const {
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
  } = catalog;

  const search = params.get('keyword') ?? '';
  const active = params.get('active');
  const permActive = active === 'true' || active === 'false' ? active : '';

  const [pendingToggle, setPendingToggle] = useState<PendingToggle | null>(null);
  const hadDialog = useRef(false);

  useEffect(() => {
    if (!isActive) {
      setPendingToggle(null);
    } else if (hadDialog.current && !pendingToggle && document.activeElement === document.body) {
      // A successful toggle can remove the opener from the filtered list.
      document.getElementById(searchInputId)?.focus();
    }
    hadDialog.current = Boolean(pendingToggle);
  }, [isActive, pendingToggle, searchInputId]);
  const [notice, setNotice] = useState<ReactNode>(null);

  const moduleCodes = useMemo(
    () => extractActiveCatalogModules(permissions.filter((p) => isAdminPermissionVisible(p.permissionCode))),
    [permissions],
  );

  const moduleParam = params.get('moduleCode');
  const moduleFilter = moduleParam && moduleCodes.includes(moduleParam) ? moduleParam : 'ALL';

  const moduleStats = useMemo(() => {
    const map: Record<string, { total: number; off: number }> = {};
    for (const code of moduleCodes) {
      map[code] = { total: 0, off: 0 };
    }
    for (const perm of permissions) {
      if (!isAdminPermissionVisible(perm.permissionCode)) continue;
      const bucket = map[perm.moduleCode] ?? (map[perm.moduleCode] = { total: 0, off: 0 });
      bucket.total += 1;
      if (!perm.active) {
        bucket.off += 1;
      }
    }
    return map;
  }, [moduleCodes, permissions]);

  const totalOffRoles = useMemo(() => roles.filter((r) => !r.active).length, [roles]);
  const totalOffPerms = useMemo(() => permissions.filter((p) => isAdminPermissionVisible(p.permissionCode) && !p.active).length, [permissions]);
  const visiblePermissionTotal = permissions.filter((p) => isAdminPermissionVisible(p.permissionCode)).length;
  const normalizedSearch = search.trim().toLocaleLowerCase('vi');

  const visiblePermissions = useMemo(() => {
    return permissions.filter((perm) => {
      if (!isAdminPermissionVisible(perm.permissionCode)) return false;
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

  const chips: FilterChip[] = [];
  if (normalizedSearch) {
    chips.push({ key: 'keyword', label: `Từ khóa “${search.trim()}”`, onRemove: () => update({ keyword: null }) });
  }
  if (moduleFilter !== 'ALL') {
    chips.push({ key: 'moduleCode', label: moduleShortLabel(moduleFilter), onRemove: () => update({ moduleCode: null }) });
  }
  if (permActive) {
    chips.push({ key: 'active', label: permActive === 'true' ? 'Đang bật' : 'Đang tắt', onRemove: () => update({ active: null }) });
  }

  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    onHeaderActionsChange?.(
      <button
        type="button"
        className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
        disabled={rolesLoading || permsLoading}
        onClick={refreshAll}
      >
        <Icon name="refresh" size={14} /> Tải lại
      </button>,
    );
    return () => onHeaderActionsChange?.(null);
  }, [isActive, onHeaderActionsChange, rolesLoading, permsLoading, refreshAll]);

  return (
    <>
      {notice && (
        <NoticeBanner
          tone="ok"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={() => setNotice(null)}
            >
              Đóng
            </button>
          }
        >
          <strong>{notice}</strong>
        </NoticeBanner>
      )}

      <div className={ksStyles.ksStack}>
        <section className={ksStyles.ksSection} aria-label="Công tắc khẩn cấp vai trò hệ thống">
          <CatalogHeading
            title="Vai trò hệ thống"
            total={roles.length}
            off={totalOffRoles}
            loading={rolesLoading}
            error={rolesError}
            onRetry={refreshRoles}
          />
          {roles.length === 0 ? (
            <StatePanel
              loading={rolesLoading}
              error={rolesError}
              empty={!rolesLoading && !rolesError}
              emptyTitle="Chưa có vai trò hệ thống"
              emptyMessage="Hệ thống chưa khai báo vai trò nào trong danh mục."
              onRetry={refreshRoles}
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
                    <span className={ksStyles.ksMetaText}>
                      {role.assignmentType === 'GAN_TRUC_TIEP'
                        ? 'Cấp trực tiếp'
                        : 'Theo phân công'}
                    </span>
                  </div>
                  <CatalogSwitch
                    active={role.active}
                    disabled={role.protected || rolesError != null}
                    refreshing={rolesLoading}
                    label={`Công tắc vai trò ${role.name} (${role.roleCode})`}
                    onClick={() => setPendingToggle({ kind: 'role', item: role, nextActive: !role.active })}
                  />
                </div>
              ))}
            </div>
          )}
        </section>

        <section className={ksStyles.ksSection} aria-label="Công tắc khẩn cấp danh mục mã quyền">
          <CatalogHeading
            title="Mã quyền theo phân hệ"
            total={visiblePermissionTotal}
            off={totalOffPerms}
            loading={permsLoading}
            error={permsError}
            onRetry={refreshPermissions}
          />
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
                onChange={(value) => update({ active: value || null })}
              />
            }
          >
            <SearchBox
              id={searchInputId}
              label="Tìm mã quyền hoặc tên chức năng"
              placeholder="Tìm tên chức năng hoặc mã quyền…"
              value={search}
              className={ksStyles.searchBoxKs}
              onChange={(value) => update({ keyword: value || null })}
            />
            {moduleCodes.length <= 3 && (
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
                      onClick={() => update({ moduleCode: code })}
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
                  onClick={() => update({ moduleCode: null })}
                >
                  <span>Tất cả</span>
                  <span className={ksStyles.ksTabCount}>{visiblePermissionTotal}</span>
                </button>
              </div>
            )}
            <select
              className={`${kitStyles.filterSelect} ${ksStyles.ksModuleSelect}`}
              aria-label="Phân hệ mã quyền"
              value={moduleFilter}
              onChange={(event) => update({ moduleCode: event.currentTarget.value === 'ALL' ? null : event.currentTarget.value })}
            >
              <option value="ALL">Tất cả phân hệ ({visiblePermissionTotal})</option>
              {moduleCodes.map((code) => (
                <option key={code} value={code}>
                  {moduleShortLabel(code)} ({moduleStats[code].total}{moduleStats[code].off ? ` · ${moduleStats[code].off} tắt` : ''})
                </option>
              ))}
            </select>
          </FilterBar>
          <FilterChips chips={chips} onClear={() => update({ keyword: null, active: null, moduleCode: null })} />

          {permissions.length === 0 && (permsLoading || permsError) ? (
            <StatePanel
              loading={permsLoading}
              error={permsError}
              onRetry={refreshPermissions}
            />
          ) : visiblePermissions.length === 0 ? (
            <StatePanel
              empty
              emptyTitle={chips.length ? 'Không có mã quyền phù hợp' : 'Chưa có mã quyền'}
              emptyMessage={chips.length ? 'Thử đổi phân hệ, trạng thái hoặc từ khóa.' : 'Hệ thống chưa khai báo mã quyền nào.'}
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

                      <CatalogSwitch
                        active={perm.active}
                        disabled={perm.protected || permsError != null}
                        refreshing={permsLoading}
                        label={`Công tắc mã quyền ${perm.permissionCode} (${label})`}
                        onClick={() => setPendingToggle({ kind: 'permission', item: perm, nextActive: !perm.active })}
                      />
                    </div>
                  );
                })}
              </div>
            </div>
          )}
        </section>
      </div>

      {isActive && pendingToggle && (
        <ConfirmReasonDialog
          title={
            pendingToggle.kind === 'role'
              ? `${pendingToggle.nextActive ? 'Bật lại' : 'Tắt khẩn cấp'} vai trò ${pendingToggle.item.name}`
              : `${pendingToggle.nextActive ? 'Bật lại' : 'Tắt khẩn cấp'} quyền ${permissionDisplayLabel(pendingToggle.item.permissionCode)}`
          }
          description={
            <>
              {pendingToggle.kind === 'permission' && (
                <span className={ksStyles.ksCode} translate="no">{pendingToggle.item.permissionCode}</span>
              )}
              <span>{pendingToggle.nextActive
                ? 'Quyền có hiệu lực trở lại từ yêu cầu tiếp theo của mọi người dùng đủ điều kiện.'
                : 'Thao tác này chặn quyền trên toàn hệ thống từ yêu cầu tiếp theo, không làm mất bảng phân công các đợt và không buộc người dùng đăng xuất.'}</span>
            </>
          }
          confirmLabel={pendingToggle.nextActive ? 'Xác nhận bật lại' : 'Xác nhận tắt khẩn cấp'}
          confirmVariant={pendingToggle.nextActive ? 'primary' : 'danger'}
          onConfirm={async (reasonText) => {
            const generation = client.sessionGeneration();
            if (pendingToggle.kind === 'role') {
              const res = await updateRoleStatus(
                client,
                pendingToggle.item.roleCode,
                pendingToggle.item.etag,
                pendingToggle.nextActive,
                reasonText,
              );
              if (generation !== client.sessionGeneration()) return;
              patchRole(res.data);
              setNotice(
                `Đã ${res.data.active ? 'bật lại' : 'tắt khẩn cấp'} vai trò ${res.data.name}.`,
              );
            } else {
              const res = await updatePermissionStatus(
                client,
                pendingToggle.item.permissionCode,
                pendingToggle.item.etag,
                pendingToggle.nextActive,
                reasonText,
              );
              if (generation !== client.sessionGeneration()) return;
              patchPermission(res.data);
              setNotice(
                <span translate="no">Đã {res.data.active ? 'bật lại' : 'tắt khẩn cấp'} mã quyền {res.data.permissionCode}.</span>,
              );
            }
            setPendingToggle(null);
            refreshAll();
            onCatalogMutated?.();
          }}
          onReloadConflict={refreshAll}
          onClose={() => setPendingToggle(null)}
        />
      )}
    </>
  );
}
