import { useCallback, useEffect, useId, useMemo, useRef, useState, type ReactNode } from 'react';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable,
  EditorialTabs,
  FilterBar,
  NoticeBanner,
  PaginationBar,
  SearchBox,
  SideInspector,
  SplitWorkspace,
  StatePanel,
  StatusTag,
  kitStyles,
  type EditorialTabItem,
  type OffsetPageInfo,
} from '../../../shared/ui/kit';
import { AUTH_API } from '../api/auth-api';
import {
  AccountProfilesModal,
  CreateAccountModal,
  ResetPasswordModal,
  ToggleAccountStatusModal,
} from './AuthAccountModals';
import { AccountRolesModal } from './AuthAccountRolesModal';
import { AuthProfileLinks } from './AuthLoginControls';
import {
  normalizeAccountDetail,
  normalizeRbacCatalog,
  type AuthAccountDetail,
  type AuthAccountSummary,
  type AuthFunctionItem,
  type AuthRbacCatalog,
  type AuthRoleItem,
} from './authAdminModel';
import styles from './AuthAdminPage.module.css';

type AccountModalKind = 'profiles' | 'roles' | 'reset' | 'status' | null;
type RbacTabId = 'roles' | 'functions';

const compactButton = `${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`;

function AuthBranchActions({ label, children }: { label: string; children: ReactNode }) {
  const [open, setOpen] = useState(false);
  const trigger = useRef<HTMLButtonElement>(null);
  const menuId = useId();
  return (
    <div className={styles.branchActions}
      onBlur={(event) => {
        if (!event.currentTarget.contains(event.relatedTarget)) setOpen(false);
      }}
      onKeyDown={(event) => {
        if (event.key === 'Escape' && open) {
          event.stopPropagation();
          setOpen(false);
          trigger.current?.focus();
        }
      }}
    >
      <button type="button" className={styles.branchMore} ref={trigger} aria-label={label}
        aria-expanded={open} aria-controls={menuId} onClick={() => setOpen(!open)}>
        <span aria-hidden="true">⋯</span>
      </button>
      <div id={menuId} className={styles.branchMenu} hidden={!open} onClick={() => {
        setOpen(false);
        trigger.current?.focus();
      }}>
        {children}
      </div>
    </div>
  );
}

function AuthAccessCheck({ account, canWrite, ownAccount, onAction }: {
  account: AuthAccountDetail;
  canWrite: boolean;
  ownAccount: boolean;
  onAction: (action: AccountModalKind) => void;
}) {
  const branchId = useId();
  const [expanded, setExpanded] = useState(!account.active);
  const hasLinks = account.profileLinks.length > 0;

  return (
    <section className={styles.accessCheck} aria-label="Kiểm tra truy cập">
      <h3 className={styles.accessHeading}>
        <button type="button" className={styles.accessToggle} aria-expanded={expanded} aria-controls={branchId}
          onClick={() => setExpanded(!expanded)}>
          <Icon name="shield" size={17} />
          <span>Kiểm tra truy cập</span>
          <Icon name={expanded ? 'chevron-down' : 'chevron'} size={14} />
        </button>
      </h3>
      <div className={styles.accessResult} role="status">
        <StatusTag tone={account.active ? 'ok' : 'err'}
          label={account.active ? 'Đăng nhập đang hoạt động' : 'Đăng nhập đã khóa'} />
      </div>
      <ul className={styles.accessBranches} id={branchId} hidden={!expanded}>
        <li className={styles.accessBranch}>
          <div className={styles.branchContent}>
            <h4 className={styles.branchTitle}>Đăng nhập</h4>
            {!account.active ? (
              <p className={styles.inspectorEmptyText}>Vai trò tạm ngừng hiệu lực do tài khoản bị khóa.</p>
            ) : account.roles.length ? (
              <div className={styles.tagList}>
                {account.roles.map((role) => (
                  <StatusTag key={role.id || role.code} tone={role.active ? 'info' : 'muted'} label={role.name} />
                ))}
              </div>
            ) : <p className={styles.inspectorEmptyText}>Chưa gán vai trò đăng nhập.</p>}
            {!account.active && canWrite && (
              <button type="button" className={styles.checkLink} onClick={() => onAction('status')}>
                Mở khóa tài khoản
              </button>
            )}
          </div>
          {canWrite && (
            <AuthBranchActions label="Thao tác đăng nhập">
              <button type="button" className={styles.branchCommand} onClick={() => onAction('roles')}>
                Quản lý vai trò
              </button>
              <button type="button" className={styles.branchCommand} onClick={() => onAction('reset')}>
                Đặt lại mật khẩu
              </button>
              {account.active && !ownAccount && (
                <button type="button" className={`${styles.branchCommand} ${styles.branchDanger}`}
                  onClick={() => onAction('status')}>
                  Khóa tài khoản
                </button>
              )}
            </AuthBranchActions>
          )}
        </li>
        <li className={styles.accessBranch}>
          <div className={styles.branchContent}>
            <h4 className={styles.branchTitle}>Hồ sơ nguồn</h4>
            {hasLinks ? <AuthProfileLinks account={account} />
              : <p className={styles.inspectorEmptyText}>Chưa liên kết hồ sơ nguồn.</p>}
          </div>
          {canWrite && (
            <AuthBranchActions label="Thao tác hồ sơ liên kết">
              <button type="button" className={styles.branchCommand} onClick={() => onAction('profiles')}>
                Hồ sơ nguồn
              </button>
            </AuthBranchActions>
          )}
        </li>
      </ul>
    </section>
  );
}

