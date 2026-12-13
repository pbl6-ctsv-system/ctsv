import { useCallback, useEffect, useId, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable,
  FilterBar,
  NoticeBanner,
  PaginationBar,
  SearchBox,
  SegmentedControl,
  StatePanel,
  StatusTag,
  kitStyles,
  type StatusTagTone,
} from '../../../shared/ui/kit';
import { getGrant, listGrants } from './authzAdminApi';
import { UserPicker } from './AuthzAdminComponents';
import {
  GRANT_STATUS_LABELS,
  displayIdentityName,
  extractActiveCatalogModules,
  formatViDateTime,
  moduleLabel,
} from './authzAdminModel';
import type {
  GrantDetailResponse,
  GrantStatus,
  GrantSummaryResponse,
  IdentitySummaryResponse,
  OffsetPage,
  SharedAuthzCatalog,
} from './authzAdminTypes';
import { CreateGrantModal } from './CreateGrantModal';
import { GrantDetailModal, type GrantAction } from './GrantDetailModal';
import { GrantInspector } from './GrantInspector';
import { IdentityDirectoryModal } from './IdentityDirectoryModal';
import { UserInspector, useUserInspection } from './UserInspector';
import edStyles from './AuthzAdminEditorial.module.css';

function grantStatusTone(status: GrantStatus): StatusTagTone {
  return status === 'ACTIVE' ? 'ok' : status === 'SCHEDULED' ? 'warn' : 'muted';
}

