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
import { getGrant, getUserEffectivePermissions, listGrants, type EntityWithEtag } from './authzAdminApi';
import { UserPicker } from './AuthzAdminComponents';
import {
  GRANT_STATUS_LABELS,
  displayIdentityName,
  extractActiveCatalogModules,
  formatViDateTime,
  moduleLabel,
  type GrantView,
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
import { PeopleDirectory, PeopleTable } from './PeopleDirectory';
import { UserInspector } from './UserInspector';
import { useUserInspection } from './useUserInspection';
import edStyles from './AuthzAdminEditorial.module.css';

function grantStatusTone(status: GrantStatus): StatusTagTone {
  return status === 'ACTIVE' ? 'ok' : status === 'SCHEDULED' ? 'warn' : 'muted';
}

type CreateIntent = { recipient: IdentitySummaryResponse | null; fixed: boolean };

export function GrantsTab({
  client,
  catalog,
  onRequestCatalog,
  isActive = true,
  view,
  onViewChange,
  linkedUserId,
  returnToAccount,
  onNavigate,
  onClearLinkedUser,
  grantDetailVersion = 0,
  grantLink,
  onGrantLinkApplied,
  onShowHistory,
  onOpenUsers,
  onHeaderActionsChange,
  onInspectorChange,
  onGrantMutated,
}: {
  client: AuthClient;
  catalog: SharedAuthzCatalog;
  onRequestCatalog: () => void;
  isActive?: boolean;
  view: GrantView;
  onViewChange: (view: GrantView) => void;
  linkedUserId?: string;
  returnToAccount?: string;
  onNavigate: (href: string) => void;
  onClearLinkedUser: () => void;
  grantDetailVersion?: number;
  grantLink: { grantId: string } | null;
  onGrantLinkApplied: () => void;
  onShowHistory: (grantId: string) => void;
  onOpenUsers?: () => void;
  onHeaderActionsChange?: (node: ReactNode) => void;
  onInspectorChange?: (node: ReactNode) => void;
  onGrantMutated: () => void;
}) {
  const roleFilterId = useId();
  const moduleFilterId = useId();
  const keywordFilterId = useId();
  const byPerson = view === 'people';

  const { roles, permissions: catalogPermissions, rolesError } = catalog;

  const [filterUser, setFilterUser] = useState<IdentitySummaryResponse | null>(null);
  const [linkedUser, setLinkedUser] = useState<IdentitySummaryResponse | null>(null);
  const [linkedUserError, setLinkedUserError] = useState<unknown>(null);
  const [linkedUserTick, setLinkedUserTick] = useState(0);
  const targetUser = linkedUserId ? linkedUser : filterUser;
  const filterUserId = linkedUserId || filterUser?.userId;
  const [showUserFilter, setShowUserFilter] = useState(false);
  const [showCatalogFilters, setShowCatalogFilters] = useState(false);
  const [roleCode, setRoleCode] = useState('');
  const [moduleCode, setModuleCode] = useState('');
  const [status, setStatus] = useState('');
  const [keyword, setKeyword] = useState('');
  const debouncedKeyword = useDebouncedValue(keyword.trim(), 250);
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
  const lastListRead = useRef<{ client: AuthClient; key: string } | null>(null);

  // On-Demand Right Inspector (default CLOSED; lazy-loads getGrant strictly on row click)
  const [inspectedGrant, setInspectedGrant] = useState<GrantSummaryResponse | null>(null);
  const [inspectorDetail, setInspectorDetail] = useState<EntityWithEtag<GrantDetailResponse> | null>(null);
  const [inspectorLoading, setInspectorLoading] = useState(false);
  const [inspectorError, setInspectorError] = useState<unknown>(null);
  const [inspectorTick, setInspectorTick] = useState(0);
  const lastDetailRead = useRef<{ client: AuthClient; key: string } | null>(null);
  const inspectedGrantId = inspectedGrant?.grantId;

  // Write modals (preserve 100% existing ETag / Idempotency-Key / reason logic)
  const [createIntent, setCreateIntent] = useState<CreateIntent | null>(null);
  const activeCreate = useRef<CreateIntent | null>(null);
  const openCreate = useCallback((recipient: IdentitySummaryResponse | null = null, fixed = false) => {
    onRequestCatalog();
    const intent = { recipient, fixed };
    activeCreate.current = intent;
    setCreateIntent(intent);
  }, [onRequestCatalog]);
  const closeCreate = useCallback(() => {
    activeCreate.current = null;
    setCreateIntent(null);
  }, []);
  useLayoutEffect(() => () => { activeCreate.current = null; }, []);
  const [detail, setDetail] = useState<{
    grantId: string;
    action: GrantAction;
    initialDetail?: EntityWithEtag<GrantDetailResponse>;
  } | null>(null);
  const [effectiveUserId, setEffectiveUserId] = useState(byPerson ? linkedUserId ?? '' : '');
  const [userPage, setUserPage] = useState(0);
  const [userStatus, setUserStatus] = useState<GrantStatus>('ACTIVE');
  const [permissionSummaryOpen, setPermissionSummaryOpen] = useState(false);
  const personOpener = useRef<HTMLButtonElement | null>(null);
  const returnGrantId = useRef<string | null>(null);
  const inspection = useUserInspection(client, effectiveUserId, userPage, grantDetailVersion, userStatus, isActive);
  const shownPerson = inspection?.data;
  const userGrantPages = inspection?.grants?.page.totalPages;
  const lastView = useRef(view);
  const accountLink = useMemo(() => returnToAccount && (
    <a className={kitStyles.rowTriggerBtn} href={returnToAccount} onClick={(event) => {
      if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
        event.preventDefault();
        onNavigate(returnToAccount);
      }
    }}>Quay lại tài khoản</a>
  ), [onNavigate, returnToAccount]);
  const [banner, setBanner] = useState<{
    tone: 'ok' | 'info' | 'warn';
    title: string;
    detail?: string;
    grantId?: string;
  } | null>(null);

  useEffect(() => {
    if (userGrantPages != null && userPage > 0 && userPage >= userGrantPages) {
      setUserPage(Math.max(0, userGrantPages - 1));
    }
  }, [userGrantPages, userPage]);

  useEffect(() => {
    if (!isActive || !linkedUserId || byPerson) {
      return;
    }
    const controller = new AbortController();
    const { signal } = controller;
    setLinkedUserError(null);
    setLinkedUser(null);
    queueMicrotask(() => {
      if (signal.aborted) return;
      void getUserEffectivePermissions(client, linkedUserId, signal)
        .then((user) => {
          if (!signal.aborted) {
            if (user.userId !== linkedUserId) {
              throw new Error('Thông tin trả về không khớp người dùng đã chọn.');
            }
            setLinkedUser(user);
          }
        })
        .catch((failure) => {
          if (!signal.aborted) {
            setLinkedUserError(failure);
          }
        });
    });
    return () => controller.abort();
  }, [client, linkedUserId, linkedUserTick, byPerson, isActive]);

  useEffect(() => {
    if (!isActive || byPerson || keyword.trim() !== debouncedKeyword) {
      return;
    }
    const key = JSON.stringify([filterUserId, roleCode, moduleCode, status, debouncedKeyword, pageNum, size,
      reloadTick, grantDetailVersion]);
    if (lastListRead.current?.client === client && lastListRead.current.key === key) {
      return;
    }
    lastListRead.current = null;
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    queueMicrotask(() => {
      if (controller.signal.aborted) return;
      void listGrants(
        client,
        {
          userId: filterUserId,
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
            lastListRead.current = { client, key };
            setItems(res.items);
            setPageInfo(res.page);
            setInspectedGrant((prev) => {
              if (!prev) {
                return null;
              }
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
    });
    return () => controller.abort();
  }, [client, filterUserId, roleCode, moduleCode, status, keyword, debouncedKeyword, pageNum, size, reloadTick, byPerson, grantDetailVersion, isActive]);

  useLayoutEffect(() => {
    if (!isActive) {
      closeCreate();
      setDetail(null);
    }
  }, [isActive, closeCreate]);

  // Lazy-load full grant detail strictly when a row is selected; reset stale detail immediately
  useEffect(() => {
    if (!isActive) return;
    if (!inspectedGrantId) {
      lastDetailRead.current = null;
      setInspectorDetail(null);
      setInspectorError(null);
      setInspectorLoading(false);
      return;
    }
    const key = `${inspectedGrantId}/${inspectorTick}/${grantDetailVersion}`;
    if (lastDetailRead.current?.client === client && lastDetailRead.current.key === key) {
      return;
    }
    lastDetailRead.current = null;
    const controller = new AbortController();
    setInspectorDetail(null);
    setInspectorLoading(true);
    setInspectorError(null);
    queueMicrotask(() => {
      if (controller.signal.aborted) return;
      void getGrant(client, inspectedGrantId, controller.signal)
        .then((res) => {
          if (!controller.signal.aborted) {
            if (res.data.grantId !== inspectedGrantId) {
              throw new Error('Lượt cấp trả về không khớp với lượt đã chọn.');
            }
            lastDetailRead.current = { client, key };
            setInspectorDetail(res);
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
    });
    return () => controller.abort();
  }, [client, inspectedGrantId, inspectorTick, grantDetailVersion, isActive]);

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
    filterUserId || roleCode || moduleCode || status || keyword.trim(),
  );

  const closeInspector = useCallback(() => {
    const opener = personOpener.current;
    personOpener.current = null;
    returnGrantId.current = null;
    setInspectedGrant(null);
    setEffectiveUserId('');
    setPermissionSummaryOpen(false);
    if (opener) {
      requestAnimationFrame(() => {
        if (opener.isConnected && !opener.closest('[inert]')) opener.focus();
      });
    }
  }, []);

  useLayoutEffect(() => {
    if (lastView.current !== view) {
      lastView.current = view;
      setInspectedGrant(null);
      setEffectiveUserId(byPerson ? linkedUserId ?? '' : '');
      setUserStatus('ACTIVE');
      setUserPage(0);
      setPermissionSummaryOpen(false);
      personOpener.current = null;
      returnGrantId.current = null;
      closeCreate();
      setDetail(null);
    }
  }, [view, byPerson, linkedUserId, closeCreate]);

  useEffect(() => {
    if (!grantLink) {
      return;
    }
    setInspectedGrant(null);
    setDetail({ grantId: grantLink.grantId, action: 'view' });
    onGrantLinkApplied();
  }, [grantLink, onGrantLinkApplied]);

  const showPerson = useCallback((userId: string) => {
    setInspectedGrant(null);
    if (effectiveUserId !== userId) {
      const trigger = document.activeElement;
      personOpener.current = trigger instanceof HTMLButtonElement && !trigger.closest('aside') ? trigger : null;
      returnGrantId.current = null;
      setUserPage(0);
      setUserStatus('ACTIVE');
      setPermissionSummaryOpen(false);
      setEffectiveUserId(userId);
    }
  }, [effectiveUserId]);

  const openPersonGrant = useCallback((grant: GrantSummaryResponse) => {
    returnGrantId.current = grant.grantId;
    setInspectedGrant(grant);
  }, []);

  const restoreGrantFocus = useCallback((section: HTMLElement) => {
    const grantId = returnGrantId.current;
    if (!grantId) return;
    returnGrantId.current = null;
    const trigger = section.querySelector<HTMLButtonElement>(`[data-grant-id="${CSS.escape(grantId)}"]`);
    const activeTab = section.querySelector<HTMLElement>('[role="tab"][aria-selected="true"]');
    (trigger?.getClientRects().length ? trigger : activeTab)?.focus();
  }, []);

  function handleSelectGrantRow(grant: GrantSummaryResponse) {
    personOpener.current = null;
    returnGrantId.current = null;
    setEffectiveUserId('');
    setPermissionSummaryOpen(false);
    setInspectedGrant((prev) => (prev?.grantId === grant.grantId ? null : grant));
  }

  function handleClearFilters() {
    if (linkedUserId) {
      onClearLinkedUser();
    }
    setFilterUser(null);
    setShowUserFilter(false);
    setShowCatalogFilters(false);
    setRoleCode('');
    setModuleCode('');
    setStatus('');
    setKeyword('');
    setPageNum(0);
  }

  function handleCreatedGrant(created: GrantDetailResponse, intent: CreateIntent) {
    onGrantMutated();
    if (activeCreate.current !== intent) {
      return;
    }
    closeCreate();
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
    if (effectiveUserId === created.userId || byPerson) {
      setInspectedGrant(null);
      if (effectiveUserId !== created.userId) setPermissionSummaryOpen(false);
      setEffectiveUserId(created.userId);
      setUserStatus(created.effectiveBreakdown.grantStatus);
      setUserPage(0);
    }
  }

  // Publish Tab 1 header actions to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    if (byPerson && (effectiveUserId || linkedUserId)) {
      onHeaderActionsChange?.(null);
      return () => onHeaderActionsChange?.(null);
    }
    onHeaderActionsChange?.(
      <>
        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
          disabled={!!linkedUserId && !targetUser?.active}
          onClick={() => openCreate(byPerson ? null : targetUser?.active ? targetUser : null, !!linkedUserId)}
        >
          <Icon name="plus" size={15} /> Cấp quyền mới
        </button>
      </>,
    );
    return () => onHeaderActionsChange?.(null);
  }, [isActive, onHeaderActionsChange, byPerson, effectiveUserId, linkedUserId, targetUser, openCreate]);

  // Publish On-Demand Right Inspector to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    if (!inspectedGrant && effectiveUserId) {
      onInspectorChange?.(
        <UserInspector
          key={effectiveUserId}
          inspection={inspection}
          summaryOpen={permissionSummaryOpen}
          onSummaryToggle={setPermissionSummaryOpen}
          onPage={setUserPage}
          onStatusChange={(nextStatus) => {
            if (nextStatus !== userStatus) {
              setUserStatus(nextStatus);
              setUserPage(0);
            }
          }}
          userId={effectiveUserId}
          onClose={byPerson && linkedUserId ? onClearLinkedUser : closeInspector}
          onGrant={openPersonGrant}
          restoreGrantFocus={restoreGrantFocus}
          returnAction={accountLink}
          onCreate={(user) => openCreate(user, true)}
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
          onGrantMutated();
        }}
        grant={inspectedGrant}
        detail={inspectorDetail?.data ?? null}
        loading={inspectorLoading}
        error={inspectorError}
        onRetry={() => setInspectorTick((t) => t + 1)}
        onClose={effectiveUserId === inspectedGrant.userId ? () => setInspectedGrant(null) : closeInspector}
        onOpenDetail={(action) => setDetail({
          grantId: inspectedGrant.grantId,
          action,
          initialDetail: !inspectorLoading && !inspectorError && inspectorDetail?.data.grantId === inspectedGrant.grantId
            ? inspectorDetail : undefined,
        })}
        onOpenEffective={showPerson}
        fromPerson={effectiveUserId === inspectedGrant.userId}
        returnAction={accountLink}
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
    permissionSummaryOpen,
    openPersonGrant,
    restoreGrantFocus,
    onShowHistory,
    onGrantMutated,
    inspectorDetail,
    inspectorLoading,
    inspectorError,
    closeInspector,
    onClearLinkedUser,
    byPerson,
    linkedUserId,
    showPerson,
    userStatus,
    accountLink,
    openCreate,
  ]);

  return (
    <>
      <div className={edStyles.grantViewBar}>
        <SegmentedControl<GrantView>
          ariaLabel="Cách xem tab cấp quyền"
          options={[
            { value: 'people', label: 'Theo người dùng' },
            { value: 'grants', label: 'Theo lượt cấp' },
          ]}
          value={view}
          onChange={(next) => {
            if (next !== view) onViewChange(next);
          }}
        />
        {!effectiveUserId && !inspectedGrant && accountLink}
      </div>
      {!byPerson && showCatalogFilters && rolesError != null && (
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

      {byPerson && !linkedUserId && (
        <PeopleDirectory client={client} isActive={isActive} selectedUserId={effectiveUserId} onSelect={showPerson} />
      )}
      {byPerson && linkedUserId && shownPerson && (
        <PeopleTable people={[shownPerson]} selectedUserId={effectiveUserId} onSelect={showPerson} />
      )}

      {!byPerson && <>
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
          placeholder="Tìm theo họ tên…"
          className={edStyles.searchBoxGrants}
          onChange={(nextValue) => {
            setKeyword(nextValue);
            setPageNum(0);
          }}
        />

        <button
          type="button"
          className={`${kitStyles.btn} ${kitStyles.btnSecondary}${
            showCatalogFilters || moduleCode || roleCode ? ` ${kitStyles.filterTriggerActive}` : ''
          }`}
          aria-expanded={showCatalogFilters}
          onClick={() => {
            if (!showCatalogFilters) onRequestCatalog();
            setShowCatalogFilters(!showCatalogFilters);
          }}
        >
          Bộ lọc vai trò, phân hệ
        </button>
        {showCatalogFilters && (
          <>
            <label htmlFor={moduleFilterId} className={kitStyles.srOnly}>
              Phân hệ
            </label>
            <select
              id={moduleFilterId}
              disabled={catalog.permsLoading || catalog.permsError != null}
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
              disabled={catalog.rolesLoading || rolesError != null}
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
          </>
        )}

        {!linkedUserId && <button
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
        </button>}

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

      {showCatalogFilters && catalog.permsError != null && (
        <StatePanel error={catalog.permsError} onRetry={catalog.refreshPermissions} />
      )}

      {linkedUserId && (
        <div className={edStyles.advancedDrawer}>
          <div className={edStyles.advancedToggleRow}>
            <span className={edStyles.filterChipActive}>
              Đang lọc: {displayIdentityName(linkedUser?.fullName, linkedUser?.email, linkedUserId)}
            </span>
            {linkedUser && !linkedUser.active && <StatusTag tone="err" label="Danh tính CTSV đã khóa" />}
          </div>
          <StatePanel error={linkedUserError} onRetry={() => setLinkedUserTick((tick) => tick + 1)} />
        </div>
      )}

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
            onOpenIdentityDirectory={onOpenUsers}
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
              onClick={() => openCreate()}
            >
              Cấp quyền mới
            </button>
          )
        }
        onRetry={() => setReloadTick((n) => n + 1)}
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

      </>}

      {isActive && createIntent && (byPerson || !linkedUserId || linkedUser?.active) && (
        <CreateGrantModal
          client={client}
          catalog={catalog}
          initialUser={createIntent.recipient}
          fixedRecipient={createIntent.fixed ? createIntent.recipient ?? undefined : undefined}
          onSaved={(created) => handleCreatedGrant(created, createIntent)}
          onOpenIdentityDirectory={onOpenUsers}
          onClose={closeCreate}
        />
      )}

      {isActive && detail && (
        <GrantDetailModal
          key={`${detail.grantId}/${detail.action}`}
          client={client}
          grantId={detail.grantId}
          action={detail.action}
          initialDetail={detail.initialDetail}
          onChanged={onGrantMutated}
          onClose={() => setDetail(null)}
        />
      )}

    </>
  );
}