export function AuthRbacCatalogView({ client, embedded = false }: { client: AuthClient; embedded?: boolean }) {
  const tabsBaseId = useId();
  const searchId = useId();
  const [activeTab, setActiveTab] = useState<RbacTabId>('roles');
  const [keyword, setKeyword] = useState('');
  const [catalog, setCatalog] = useState<AuthRbacCatalog | null>(null);
  const [loading, setLoading] = useState(true);
  const [error, setError] = useState<unknown>(null);
  const [reloadTick, setReloadTick] = useState(0);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setError(null);
    client
      .request(AUTH_API + '/phan-quyen', { signal: controller.signal })
      .then((res) => res.json())
      .then((data) => {
        if (!controller.signal.aborted) {
          setCatalog(normalizeRbacCatalog(data as Record<string, unknown>));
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
  }, [client, reloadTick]);

  const roleToFunctions = useMemo(() => {
    const fnById = new Map<string, AuthFunctionItem>();
    for (const fn of catalog?.functions ?? []) {
      fnById.set(fn.id, fn);
    }
    const map = new Map<string, AuthFunctionItem[]>();
    for (const rf of catalog?.roleFunctions ?? []) {
      const fn = fnById.get(rf.functionId);
      if (!fn) {
        continue;
      }
      const list = map.get(rf.roleId) ?? [];
      list.push(fn);
      map.set(rf.roleId, list);
    }
    return map;
  }, [catalog]);

  const functionToRoles = useMemo(() => {
    const roleById = new Map<string, AuthRoleItem>();
    for (const role of catalog?.roles ?? []) {
      roleById.set(role.id, role);
    }
    const map = new Map<string, AuthRoleItem[]>();
    for (const rf of catalog?.roleFunctions ?? []) {
      const role = roleById.get(rf.roleId);
      if (!role) {
        continue;
      }
      const list = map.get(rf.functionId) ?? [];
      list.push(role);
      map.set(rf.functionId, list);
    }
    return map;
  }, [catalog]);

  const normalizedKw = keyword.trim().toLowerCase();
  const filteredRoles = useMemo(
    () =>
      (catalog?.roles ?? []).filter((r) => {
        if (!normalizedKw) {
          return true;
        }
        const fns = roleToFunctions.get(r.id) ?? [];
        return (
          r.name.toLowerCase().includes(normalizedKw) ||
          r.code.toLowerCase().includes(normalizedKw) ||
          fns.some(
            (fn) =>
              fn.name.toLowerCase().includes(normalizedKw) ||
              fn.code.toLowerCase().includes(normalizedKw),
          )
        );
      }),
    [catalog, roleToFunctions, normalizedKw],
  );
  const filteredFunctions = useMemo(
    () =>
      (catalog?.functions ?? []).filter((f) => {
        if (!normalizedKw) {
          return true;
        }
        const roles = functionToRoles.get(f.id) ?? [];
        return (
          f.name.toLowerCase().includes(normalizedKw) ||
          f.code.toLowerCase().includes(normalizedKw) ||
          roles.some(
            (r) =>
              r.name.toLowerCase().includes(normalizedKw) ||
              r.code.toLowerCase().includes(normalizedKw),
          )
        );
      }),
    [catalog, functionToRoles, normalizedKw],
  );

  const tabs: EditorialTabItem<RbacTabId>[] = [
    { id: 'roles', label: 'Vai trò hệ thống', count: catalog ? catalog.roles.length : null },
    { id: 'functions', label: 'Chức năng Auth', count: catalog ? catalog.functions.length : null },
  ];

  const clearFilterButton = normalizedKw ? (
    <button
      type="button"
      className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
      onClick={() => setKeyword('')}
    >
      Xóa lọc
    </button>
  ) : undefined;

  const content = (
    <>
      <header className={styles.pageHeader}>
        {embedded ? <h2 className={styles.inspectorSectionTitle}>Tra cứu vai trò và chức năng Auth</h2> : <h1 className={styles.pageTitle}>Danh mục quyền Auth</h1>}
        <div className={styles.headerActions}>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            disabled={loading}
            onClick={() => setReloadTick((t) => t + 1)}
          >
            <Icon name="refresh" size={14} /> Tải lại
          </button>
        </div>
      </header>

      <EditorialTabs
        baseId={tabsBaseId}
        ariaLabel="Danh mục vai trò và chức năng Auth"
        tabs={tabs}
        activeTab={activeTab}
        onSelect={setActiveTab}
      />

      <div
        id={`${tabsBaseId}-panel-${activeTab}`}
        role="tabpanel"
        aria-labelledby={`${tabsBaseId}-tab-${activeTab}`}
        className={styles.formStack}
      >
        <FilterBar>
          <SearchBox
            id={searchId}
            label="Tìm vai trò hoặc mã chức năng"
            value={keyword}
            maxLength={128}
            placeholder="Tìm theo tên hoặc mã…"
            className={styles.searchGrow}
            onChange={setKeyword}
          />
          {normalizedKw && (
            <button
              type="button"
              className={kitStyles.filterResetBtn}
              onClick={() => setKeyword('')}
            >
              <Icon name="close" size={13} /> Xóa lọc
            </button>
          )}
        </FilterBar>

        {loading || error ? (
          <StatePanel
            loading={loading}
            error={error}
            onRetry={() => setReloadTick((t) => t + 1)}
          />
        ) : activeTab === 'roles' ? (
          filteredRoles.length === 0 ? (
            <StatePanel
              empty
              emptyTitle={normalizedKw ? 'Không tìm thấy vai trò phù hợp' : 'Chưa có vai trò nào'}
              emptyMessage={
                normalizedKw
                  ? 'Thử nhập từ khóa khác hoặc xóa bộ lọc.'
                  : 'Danh mục vai trò đăng nhập hiện đang trống.'
              }
              emptyAction={clearFilterButton}
            />
          ) : (
            <DataTable ariaLabel="Danh sách vai trò đăng nhập">
              <thead>
                <tr>
                  <th scope="col">Vai trò</th>
                  <th scope="col">Chức năng gắn kèm</th>
                  <th scope="col">Trạng thái</th>
                </tr>
              </thead>
              <tbody>
                {filteredRoles.map((r) => {
                  const mappedFns = roleToFunctions.get(r.id) ?? [];
                  return (
                    <tr key={r.id || r.code}>
                      <td data-label="Vai trò">
                        <div className={styles.cellStack}>
                          <span className={styles.cellPrimary}>{r.name}</span>
                          <span className={styles.monoCell} translate="no">
                            {r.code}
                          </span>
                        </div>
                      </td>
                      <td data-label="Chức năng gắn kèm">
                        {mappedFns.length === 0 ? (
                          <span className={styles.inspectorEmptyText}>Chưa gắn chức năng</span>
                        ) : (
                          <div className={styles.tagList}>
                            {mappedFns.map((fn) => (
                              <span
                                key={fn.id || fn.code}
                                className={styles.rbacChip}
                                title={fn.code}
                              >
                                <span>{fn.name}</span>
                                <span className={styles.monoCell} translate="no">
                                  {fn.code}
                                </span>
                              </span>
                            ))}
                          </div>
                        )}
                      </td>
                      <td data-label="Trạng thái">
                        <StatusTag
                          tone={r.active ? 'ok' : 'muted'}
                          label={r.active ? 'Đang hoạt động' : 'Ngừng sử dụng'}
                        />
                      </td>
                    </tr>
                  );
                })}
              </tbody>
            </DataTable>
          )
        ) : filteredFunctions.length === 0 ? (
          <StatePanel
            empty
            emptyTitle={normalizedKw ? 'Không tìm thấy chức năng phù hợp' : 'Chưa có chức năng nào'}
            emptyMessage={
              normalizedKw
                ? 'Thử nhập từ khóa khác hoặc xóa bộ lọc.'
                : 'Danh mục chức năng Auth hiện đang trống.'
            }
            emptyAction={clearFilterButton}
          />
        ) : (
          <DataTable ariaLabel="Danh sách chức năng Auth">
            <thead>
              <tr>
                <th scope="col">Chức năng</th>
                <th scope="col">Thuộc vai trò</th>
                <th scope="col">Trạng thái</th>
              </tr>
            </thead>
            <tbody>
              {filteredFunctions.map((f) => {
                const mappedRoles = functionToRoles.get(f.id) ?? [];
                return (
                  <tr key={f.id || f.code}>
                    <td data-label="Chức năng">
                      <div className={styles.cellStack}>
                        <span className={styles.cellPrimary}>{f.name}</span>
                        <span className={styles.monoCell} translate="no">
                          {f.code}
                        </span>
                      </div>
                    </td>
                    <td data-label="Thuộc vai trò">
                      {mappedRoles.length === 0 ? (
                        <span className={styles.inspectorEmptyText}>Chưa gán vai trò</span>
                      ) : (
                        <div className={styles.tagList}>
                          {mappedRoles.map((r) => (
                            <StatusTag
                              key={r.id || r.code}
                              tone={r.active ? 'info' : 'muted'}
                              label={r.name}
                            />
                          ))}
                        </div>
                      )}
                    </td>
                    <td data-label="Trạng thái">
                      <StatusTag
                        tone={f.active ? 'ok' : 'muted'}
                        label={f.active ? 'Đang hoạt động' : 'Ngừng sử dụng'}
                      />
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>
        )}
      </div>
    </>
  );
  return embedded ? content : <SplitWorkspace wide>{content}</SplitWorkspace>;
}

export function AuthAdminPage({
  client,
  view = 'auth',
  onSwitchView,
  onActivateCtsv,
}: {
  client: AuthClient;
  view?: string;
  onSwitchView?: (view: 'auth' | 'rbac') => void;
  onActivateCtsv?: (accountId: string) => void;
}) {
  const isRbac = view === 'rbac';
  const id = useId();
  const [visitedAccounts, setVisitedAccounts] = useState(!isRbac);
  const [visitedRbac, setVisitedRbac] = useState(isRbac);

  useEffect(() => {
    if (isRbac) {
      setVisitedRbac(true);
    } else {
      setVisitedAccounts(true);
    }
  }, [isRbac]);

  return (
    <>
      {onSwitchView && (
        <div className={styles.viewTabs}>
          <EditorialTabs<'auth' | 'rbac'> baseId={id} ariaLabel="Quản trị đăng nhập"
            tabs={[{ id: 'auth', label: 'Tài khoản' }, { id: 'rbac', label: 'Vai trò đăng nhập' }]}
            activeTab={isRbac ? 'rbac' : 'auth'} onSelect={onSwitchView} />
        </div>
      )}
      {visitedAccounts && (
        <div className={styles.viewPane} hidden={isRbac} id={id + '-panel-auth'}
          role={onSwitchView ? 'tabpanel' : undefined} aria-labelledby={onSwitchView ? id + '-tab-auth' : undefined}>
          <AuthAccountsView client={client} isActive={!isRbac} onActivateCtsv={onActivateCtsv} />
        </div>
      )}
      {visitedRbac && (
        <div className={styles.viewPane} hidden={!isRbac} id={id + '-panel-rbac'}
          role={onSwitchView ? 'tabpanel' : undefined} aria-labelledby={onSwitchView ? id + '-tab-rbac' : undefined}>
          <AuthRbacCatalogView client={client} />
        </div>
      )}
    </>
  );
}

function AuthAccountsView({
  client,
  isActive = true,
  onActivateCtsv,
}: {
  client: AuthClient;
  isActive?: boolean;
  onActivateCtsv?: (accountId: string) => void;
}) {
  const searchId = useId();
  const [keyword, setKeyword] = useState('');
  const debouncedKeyword = useDebouncedValue(keyword, 250);
  const [pageNum, setPageNum] = useState(0);
  const [pageSize, setPageSize] = useState(20);
  const [items, setItems] = useState<AuthAccountSummary[]>([]);
  const [pageInfo, setPageInfo] = useState<OffsetPageInfo>({
    number: 0,
    size: 20,
    totalElements: 0,
    totalPages: 1,
  });
  const [loading, setLoading] = useState(true);
  const [loadError, setLoadError] = useState<unknown>(null);
  const [reloadTick, setReloadTick] = useState(0);

  const [selectedSummary, setSelectedSummary] = useState<AuthAccountSummary | null>(null);
  const [detail, setDetail] = useState<AuthAccountDetail | null>(null);
  const [etag, setEtag] = useState('');
  const [detailLoading, setDetailLoading] = useState(false);
  const [detailError, setDetailError] = useState<unknown>(null);
  const [detailTick, setDetailTick] = useState(0);
  const prefetchedAccountIdRef = useRef<string | null>(null);

  const [showCreateModal, setShowCreateModal] = useState(false);
  const [activeModal, setActiveModal] = useState<AccountModalKind>(null);
  const [banner, setBanner] = useState<{
    tone: 'ok' | 'info' | 'warn' | 'err';
    title: string;
  } | null>(null);

  useEffect(() => {
    const controller = new AbortController();
    setLoading(true);
    setLoadError(null);
    const params = new URLSearchParams({
      page: String(pageNum),
      size: String(pageSize),
    });
    if (debouncedKeyword.trim()) {
      params.set('q', debouncedKeyword.trim());
    }
    client
      .request(`${AUTH_API}/tai-khoan?${params.toString()}`, { signal: controller.signal })
      .then((res) => res.json())
      .then((data) => {
        if (!controller.signal.aborted) {
          const rows: AuthAccountSummary[] = Array.isArray(data?.items)
            ? data.items.map((item: Record<string, unknown>) => ({
                accountId: String(item.accountId ?? ''),
                username: String(item.username ?? ''),
                active: item.active === true,
              }))
            : [];
          const totalElements =
            typeof data?.totalElements === 'number' ? data.totalElements : rows.length;
          const size = typeof data?.size === 'number' && data.size > 0 ? data.size : pageSize;
          const number = typeof data?.page === 'number' ? data.page : pageNum;
          const totalPages = Math.max(1, Math.ceil(totalElements / size));
          if (rows.length === 0 && number > 0 && totalElements > 0) {
            setPageNum(Math.min(number - 1, totalPages - 1));
            return;
          }
          setItems(rows);
          setPageInfo({ number, size, totalElements, totalPages });
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setLoadError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, debouncedKeyword, pageNum, pageSize, reloadTick]);

  const selectedAccountId = selectedSummary?.accountId ?? '';
  useEffect(() => {
    if (!selectedAccountId) {
      prefetchedAccountIdRef.current = null;
      setDetail(null);
      setEtag('');
      setDetailLoading(false);
      setDetailError(null);
      return;
    }
    if (prefetchedAccountIdRef.current === selectedAccountId) {
      prefetchedAccountIdRef.current = null;
      return;
    }
    const controller = new AbortController();
    setDetail(null);
    setEtag('');
    setDetailLoading(true);
    setDetailError(null);
    client
      .request(`${AUTH_API}/tai-khoan/${encodeURIComponent(selectedAccountId)}`, { signal: controller.signal })
      .then(async (res) => {
        const normalized = normalizeAccountDetail(await res.json());
        const nextEtag = res.headers.get('ETag');
        if (normalized.accountId !== selectedAccountId) {
          throw new Error('Dữ liệu trả về không khớp với tài khoản đã chọn.');
        }
        if (!controller.signal.aborted) {
          setDetail(normalized);
          setEtag(nextEtag && !nextEtag.startsWith('W/') ? nextEtag : '');
          setSelectedSummary((prev) =>
            prev && prev.accountId === normalized.accountId
              ? {
                  accountId: normalized.accountId,
                  username: normalized.username,
                  active: normalized.active,
                }
              : prev,
          );
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setDetailError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setDetailLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, selectedAccountId, detailTick]);

  const reloadAll = useCallback(() => {
    prefetchedAccountIdRef.current = null;
    setReloadTick((t) => t + 1);
    setDetailTick((t) => t + 1);
  }, []);

  const closeInspector = useCallback(() => {
    setActiveModal(null);
    setSelectedSummary(null);
  }, []);

  function handleSelectRow(row: AuthAccountSummary) {
    prefetchedAccountIdRef.current = null;
    setActiveModal(null);
    setSelectedSummary((prev) => (prev?.accountId === row.accountId ? null : row));
  }

  function handleRowRoles(row: AuthAccountSummary) {
    prefetchedAccountIdRef.current = null;
    setSelectedSummary(row);
    setActiveModal('roles');
  }

  function handleAccountMutated(
    updated: AuthAccountDetail,
    nextEtag: string,
    message: string,
    options?: { keepOpen?: boolean },
  ) {
    if (!options?.keepOpen) {
      setActiveModal(null);
    }
    setDetail(updated);
    setEtag(nextEtag);
    setSelectedSummary({
      accountId: updated.accountId,
      username: updated.username,
      active: updated.active,
    });
    setBanner({ tone: 'ok', title: message });
    setReloadTick((t) => t + 1);
    if (!nextEtag) {
      prefetchedAccountIdRef.current = null;
      setDetailTick((t) => t + 1);
    }
  }

  const matchedDetail =
    detail && selectedSummary && detail.accountId === selectedSummary.accountId ? detail : null;

  const inspectorNode = selectedSummary ? (
    <SideInspector
      focusKey={selectedSummary.accountId}
      ariaLabel={`Chi tiết tài khoản ${selectedSummary.username}`}
      title={matchedDetail?.username ?? selectedSummary.username}
      subtitle={selectedSummary.accountId}
      loading={detailLoading}
      error={detailError}
      onRetry={() => {
        prefetchedAccountIdRef.current = null;
        setDetailTick((t) => t + 1);
      }}
      onClose={closeInspector}
      footer={
        matchedDetail && onActivateCtsv && (
          <button type="button" className={compactButton} onClick={() => onActivateCtsv(matchedDetail.accountId)}>
            Mở trong Quản lý người dùng
          </button>
        )
      }
    >
      {matchedDetail && (
        <>
          <AuthAccessCheck key={matchedDetail.accountId} account={matchedDetail} canWrite={Boolean(etag)}
            ownAccount={matchedDetail.accountId === client.accountId()} onAction={setActiveModal} />

          {matchedDetail.active && matchedDetail.functions.length > 0 && (
            <section className={styles.inspectorSection} aria-label="Chức năng đăng nhập hiệu lực">
              <div className={styles.inspectorSectionHead}>
                <h3 className={styles.inspectorSectionTitle}>
                  Chức năng đăng nhập hiệu lực
                </h3>
              </div>
              <div className={styles.tagList}>
                {matchedDetail.functions.map((f) => (
                  <StatusTag key={f.id || f.code} tone="muted" label={f.name} />
                ))}
              </div>
            </section>
          )}
        </>
      )}
    </SideInspector>
  ) : null;

  useEffect(() => {
    if (!isActive) {
      setShowCreateModal(false);
      setActiveModal(null);
    }
  }, [isActive]);

  return (
    <>
      <SplitWorkspace
        wide
        inspector={isActive ? inspectorNode : null}
        inspectorOpen={isActive && Boolean(selectedSummary)}
      >
        <header className={styles.pageHeader}>
          <h1 className={styles.pageTitle}>Quản trị tài khoản</h1>
          <div className={styles.headerActions}>
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
              disabled={loading}
              onClick={reloadAll}
            >
              <Icon name="refresh" size={14} /> Tải lại
            </button>
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnPrimary}`}
              onClick={() => setShowCreateModal(true)}
            >
              <Icon name="plus" size={15} /> Tạo tài khoản
            </button>
          </div>
        </header>

        {banner && (
          <NoticeBanner
            tone={banner.tone}
            title={banner.title}
            action={
              <button
                type="button"
                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                onClick={() => setBanner(null)}
              >
                Đóng
              </button>
            }
          />
        )}

        <FilterBar>
          <SearchBox
            id={searchId}
            label="Tìm tài khoản đăng nhập"
            value={keyword}
            maxLength={128}
            placeholder="Tìm theo tên đăng nhập…"
            className={styles.searchGrow}
            onChange={(nextValue) => {
              setKeyword(nextValue);
              setPageNum(0);
            }}
          />
          {keyword.trim() && (
            <button
              type="button"
              className={kitStyles.filterResetBtn}
              onClick={() => {
                setKeyword('');
                setPageNum(0);
              }}
            >
              <Icon name="close" size={13} /> Xóa lọc
            </button>
          )}
        </FilterBar>

        {(loading && items.length === 0) || loadError || (!loading && items.length === 0) ? (
          <StatePanel
            loading={loading && items.length === 0}
            error={loadError}
            empty={!loading && !loadError && items.length === 0}
            emptyTitle={
              keyword.trim() ? 'Không tìm thấy tài khoản phù hợp' : 'Chưa có tài khoản đăng nhập nào'
            }
            emptyMessage={
              keyword.trim()
                ? 'Thử nhập tên đăng nhập khác hoặc xóa từ khóa tìm kiếm.'
                : 'Bấm Tạo tài khoản để tạo tài khoản đăng nhập mới.'
            }
            emptyAction={
              keyword.trim() ? (
                <button
                  type="button"
                  className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                  onClick={() => {
                    setKeyword('');
                    setPageNum(0);
                  }}
                >
                  Xóa lọc
                </button>
              ) : undefined
            }
            onRetry={reloadAll}
          />
        ) : (
          <>
            <DataTable ariaLabel="Danh sách tài khoản đăng nhập" busy={loading}>
              <thead>
                <tr>
                  <th scope="col">Người dùng</th>
                  <th scope="col">Trạng thái</th>
                  <th scope="col">Thao tác</th>
                </tr>
              </thead>
              <tbody className={styles.accountRows}>
                {items.map((row) => {
                  const isSelected = selectedSummary?.accountId === row.accountId;
                  return (
                    <tr
                      key={row.accountId}
                      className={`${kitStyles.tableRowInteractive}${
                        isSelected ? ` ${kitStyles.tableRowSelected}` : ''
                      }`}
                      onClick={() => handleSelectRow(row)}
                    >
                      <td data-label="Người dùng">
                        <div className={styles.cellStack}>
                          <button type="button" className={styles.nameBtn} aria-expanded={isSelected} translate="no"
                            onClick={(event) => {
                              event.stopPropagation();
                              handleSelectRow(row);
                            }}>
                            {row.username}
                          </button>
                          <button type="button" className={styles.checkLink}
                            aria-label={`Vai trò đăng nhập · ${row.username}`} aria-haspopup="dialog"
                            onClick={(event) => {
                              event.stopPropagation();
                              handleRowRoles(row);
                            }}>
                            Vai trò đăng nhập
                          </button>
                        </div>
                      </td>
                      <td data-label="Trạng thái">
                        <StatusTag
                          tone={row.active ? 'ok' : 'err'}
                          label={row.active ? 'Đang hoạt động' : 'Đã khóa'}
                        />
                      </td>
                      <td data-label="Thao tác">
                        <button type="button" className={styles.checkLink} aria-expanded={isSelected}
                          aria-label={`${isSelected ? 'Đóng chi tiết' : 'Kiểm tra'} · ${row.username}`}
                          onClick={(event) => {
                            event.stopPropagation();
                            handleSelectRow(row);
                          }}>
                          {isSelected ? 'Đóng chi tiết' : 'Kiểm tra'}
                        </button>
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
                setPageSize(nextSize);
                setPageNum(0);
              }}
              onPageChange={setPageNum}
            />
          </>
        )}
      </SplitWorkspace>

      {isActive && showCreateModal && (
        <CreateAccountModal
          client={client}
          onClose={() => setShowCreateModal(false)}
          onCreated={(created, createdEtag) => {
            setShowCreateModal(false);
            if (createdEtag) {
              prefetchedAccountIdRef.current = created.accountId;
            }
            setDetail(created);
            setEtag(createdEtag);
            setSelectedSummary({
              accountId: created.accountId,
              username: created.username,
              active: created.active,
            });
            setBanner({
              tone: 'ok',
              title: `Đã tạo tài khoản ${created.username}.`,
            });
            setReloadTick((t) => t + 1);
          }}
        />
      )}

      {isActive && matchedDetail && activeModal === 'profiles' && (
        <AccountProfilesModal
          client={client}
          account={matchedDetail}
          etag={etag}
          onReloadAccount={() => {
            prefetchedAccountIdRef.current = null;
            setDetailTick((t) => t + 1);
          }}
          onClose={() => setActiveModal(null)}
          onSaved={handleAccountMutated}
        />
      )}

      {isActive && matchedDetail && etag && activeModal === 'roles' && (
        <AccountRolesModal
          client={client}
          account={matchedDetail}
          etag={etag}
          onReloadAccount={() => {
            prefetchedAccountIdRef.current = null;
            setDetailTick((t) => t + 1);
          }}
          onClose={() => setActiveModal(null)}
          onSaved={handleAccountMutated}
        />
      )}

      {isActive && matchedDetail && activeModal === 'reset' && (
        <ResetPasswordModal
          client={client}
          account={matchedDetail}
          etag={etag}
          onReloadAccount={() => {
            prefetchedAccountIdRef.current = null;
            setDetailTick((t) => t + 1);
          }}
          onClose={() => setActiveModal(null)}
          onSaved={(nextEtag, message) => {
            setActiveModal(null);
            setEtag(nextEtag);
            setBanner({ tone: 'ok', title: message });
            if (!nextEtag) {
              prefetchedAccountIdRef.current = null;
              setDetailTick((t) => t + 1);
            }
          }}
        />
      )}

      {isActive && matchedDetail && activeModal === 'status' && (
        <ToggleAccountStatusModal
          client={client}
          account={matchedDetail}
          etag={etag}
          onReloadAccount={() => {
            prefetchedAccountIdRef.current = null;
            setDetailTick((t) => t + 1);
          }}
          onClose={() => setActiveModal(null)}
          onSaved={handleAccountMutated}
        />
      )}
    </>
  );
}
