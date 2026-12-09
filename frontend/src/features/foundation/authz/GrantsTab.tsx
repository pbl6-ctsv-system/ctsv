import { useCallback, useEffect, useId, useMemo, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import workspace from '../../../shared/ui/WorkspacePage.module.css';
import { listGrants, listPermissions, listRoles } from './authzAdminApi';
import {
  GrantStatusBadge,
  InlineBanner,
  OffsetPaginationBar,
  StatePanel,
  UserPicker,
} from './AuthzAdminComponents';
import {
  displayIdentityName,
  extractActiveCatalogModules,
  formatViDateTime,
  moduleLabel,
  sortModuleCodes,
} from './authzAdminModel';
import { CreateGrantModal } from './CreateGrantModal';
import { GrantDetailModal } from './GrantDetailModal';
import { IdentityDirectoryModal } from './IdentityDirectoryModal';
import { UserEffectiveModal } from './UserEffectiveModal';
import type {
  GrantDetailResponse,
  GrantSummaryResponse,
  IdentitySummaryResponse,
  OffsetPage,
  PermissionSummaryResponse,
  RoleSummaryResponse,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

export function GrantsTab({
  client,
  canManageAuth,
  initialActivateAccountId,
  onConsumeActivateAccountId,
  onNavigateAuthAccounts,
}: {
  client: AuthClient;
  canManageAuth: boolean;
  initialActivateAccountId?: string;
  onConsumeActivateAccountId?: () => void;
  onNavigateAuthAccounts?: () => void;
}) {
  const roleFilterId = useId();
  const moduleFilterId = useId();
  const keywordFilterId = useId();

  const [roles, setRoles] = useState<RoleSummaryResponse[]>([]);
  const [catalogPermissions, setCatalogPermissions] = useState<PermissionSummaryResponse[]>([]);
  const [rolesError, setRolesError] = useState<unknown>(null);
  const [filterUser, setFilterUser] = useState<IdentitySummaryResponse | null>(null);
  const [roleCode, setRoleCode] = useState('');
  const [moduleCode, setModuleCode] = useState('');
  const [status, setStatus] = useState('');
  const [keyword, setKeyword] = useState('');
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

  const [showCreate, setShowCreate] = useState(false);
  const [createInitialUser, setCreateInitialUser] = useState<IdentitySummaryResponse | null>(null);
  const [detailGrantId, setDetailGrantId] = useState<string>('');
  const [effectiveUserId, setEffectiveUserId] = useState<string>('');
  const [showIdentityModal, setShowIdentityModal] = useState<boolean>(
    () => Boolean(initialActivateAccountId),
  );
  const [banner, setBanner] = useState<{
    tone: 'success' | 'info' | 'warning';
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
    setRolesError(null);
    Promise.all([
      listRoles(client, controller.signal),
      listPermissions(client, {}, controller.signal),
    ])
      .then(([roleRes, permRes]) => {
        if (!controller.signal.aborted) {
          setRoles(roleRes);
          setCatalogPermissions(permRes);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setRolesError(err);
        }
      });
    return () => controller.abort();
  }, [client, reloadTick]);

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
        keyword: keyword.trim() || undefined,
        page: pageNum,
        size: 20,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          setItems(res.items);
          setPageInfo(res.page);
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
  }, [client, filterUser, roleCode, moduleCode, status, keyword, pageNum, reloadTick]);

  const directRoles = useMemo(
    () => roles.filter((r) => r.assignmentType === 'GAN_TRUC_TIEP'),
    [roles],
  );
  const activeCatalogModules = useMemo(
    () => extractActiveCatalogModules(catalogPermissions),
    [catalogPermissions],
  );
  const filterModuleOptions = useMemo(
    () =>
      sortModuleCodes([
        ...activeCatalogModules,
        ...items.map((g) => g.moduleCode),
        ...(moduleCode ? [moduleCode] : []),
      ]),
    [activeCatalogModules, items, moduleCode],
  );

  const reload = useCallback(() => {
    setReloadTick((t) => t + 1);
  }, []);

  function handleCreatedGrant(created: GrantDetailResponse) {
    setShowCreate(false);
    setCreateInitialUser(null);
    if (created.reused) {
      setBanner({
        tone: 'warning',
        title: `Đã dùng lại bản cấp quyền hiện có #${created.grantId} (khớp nguyên 2 mốc thời gian)`,
        detail:
          'Bản cấp cũ được giữ nguyên trạng cùng các mục bỏ tích (DENY) trước đó. Mở chi tiết nếu cần chỉnh sửa riêng.',
        grantId: created.grantId,
      });
    } else {
      setBanner({
        tone: 'success',
        title: `Đã cấp quyền ${created.roleName} (${moduleLabel(created.moduleCode)}) cho ${displayIdentityName(created.fullName, created.email, created.userId)}.`,
        grantId: created.grantId,
      });
    }
    reload();
  }

  return (
    <div className={styles.tabPanel}>
      <div className={workspace.card}>
        <div className={styles.toolbar}>
          <div>
            <h2>Bản cấp quyền trực tiếp &amp; bỏ tích cá nhân (DENY)</h2>
            <p className={styles.fieldHint}>
              Quản lý 4 vai trò cố định toàn trường, hỗ trợ kiêm nhiều vai trò trực tiếp cùng lúc
              và bỏ tích từng quyền riêng theo bản cấp.
            </p>
          </div>
          <div className={styles.actionGroup}>
            <Button variant="secondary" onClick={() => setShowIdentityModal(true)}>
              Danh tính L1A &amp; Kích hoạt
            </Button>
            <Button
              variant="primary"
              disabled={directRoles.length === 0}
              onClick={() => {
                setCreateInitialUser(filterUser?.active ? filterUser : null);
                setShowCreate(true);
              }}
            >
              <Icon name="plus" size={15} /> Cấp quyền mới
            </Button>
          </div>
        </div>

        {rolesError != null && (
          <InlineBanner
            tone="danger"
            title="Chưa tải được danh mục vai trò cố định"
            action={
              <Button variant="secondary" className={styles.compactBtn} onClick={reload}>
                Thử lại
              </Button>
            }
          >
            <span>{errorMessage(rolesError)}</span>
          </InlineBanner>
        )}

        {banner && (
          <InlineBanner
            tone={banner.tone}
            title={banner.title}
            action={
              <>
                {banner.grantId && (
                  <Button
                    variant="secondary"
                    className={styles.compactBtn}
                    onClick={() => setDetailGrantId(banner.grantId!)}
                  >
                    Xem chi tiết #{banner.grantId}
                  </Button>
                )}
                <Button
                  variant="secondary"
                  className={styles.compactBtn}
                  onClick={() => setBanner(null)}
                >
                  Đóng
                </Button>
              </>
            }
          >
            {banner.detail && <span>{banner.detail}</span>}
          </InlineBanner>
        )}

        <UserPicker
          client={client}
          label="Lọc theo người dùng CTSV (tùy chọn)"
          compact
          selected={filterUser}
          onSelect={(u) => {
            setFilterUser(u);
            setPageNum(0);
          }}
          onOpenIdentityDirectory={() => setShowIdentityModal(true)}
        />

        {filterUser && (
          <div className={styles.actionGroup}>
            <Button
              variant="secondary"
              className={styles.compactBtn}
              onClick={() => setEffectiveUserId(filterUser.userId)}
            >
              Đối soát quyền hiệu lực của{' '}
              {displayIdentityName(filterUser.fullName, filterUser.email, filterUser.userId)}
            </Button>
          </div>
        )}

        <div className={styles.pillBar} role="group" aria-label="Lọc nhanh theo trạng thái hiệu lực">
          {(
            [
              { value: '', label: 'Tất cả trạng thái', dotClass: '' },
              { value: 'ACTIVE', label: 'Đang hiệu lực', dotClass: styles.pillDotActive },
              { value: 'SCHEDULED', label: 'Hẹn giờ tương lai', dotClass: styles.pillDotScheduled },
              { value: 'ENDED', label: 'Đã kết thúc', dotClass: styles.pillDotEnded },
            ] as const
          ).map((opt) => (
            <button
              key={opt.value || 'ALL'}
              type="button"
              className={`${styles.pillBtn} ${status === opt.value ? styles.pillBtnActive : ''}`}
              aria-pressed={status === opt.value}
              onClick={() => {
                setStatus(opt.value);
                setPageNum(0);
              }}
            >
              {opt.dotClass && (
                <span className={`${styles.pillDot} ${opt.dotClass}`} aria-hidden="true" />
              )}
              <span>{opt.label}</span>
            </button>
          ))}
        </div>

        <div className={styles.filterGrid}>
          <div className={styles.filterField}>
            <label htmlFor={roleFilterId}>Vai trò cố định</label>
            <select
              id={roleFilterId}
              value={roleCode}
              onChange={(e) => {
                setRoleCode(e.currentTarget.value);
                setPageNum(0);
              }}
            >
              <option value="">Tất cả vai trò trực tiếp</option>
              {directRoles.map((r) => (
                <option key={r.roleCode} value={r.roleCode}>
                  {r.name} ({r.roleCode})
                </option>
              ))}
            </select>
          </div>

          <div className={styles.filterField}>
            <label htmlFor={moduleFilterId}>Phân hệ</label>
            <select
              id={moduleFilterId}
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
          </div>

          <div className={styles.filterField}>
            <label htmlFor={keywordFilterId}>Tìm nhanh</label>
            <input
              id={keywordFilterId}
              type="search"
              value={keyword}
              placeholder="Họ tên hoặc email…"
              onChange={(e) => {
                setKeyword(e.currentTarget.value);
                setPageNum(0);
              }}
            />
          </div>
        </div>

        {loading || error || items.length === 0 ? (
          <StatePanel
            loading={loading}
            error={error}
            empty={!loading && !error && items.length === 0}
            emptyTitle="Chưa có bản cấp quyền phù hợp"
            emptyMessage="Không tìm thấy bản cấp quyền trực tiếp nào theo điều kiện lọc hiện tại."
            emptyAction={
              <Button
                variant="primary"
                disabled={directRoles.length === 0}
                onClick={() => {
                  setCreateInitialUser(filterUser?.active ? filterUser : null);
                  setShowCreate(true);
                }}
              >
                Cấp quyền mới
              </Button>
            }
            onRetry={reload}
          />
        ) : (
          <>
            <div className={styles.tableScroll}>
              <table className={styles.dataTable}>
                <thead>
                  <tr>
                    <th scope="col">Người dùng</th>
                    <th scope="col">Vai trò &amp; Phân hệ</th>
                    <th scope="col">Trạng thái</th>
                    <th scope="col">Hiệu lực</th>
                    <th scope="col">Bỏ tích</th>
                    <th scope="col">Thao tác</th>
                  </tr>
                </thead>
                <tbody>
                  {items.map((grant) => (
                    <tr key={grant.grantId}>
                      <td>
                        <div className={styles.cellStack}>
                          <span className={styles.cellPrimary}>
                            {displayIdentityName(grant.fullName, grant.email, grant.userId)}
                          </span>
                          <span className={styles.cellSub}>{grant.email ?? '—'}</span>
                        </div>
                      </td>
                      <td>
                        <div className={styles.cellStack}>
                          <span className={styles.cellPrimary}>{grant.roleName}</span>
                          <span className={styles.cellSub}>{moduleLabel(grant.moduleCode)}</span>
                        </div>
                      </td>
                      <td>
                        <GrantStatusBadge status={grant.grantStatus} />
                      </td>
                      <td>
                        <div className={styles.cellStack}>
                          <span>Từ: {formatViDateTime(grant.effectiveFrom)}</span>
                          <span className={styles.cellSub}>
                            Đến: {formatViDateTime(grant.effectiveTo)}
                          </span>
                        </div>
                      </td>
                      <td>
                        {grant.deniedCount > 0 ? (
                          <span className={`${styles.badgeInline} ${styles.badgeScheduled}`}>
                            {grant.deniedCount} bỏ tích
                          </span>
                        ) : (
                          <span className={styles.fieldHint}>0</span>
                        )}
                      </td>
                      <td>
                        <div className={styles.actionGroup}>
                          <Button
                            variant="secondary"
                            className={styles.compactBtn}
                            onClick={() => setDetailGrantId(grant.grantId)}
                          >
                            Chi tiết
                          </Button>
                          <Button
                            variant="secondary"
                            className={styles.compactBtn}
                            onClick={() => setEffectiveUserId(grant.userId)}
                          >
                            Hiệu lực TK
                          </Button>
                        </div>
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            </div>

            <OffsetPaginationBar
              page={pageInfo}
              disabled={loading}
              onPageChange={setPageNum}
            />
          </>
        )}
      </div>

      {showCreate && (
        <CreateGrantModal
          client={client}
          roles={roles}
          activeCatalogModules={activeCatalogModules}
          initialUser={createInitialUser}
          onOpenIdentityDirectory={() => setShowIdentityModal(true)}
          onClose={() => {
            setShowCreate(false);
            setCreateInitialUser(null);
          }}
          onSaved={handleCreatedGrant}
        />
      )}

      {detailGrantId && (
        <GrantDetailModal
          client={client}
          grantId={detailGrantId}
          onClose={() => setDetailGrantId('')}
          onChanged={reload}
        />
      )}

      {effectiveUserId && (
        <UserEffectiveModal
          client={client}
          userId={effectiveUserId}
          onClose={() => setEffectiveUserId('')}
        />
      )}

      {showIdentityModal && (
        <IdentityDirectoryModal
          client={client}
          canManageAuth={canManageAuth}
          initialActivateAccountId={initialActivateAccountId}
          onConsumeActivateAccountId={onConsumeActivateAccountId}
          onNavigateAuthAccounts={() => {
            setShowIdentityModal(false);
            onNavigateAuthAccounts?.();
          }}
          onGrantForUser={(user) => {
            setShowIdentityModal(false);
            setCreateInitialUser(user);
            setShowCreate(true);
          }}
          onClose={() => setShowIdentityModal(false)}
        />
      )}
    </div>
  );
}
