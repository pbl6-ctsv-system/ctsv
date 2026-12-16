import { useCallback, useEffect, useLayoutEffect, useMemo, useRef, useState, type ReactNode } from 'react';
import { systemAccountUrl } from '../../../shared/authz/adminPaths.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import { NoticeBanner, SegmentedControl, SideInspector, StatePanel, kitStyles } from '../../../shared/ui/kit';
import { pageNumber, pageSize, type AdminLocation } from './adminLocation';
import type { EntityWithEtag } from './authzAdminApi';
import { displayIdentityName, isAuthzUserId, moduleLabel, type GrantView } from './authzAdminModel';
import type {
  GrantDetailResponse, GrantStatus, GrantSummaryResponse, IdentitySummaryResponse, SharedAuthzCatalog,
} from './authzAdminTypes';
import { CreateGrantModal } from './CreateGrantModal';
import { GrantDetailModal, type GrantAction } from './GrantDetailModal';
import { GrantDirectory } from './GrantDirectory';
import { GrantInspector } from './GrantInspector';
import { PeopleDirectory, PeopleTable } from './PeopleDirectory';
import { UserInspector } from './UserInspector';
import { useGrantSelection, useGrantTarget } from './useGrantSelection';
import { useUserInspection } from './useUserInspection';
import edStyles from './AuthzAdminEditorial.module.css';

function readId(params: URLSearchParams, name: string) {
  const values = params.getAll(name);
  return values.length === 1 && isAuthzUserId(values[0]) ? values[0] : '';
}

type CreateIntent = { recipient: IdentitySummaryResponse | null; fixed: boolean };