export function GrantsTab({
  client,
  catalog,
  isActive = true,
  grantDetailVersion = 0,
  grantLink,
  onShowHistory,
  canManageAuth,
  initialActivateAccountId,
  onConsumeActivateAccountId,
  onNavigateAuthAccounts,
  onHeaderActionsChange,
  onInspectorChange,
  onAuditMutated,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  isActive?: boolean;
  grantDetailVersion?: number;
  grantLink: { grantId: string } | null;
  onShowHistory: (grantId: string) => void;
  canManageAuth: boolean;
  initialActivateAccountId?: string;
  onConsumeActivateAccountId?: () => void;
  onNavigateAuthAccounts?: () => void;
  onHeaderActionsChange?: (node: ReactNode) => void;
  onInspectorChange?: (node: ReactNode) => void;
  onAuditMutated?: () => void;
}) {
  const roleFilterId = useId();
  const moduleFilterId = useId();
  const keywordFilterId = useId();

  const { roles, permissions: catalogPermissions, rolesError } = catalog;

  const [filterUser, setFilterUser] = useState<IdentitySummaryResponse | null>(null);
  const [showUserFilter, setShowUserFilter] = useState(false);
  const [roleCode, setRoleCode] = useState('');
  const [moduleCode, setModuleCode] = useState('');
  const [status, setStatus] = useState('');
  const [keyword, setKeyword] = useState('');
  const debouncedKeyword = useDebouncedValue(keyword, 250);
  const [size, setSize] = useState(20);
  const [pageNum, setPageNum] = useState(0);

  const [items, setItems] = useState<GrantSummaryResponse[]>([]);
  const [pageInfo, setPageInfo] = useState<OffsetPage>({
    number: 0,
    size: 20,
    totalElements: 0,
    totalPages: 1,
  });
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [reloadTick, setReloadTick] = useState(0);

  // On-Demand Right Inspector (default CLOSED; lazy-loads getGrant strictly on row click)
  const [inspectedGrant, setInspectedGrant] = useState<GrantSummaryResponse | null>(null);
  const [inspectorDetail, setInspectorDetail] = useState<GrantDetailResponse | null>(null);
  const [inspectorLoading, setInspectorLoading] = useState(false);
  const [inspectorError, setInspectorError] = useState<unknown>(null);
  const [inspectorTick, setInspectorTick] = useState(0);
  const lastGrantDetailVersionRef = useRef(grantDetailVersion);

  // Write modals (preserve 100% existing ETag / Idempotency-Key / reason logic)
  const [showCreate, setShowCreate] = useState(false);
  const [createInitialUser, setCreateInitialUser] = useState<Omit<IdentitySummaryResponse, 'accountIds' | 'etag'> | null>(null);
  const [detail, setDetail] = useState<{ grantId: string; action: GrantAction } | null>(null);
  const [effectiveUserId, setEffectiveUserId] = useState<string>('');
  const [userPage, setUserPage] = useState(0);
  const inspection = useUserInspection(client, effectiveUserId, userPage, inspectorTick);
  const [showIdentityModal, setShowIdentityModal] = useState<boolean>(
    () => Boolean(initialActivateAccountId),
  );
  const [banner, setBanner] = useState<{
    tone: 'ok' | 'info' | 'warn';
    title: string;
    detail?: string;
    grantId?: string;
  } | null>(null);

  useEffect(() => {
    if (initialActivateAccountId) {
      setShowIdentityModal(true);
    }
  }, [initialActivateAccountId]);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    listGrants(
      client,
      {
        userId: filterUser?.userId,
        roleCode: roleCode || undefined,
        moduleCode: moduleCode || undefined,
        status: status || undefined,
        keyword: debouncedKeyword.trim() || undefined,
        page: pageNum,
        size,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          if (res.items.length === 0 && pageNum > 0 && res.page.totalPages > 0) {
            setPageNum(Math.max(0, res.page.totalPages - 1));
            return;
          }
          setItems(res.items);
          setPageInfo(res.page);
          setInspectedGrant((prev) => {
            if (!prev) return null;
            return res.items.find((g) => g.grantId === prev.grantId) ?? prev;
          });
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
  }, [client, filterUser, roleCode, moduleCode, status, debouncedKeyword, pageNum, size, reloadTick]);

  useEffect(() => {
    if (!isActive) {
      setShowCreate(false);
      setCreateInitialUser(null);
      setDetail(null);
      setShowIdentityModal(false);
      return;
    }
    if (grantDetailVersion !== lastGrantDetailVersionRef.current) {
      lastGrantDetailVersionRef.current = grantDetailVersion;
      if (inspectedGrant || effectiveUserId) {
        setInspectorTick((t) => t + 1);
      }
    }
  }, [isActive, grantDetailVersion, inspectedGrant, effectiveUserId]);

  // Lazy-load full grant detail strictly when a row is selected; reset stale detail immediately
  useEffect(() => {
    if (!inspectedGrant) {
      setInspectorDetail(null);
      setInspectorError(null);
      setInspectorLoading(false);
      return;
    }
    const controller = new AbortController();
    setInspectorDetail(null);
    setInspectorLoading(true);
    setInspectorError(null);
    getGrant(client, inspectedGrant.grantId, controller.signal)
      .then((res) => {
        if (!controller.signal.aborted) {
          setInspectorDetail(res.data);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setInspectorDetail(null);
          setInspectorError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setInspectorLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, inspectedGrant?.grantId, inspectorTick]);

  const directRoles = useMemo(
    () => roles.filter((r) => r.assignmentType === 'GAN_TRUC_TIEP'),
    [roles],
  );
  const activeCatalogModules = useMemo(
    () => extractActiveCatalogModules(catalogPermissions),
    [catalogPermissions],
  );
  const filterModuleOptions = useMemo(() => {
    if (moduleCode && !activeCatalogModules.includes(moduleCode)) {
      return [...activeCatalogModules, moduleCode];
    }
    return activeCatalogModules;
  }, [activeCatalogModules, moduleCode]);

  const hasActiveFilters = Boolean(
    filterUser || roleCode || moduleCode || status || keyword.trim(),
  );

  const reload = useCallback(() => {
    setReloadTick((t) => t + 1);
    setInspectorTick((t) => t + 1);
  }, []);

  const handleGrantMutated = useCallback(() => {
    reload();
    onAuditMutated?.();
  }, [reload, onAuditMutated]);

  const closeInspector = useCallback(() => {
    setInspectedGrant(null);
    setEffectiveUserId('');
  }, []);

  useEffect(() => {
    if (!grantLink) return;
    closeInspector();
    setDetail({ grantId: grantLink.grantId, action: 'view' });
  }, [grantLink, closeInspector]);

  function showPerson(userId: string) {
    setInspectedGrant(null);
    setUserPage(0);
    setEffectiveUserId((current) => current === userId ? '' : userId);
  }

  function handleSelectGrantRow(grant: GrantSummaryResponse) {
    setEffectiveUserId('');
    setInspectedGrant((prev) => (prev?.grantId === grant.grantId ? null : grant));
  }

  function handleClearFilters() {
    setFilterUser(null);
    setShowUserFilter(false);
    setRoleCode('');
    setModuleCode('');
    setStatus('');
    setKeyword('');
    setPageNum(0);
  }

  function handleCreatedGrant(created: GrantDetailResponse) {
    setShowCreate(false);
    setCreateInitialUser(null);
    if (created.reused) {
      setBanner({
        tone: 'warn',
        title: `Đã dùng lại bản cấp quyền hiện có #${created.grantId} (khớp nguyên 2 mốc thời gian)`,
        detail:
          'Bản cấp cũ được giữ nguyên trạng cùng các mục bỏ tích (DENY) trước đó. Mở chi tiết nếu cần chỉnh sửa riêng.',
        grantId: created.grantId,
      });
    } else {
      setBanner({
        tone: 'ok',
        title: `Đã cấp quyền ${created.roleName} (${moduleLabel(created.moduleCode)}) cho ${displayIdentityName(created.fullName, created.email, created.userId)}.`,
        grantId: created.grantId,
      });
    }
    handleGrantMutated();
  }

  // Publish Tab 1 header actions to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    onHeaderActionsChange?.(
      <>
        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
          onClick={() => setShowIdentityModal(true)}
        >
          Kích hoạt CTSV
        </button>
        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
          disabled={directRoles.length === 0}
          onClick={() => {
            setCreateInitialUser(filterUser?.active ? filterUser : null);
            setShowCreate(true);
          }}
        >
          <Icon name="plus" size={15} /> Cấp quyền mới
        </button>
      </>,
    );
    return () => onHeaderActionsChange?.(null);
  }, [isActive, onHeaderActionsChange, directRoles.length, filterUser]);

  // Publish On-Demand Right Inspector to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    if (effectiveUserId) {
      onInspectorChange?.(
        <UserInspector
          key={effectiveUserId}
          inspection={inspection}
          onPage={setUserPage}
          onRetry={() => setInspectorTick((t) => t + 1)}
          userId={effectiveUserId}
          onClose={closeInspector}
          onGrant={handleSelectGrantRow}
          onCreate={(user) => {
            setCreateInitialUser(user);
            setShowCreate(true);
          }}
        />,
      );
      return () => onInspectorChange?.(null);
    }
    if (!inspectedGrant) {
      onInspectorChange?.(null);
      return;
    }
    onInspectorChange?.(
      <GrantInspector
        key={inspectedGrant.grantId}
        client={client}
        onChanged={(title) => {
          setBanner({ tone: 'ok', title });
          handleGrantMutated();
        }}
        grant={inspectedGrant}
        detail={inspectorDetail}
        loading={inspectorLoading}
        error={inspectorError}
        onRetry={() => setInspectorTick((t) => t + 1)}
        onClose={closeInspector}
        onOpenDetail={(action) => setDetail({ grantId: inspectedGrant.grantId, action })}
        onOpenEffective={showPerson}
        onShowHistory={onShowHistory}
      />,
    );
    return () => onInspectorChange?.(null);
  }, [
    isActive,
    onInspectorChange,
    inspectedGrant,
    client,
    effectiveUserId,
    inspection,
    onShowHistory,
    handleGrantMutated,
    inspectorDetail,
    inspectorLoading,
    inspectorError,
    closeInspector,
  ]);

  return (
    <>
      {rolesError != null && (
        <NoticeBanner
          tone="err"
          title="Chưa tải được danh mục vai trò cố định"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={catalog.refreshAll}
            >
              Thử lại
            </button>
          }
        >
          <span>{errorMessage(rolesError)}</span>
        </NoticeBanner>
      )}

      {banner && (
        <NoticeBanner
          tone={banner.tone}
          title={banner.title}
          action={
            <>
              {banner.grantId && (
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                  onClick={() => setDetail({ grantId: banner.grantId!, action: 'view' })}
                >
                  Xem chi tiết #{banner.grantId}
                </button>
              )}
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                onClick={() => setBanner(null)}
              >
                Đóng
              </button>
            </>
          }
        >
          {banner.detail && <span>{banner.detail}</span>}
        </NoticeBanner>
      )}

      <FilterBar
        end={
          <SegmentedControl
            ariaLabel="Lọc nhanh theo trạng thái hiệu lực"
            value={status}
            options={[
              { value: '', label: 'Tất cả' },
              { value: 'ACTIVE', label: 'Đang hiệu lực' },
              { value: 'SCHEDULED', label: 'Hẹn giờ' },
              { value: 'ENDED', label: 'Đã kết thúc' },
            ]}
            onChange={(nextStatus) => {
              setStatus(nextStatus);
              setPageNum(0);
            }}
          />
        }
      >
        <SearchBox
          id={keywordFilterId}
          label="Tìm nhanh cán bộ"
          value={keyword}
          placeholder="Tìm họ tên hoặc email…"
          className={edStyles.searchBoxGrants}
          onChange={(nextValue) => {
            setKeyword(nextValue);
            setPageNum(0);
          }}
        />

        <label htmlFor={moduleFilterId} className={kitStyles.srOnly}>
          Phân hệ
        </label>
        <select
          id={moduleFilterId}
          className={`${kitStyles.filterSelect}${
            moduleCode ? ` ${kitStyles.filterSelectActive}` : ''
          }`}
          value={moduleCode}
          onChange={(e) => {
            setModuleCode(e.currentTarget.value);
            setPageNum(0);
          }}
        >
          <option value="">Tất cả phân hệ</option>
          {filterModuleOptions.map((code) => (
            <option key={code} value={code}>
              {moduleLabel(code)}
            </option>
          ))}
        </select>

        <label htmlFor={roleFilterId} className={kitStyles.srOnly}>
          Vai trò cố định
        </label>
        <select
          id={roleFilterId}
          className={`${kitStyles.filterSelect}${
            roleCode ? ` ${kitStyles.filterSelectActive}` : ''
          }`}
          value={roleCode}
          onChange={(e) => {
            setRoleCode(e.currentTarget.value);
            setPageNum(0);
          }}
        >
          <option value="">Tất cả vai trò</option>
          {directRoles.map((r) => (
            <option key={r.roleCode} value={r.roleCode}>
              {r.name}
            </option>
          ))}
        </select>

        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnSecondary}${
            showUserFilter || filterUser ? ` ${kitStyles.filterTriggerActive}` : ''
          }`}
          aria-expanded={showUserFilter}
          onClick={() => setShowUserFilter((prev) => !prev)}
        >
          <Icon name="users" size={14} />
          <span>Lọc theo người</span>
          {filterUser && <span className={kitStyles.filterBadgeCount}>1</span>}
        </button>

        {hasActiveFilters && (
          <button
            type="button"
            className={kitStyles.filterResetBtn}
            onClick={handleClearFilters}
          >
            <Icon name="close" size={13} />
            <span>Xóa lọc</span>
          </button>
        )}
      </FilterBar>

      {showUserFilter && (
        <div className={edStyles.advancedDrawer}>
          <UserPicker
            client={client}
            label="Lọc theo người dùng"
            reloadTick={reloadTick}
            compact
            selected={filterUser}
            onSelect={(u) => {
              setFilterUser(u);
              setPageNum(0);
            }}
            onOpenIdentityDirectory={() => setShowIdentityModal(true)}
          />
          {filterUser && (
            <div className={edStyles.advancedToggleRow}>
              <span className={edStyles.filterChipActive}>
                Đang lọc: {displayIdentityName(filterUser.fullName, filterUser.email, filterUser.userId)}
              </span>
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                onClick={() => showPerson(filterUser.userId)}
              >
                Xem quyền trực tiếp
              </button>
            </div>
          )}
        </div>
      )}

      <StatePanel
        loading={loading && items.length === 0}
        error={error}
        empty={!loading && !error && items.length === 0}
        emptyTitle={hasActiveFilters ? 'Chưa có bản cấp quyền phù hợp' : 'Chưa có bản cấp quyền nào'}
        emptyMessage={
          hasActiveFilters
            ? 'Không tìm thấy bản cấp quyền cố định toàn trường nào khớp bộ lọc hiện tại.'
            : 'Hệ thống chưa ghi nhận bản cấp quyền cố định toàn trường nào. Bấm "Cấp quyền mới" để bắt đầu.'
        }
        emptyAction={
          hasActiveFilters ? (
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
              onClick={handleClearFilters}
            >
              Xóa bộ lọc
            </button>
          ) : (
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
              disabled={directRoles.length === 0}
              onClick={() => setShowCreate(true)}
            >
              Cấp quyền mới
            </button>
          )
        }
        onRetry={reload}
      />

      {!error && items.length > 0 && (
        <>
          <DataTable ariaLabel="Danh sách bản cấp quyền cố định toàn trường" busy={loading}>
            <thead>
              <tr>
                <th scope="col">Người dùng</th>
                <th scope="col">Vai trò &amp; Phân hệ</th>
                <th scope="col">Thời hạn hiệu lực</th>
                <th scope="col">Trạng thái</th>
                <th scope="col" className={kitStyles.textRight}>
                  Ngoại lệ
                </th>
              </tr>
            </thead>
            <tbody>
              {items.map((grant) => {
                const primaryName = displayIdentityName(
                  grant.fullName,
                  grant.email,
                  grant.userId,
                );
                const subEmail =
                  grant.email && grant.email.trim() !== primaryName
                    ? grant.email.trim()
                    : null;
                const isPerson = effectiveUserId === grant.userId;
                const isSelected = inspectedGrant?.grantId === grant.grantId;

                return (
                  <tr
                    key={grant.grantId}
                    className={`${kitStyles.tableRowInteractive}${
                      isSelected || isPerson ? ` ${kitStyles.tableRowSelected}` : ''
                    }`}
                    onClick={() => handleSelectGrantRow(grant)}
                  >
                    <td data-label="Người dùng">
                      <div className={edStyles.cellStack}>
                        <button
                          type="button"
                          className={kitStyles.rowTriggerBtn}
                          aria-expanded={isPerson}
                          onClick={(e) => {
                            e.stopPropagation();
                            showPerson(grant.userId);
                          }}
                        >
                          {primaryName}
                        </button>
                        {subEmail && (
                          <span className={edStyles.cellSubMono} translate="no">
                            {subEmail}
                          </span>
                        )}
                      </div>
                    </td>
                    <td data-label="Vai trò & Phân hệ">
                      <div className={edStyles.cellStack}>
                        <span className={edStyles.cellPrimary}>
                          <button
                            type="button"
                            className={kitStyles.rowTriggerBtn}
                            aria-expanded={isSelected}
                            onClick={(e) => {
                              e.stopPropagation();
                              handleSelectGrantRow(grant);
                            }}
                          >
                            {grant.roleName}
                          </button>
                          <span className={edStyles.moduleChip} translate="no">
                            {grant.moduleCode}
                          </span>
                        </span>
                        <span className={edStyles.cellSub}>
                          {moduleLabel(grant.moduleCode)}
                        </span>
                      </div>
                    </td>
                    <td data-label="Hiệu lực">
                      <div className={edStyles.cellStack}>
                        <span className={edStyles.periodCell}>
                          Từ: {formatViDateTime(grant.effectiveFrom)}
                        </span>
                        <span className={`${edStyles.cellSub} ${kitStyles.tabular}`}>
                          Đến: {formatViDateTime(grant.effectiveTo)}
                        </span>
                      </div>
                    </td>
                    <td data-label="Trạng thái">
                      <StatusTag
                        tone={grantStatusTone(grant.grantStatus)}
                        label={GRANT_STATUS_LABELS[grant.grantStatus] ?? grant.grantStatus}
                      />
                    </td>
                    <td data-label="Ngoại lệ" className={kitStyles.textRight}>
                      {grant.deniedCount > 0 ? (
                        <span className={edStyles.denyCount}>−{grant.deniedCount} quyền</span>
                      ) : (
                        <span className={edStyles.defaultCount}>Theo mẫu</span>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>

          <PaginationBar
            page={pageInfo}
            disabled={loading}
            pageSizeOptions={[20, 50, 100]}
            onPageSizeChange={(nextSize) => {
              setSize(nextSize);
              setPageNum(0);
            }}
            onPageChange={setPageNum}
          />
        </>
      )}

      {isActive && showCreate && (
        <CreateGrantModal
          client={client}
          catalog={catalog}
          initialUser={createInitialUser}
          onSaved={handleCreatedGrant}
          onOpenIdentityDirectory={() => {
            setShowCreate(false);
            setShowIdentityModal(true);
          }}
          onClose={() => {
            setShowCreate(false);
            setCreateInitialUser(null);
          }}
        />
      )}

      {isActive && detail && (
        <GrantDetailModal
          key={detail.grantId}
          client={client}
          grantId={detail.grantId}
          action={detail.action}
          onChanged={handleGrantMutated}
          onClose={() => setDetail(null)}
        />
      )}

      {isActive && showIdentityModal && (
        <IdentityDirectoryModal
          client={client}
          canManageAuth={canManageAuth}
          initialActivateAccountId={initialActivateAccountId}
          onConsumeActivateAccountId={onConsumeActivateAccountId}
          onNavigateAuthAccounts={onNavigateAuthAccounts}
          onIdentityMutated={(identity) => {
            setFilterUser((current) => current?.userId === identity.userId ? identity : current);
            handleGrantMutated();
          }}
          onGrantForUser={(identity) => {
            setShowIdentityModal(false);
            setCreateInitialUser(identity);
            setShowCreate(true);
          }}
          onClose={() => {
            setShowIdentityModal(false);
            onConsumeActivateAccountId?.();
          }}
        />
      )}
    </>
  );
}