export function GrantsTab({
  location, peopleLocation, directoryLocation,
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
  location: AdminLocation;
  peopleLocation?: AdminLocation;
  directoryLocation?: AdminLocation;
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
  const byPerson = view === 'people';
  const { params, update } = location;
  const filterUserId = linkedUserId || readId(params, 'filterUser');
  const target = useGrantTarget(client, filterUserId, isActive && !byPerson, grantDetailVersion);
  const targetUser = target.user;
  const effectiveUserId = byPerson && linkedUserId ? linkedUserId : readId(params, 'person');
  const inspectedGrantId = readId(params, 'grantId');
  const userPage = pageNumber(params.get('userPage'));
  const userSize = pageSize(params.get('userSize'));
  const status = params.get('userStatus');
  const userStatus: GrantStatus = status === 'SCHEDULED' || status === 'ENDED' ? status : 'ACTIVE';
  const { grant: inspectedGrant, setPreview, detail: inspectorDetail, loading: inspectorLoading,
    error: inspectorError, retry: retryInspector } = useGrantSelection(client, inspectedGrantId, grantDetailVersion, isActive, effectiveUserId || linkedUserId || '');
  const [permissionSummaryOpen, setPermissionSummaryOpen] = useState(false);
  const personOpener = useRef<HTMLButtonElement | null>(null);
  const returnGrantId = useRef<string | null>(null);
  const inspection = useUserInspection(client, effectiveUserId, userPage, grantDetailVersion, userStatus, isActive, userSize);
  const shownPerson = inspection?.data;
  const userGrantPages = inspection?.grants?.page.totalPages;
  const independentId = onOpenUsers && !returnToAccount && inspectedGrant && !effectiveUserId
    && inspectedGrant.userId !== targetUser?.userId ? inspectedGrant.userId : '';
  const accountTarget = useGrantTarget(client, independentId, isActive, grantDetailVersion);
  const accountOwner = inspectedGrant && !effectiveUserId
    ? (independentId ? accountTarget.user : targetUser)
    : shownPerson;
  const accountIds = onOpenUsers ? accountOwner?.accountIds : undefined;
  const accountLink = useMemo(() => {
    const destinations = returnToAccount ? [returnToAccount] : accountIds?.map(systemAccountUrl) ?? [];
    if (!destinations.length) return null;
    return destinations.map((href, index) => (
      <a key={href} className={kitStyles.rowTriggerBtn} href={href} onClick={(event) => {
        if (event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey) {
          event.preventDefault();
          onNavigate(href);
        }
      }}>{returnToAccount ? 'Quay lại tài khoản' : destinations.length > 1 ? 'Tài khoản ' + (index + 1) : 'Xem tài khoản'}</a>
    ));
  }, [accountIds, onNavigate, returnToAccount]);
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
  const [banner, setBanner] = useState<{
    tone: 'ok' | 'info' | 'warn';
    title: string;
    detail?: string;
    grantId?: string;
  } | null>(null);

  useEffect(() => {
    if (isActive && userGrantPages != null && userPage > 0 && userPage >= userGrantPages) {
      update({ userPage: Math.max(0, userGrantPages - 1) });
    }
  }, [isActive, userGrantPages, userPage, update]);

  const previousScope = useRef(location);
  useLayoutEffect(() => {
    // A confirmed history traversal must also discard the dialog tied to the old URL.
    if (!isActive || previousScope.current !== location) {
      closeCreate();
      setDetail(null);
    }
    previousScope.current = location;
  }, [isActive, location, closeCreate]);
  useLayoutEffect(() => { setPermissionSummaryOpen(false); }, [effectiveUserId]);

  const closeInspector = useCallback(() => {
    const opener = personOpener.current;
    personOpener.current = null;
    returnGrantId.current = null;
    update({ person: null, grantId: null, userPage: null, userStatus: null, userSize: null }, true);
    if (opener) requestAnimationFrame(() => {
      if (opener.isConnected && !opener.closest('[inert]')) opener.focus();
    });
  }, [update]);

  useEffect(() => {
    if (!grantLink || !isActive) return;
    setDetail({ grantId: grantLink.grantId, action: 'view' });
    onGrantLinkApplied();
  }, [grantLink, isActive, onGrantLinkApplied]);

  const showPerson = useCallback((userId: string) => {
    if (effectiveUserId !== userId) {
      const trigger = document.activeElement;
      personOpener.current = trigger instanceof HTMLButtonElement && !trigger.closest('aside') ? trigger : null;
      returnGrantId.current = null;
      update({ person: userId, grantId: null, userPage: null, userStatus: null, userSize: null }, true);
    } else if (inspectedGrantId) update({ grantId: null }, true);
  }, [effectiveUserId, inspectedGrantId, update]);

  const openPersonGrant = useCallback((grant: GrantSummaryResponse) => {
    returnGrantId.current = grant.grantId;
    setPreview(grant);
    update({ grantId: grant.grantId }, true);
  }, [setPreview, update]);

  const restoreGrantFocus = useCallback((section: HTMLElement) => {
    const grantId = returnGrantId.current;
    if (!grantId) return;
    returnGrantId.current = null;
    const trigger = section.querySelector<HTMLButtonElement>(`[data-grant-id="${CSS.escape(grantId)}"]`);
    const activeTab = section.querySelector<HTMLElement>('[role="tab"][aria-selected="true"]');
    (trigger?.getClientRects().length ? trigger : activeTab)?.focus();
  }, []);

  function selectGrant(grant: GrantSummaryResponse) {
    personOpener.current = null;
    returnGrantId.current = null;
    setPreview(grant);
    update({ person: null, userPage: null, userSize: null, userStatus: null,
      grantId: inspectedGrantId === grant.grantId ? null : grant.grantId }, true);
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
          'Bản cấp cũ vẫn giữ các ngoại lệ chặn trước đó. Mở chi tiết nếu cần chỉnh sửa riêng.',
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
      update({ person: byPerson && linkedUserId ? null : created.userId, grantId: null,
        userStatus: created.effectiveBreakdown.grantStatus, userPage: null }, effectiveUserId !== created.userId);
    }
  }

  // Publish Tab 1 header actions to shared AuthzAdminPage shell only while active
  useLayoutEffect(() => {
    if (!isActive) {
      return;
    }
    if (effectiveUserId || inspectedGrantId || (byPerson && linkedUserId)) {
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
  }, [isActive, onHeaderActionsChange, byPerson, effectiveUserId, inspectedGrantId, linkedUserId, targetUser, openCreate]);

  useLayoutEffect(() => {
    if (!isActive) return;
    if (inspectedGrantId && !inspectedGrant) {
      onInspectorChange?.(
        <SideInspector title="Chi tiết lượt cấp" ariaLabel="Chi tiết lượt cấp" focusKey={inspectedGrantId}
          loading={inspectorLoading} error={inspectorError} onRetry={retryInspector}
          onClose={() => update({ grantId: null }, true)}>{null}</SideInspector>,
      );
      return () => onInspectorChange?.(null);
    }
    if (!inspectedGrant && effectiveUserId) {
      onInspectorChange?.(
        <UserInspector
          key={effectiveUserId}
          inspection={inspection}
          summaryOpen={permissionSummaryOpen}
          onSummaryToggle={setPermissionSummaryOpen}
          onPage={(next) => update({ userPage: next || null })}
          size={userSize}
          onSizeChange={(next) => update({ userSize: next, userPage: null })}
          onShowHistory={onShowHistory}
          onEditGrant={(grant, action) => setDetail({ grantId: grant.grantId, action })}
          onStatusChange={(nextStatus) => {
            if (nextStatus !== userStatus) {
              update({ userStatus: nextStatus, userPage: null });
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
        onRetry={retryInspector}
        onClose={effectiveUserId === inspectedGrant.userId ? () => update({ grantId: null }, true) : closeInspector}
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
    inspectedGrantId,
    update,
    userSize,
    retryInspector,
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

  const viewControl = (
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
    </div>
  );

  return (
    <>
      {byPerson && linkedUserId && viewControl}
      {!effectiveUserId && !inspectedGrant && accountLink}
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

      {peopleLocation && (
        <div className={edStyles.directory} hidden={!byPerson || !!linkedUserId}>
          <PeopleDirectory viewControl={viewControl} client={client} canManageUsers={!!onOpenUsers} isActive={isActive && byPerson && !linkedUserId}
            catalog={catalog} onRequestCatalog={onRequestCatalog} version={grantDetailVersion}
            location={peopleLocation} selectedUserId={effectiveUserId} onSelect={showPerson} />
        </div>
      )}
      {byPerson && linkedUserId && shownPerson && (
        <PeopleTable people={[shownPerson]} selectedUserId={effectiveUserId} onSelect={showPerson} />
      )}
      {directoryLocation && (
        <div className={edStyles.directory} hidden={byPerson}>
          <StatePanel error={target.error} onRetry={target.retry} />
          <GrantDirectory viewControl={viewControl} client={client} location={directoryLocation} isActive={isActive && !byPerson}
            catalog={catalog} onRequestCatalog={onRequestCatalog} version={grantDetailVersion}
            selectedGrantId={inspectedGrantId} selectedUserId={effectiveUserId}
            onGrant={selectGrant} onPerson={showPerson} onOpenUsers={onOpenUsers}
            linked={!!linkedUserId} filterUserId={filterUserId} filterUser={targetUser} onPick={target.select} />
        </div>
      )}

      {isActive && createIntent && (byPerson || !linkedUserId || targetUser?.active) && (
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
