import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import { useDebouncedValue } from '../../../shared/hooks/useDebouncedValue';
import type { AuthClient } from '../../../shared/types/api';
import { Icon } from '../../../shared/ui/Icon';
import {
  DataTable,
  EditorialTabs,
  FilterBar,
  PaginationBar,
  SearchBox,
  StatusTag,
  kitStyles,
  type EditorialTabItem,
} from '../../../shared/ui/kit';
import { listIdentities, listUnactivatedAccounts } from './authzAdminApi';
import {
  AdminDialog,
  HasNextPaginationBar,
  InlineBanner,
  StatePanel,
} from './AuthzAdminComponents';
import { displayIdentityName } from './authzAdminModel';
import { ActivateIdentityModal } from './ActivateIdentityModal';
import { EditIdentityModal } from './EditIdentityModal';
import type {
  HasNextPage,
  IdentitySummaryResponse,
  OffsetPage,
  UnactivatedAccountResponse,
} from './authzAdminTypes';
import styles from './AuthzAdmin.module.css';

type DirectoryTabId = 'pending' | 'directory';

export function IdentityDirectoryModal({
  client,
  canManageAuth,
  initialActivateAccountId,
  onConsumeActivateAccountId,
  onNavigateAuthAccounts,
  onIdentityMutated,
  onGrantForUser,
  onClose,
}: {
  client: AuthClient;
  canManageAuth: boolean;
  initialActivateAccountId?: string;
  onConsumeActivateAccountId?: () => void;
  onNavigateAuthAccounts?: () => void;
  onIdentityMutated?: (identity: IdentitySummaryResponse) => void;
  onGrantForUser: (user: IdentitySummaryResponse) => void;
  onClose: () => void;
}) {
  const tabsBaseId = useId();
  const pendingSearchId = useId();
  const dirSearchId = useId();
  const dirActiveId = useId();
  const dirProfileId = useId();

  const [activeTab, setActiveTab] = useState<DirectoryTabId>('pending');

  const [pendingKeyword, setPendingKeyword] = useState('');
  const debouncedPendingKeyword = useDebouncedValue(pendingKeyword, 250);
  const [pendingPageNum, setPendingPageNum] = useState(0);
  const [pendingItems, setPendingItems] = useState<UnactivatedAccountResponse[]>([]);
  const [pendingPage, setPendingPage] = useState<HasNextPage>({
    number: 0,
    size: 10,
    hasNext: false,
  });
  const [pendingLoading, setPendingLoading] = useState(true);
  const [pendingError, setPendingError] = useState<unknown>(null);

  const [dirKeyword, setDirKeyword] = useState('');
  const debouncedDirKeyword = useDebouncedValue(dirKeyword, 250);
  const [dirActive, setDirActive] = useState('');
  const [dirProfileType, setDirProfileType] = useState('');
  const [dirPageNum, setDirPageNum] = useState(0);
  const [dirItems, setDirItems] = useState<IdentitySummaryResponse[]>([]);
  const [dirPage, setDirPage] = useState<OffsetPage>({
    number: 0,
    size: 10,
    totalElements: 0,
    totalPages: 1,
  });
  const [dirLoading, setDirLoading] = useState(true);
  const [dirError, setDirError] = useState<unknown>(null);

  const [reloadTick, setReloadTick] = useState(0);
  const [resumeRetryTick, setResumeRetryTick] = useState(0);
  const [activatingAccount, setActivatingAccount] = useState<UnactivatedAccountResponse | null>(
    null,
  );
  const [editingUserId, setEditingUserId] = useState<string>('');
  const [banner, setBanner] = useState<{
    tone: 'success' | 'info' | 'warning' | 'danger';
    text: string;
    detail?: string;
    user?: IdentitySummaryResponse;
    showAuthLink?: boolean;
    retryResume?: boolean;
  } | null>(null);
  const resumeHandledRef = useRef<string>('');
  const resumeRequest = useRef<AbortController | null>(null);
  const onConsumeRef = useRef(onConsumeActivateAccountId);
  onConsumeRef.current = onConsumeActivateAccountId;
  const hasAuthAccountsLink = Boolean(onNavigateAuthAccounts);

  useEffect(() => {
    const controller = new AbortController();
    setPendingLoading(true);
    setPendingError(null);
    listUnactivatedAccounts(
      client,
      {
        keyword: debouncedPendingKeyword.trim() || undefined,
        page: pendingPageNum,
        size: 10,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          if (res.items.length === 0 && pendingPageNum > 0) {
            setPendingPageNum((p) => Math.max(0, p - 1));
            return;
          }
          setPendingItems(res.items);
          setPendingPage(res.page);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setPendingError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setPendingLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, debouncedPendingKeyword, pendingPageNum, reloadTick]);

  useEffect(() => {
    const controller = new AbortController();
    setDirLoading(true);
    setDirError(null);
    listIdentities(
      client,
      {
        keyword: debouncedDirKeyword.trim() || undefined,
        active: dirActive || undefined,
        profileType: dirProfileType || undefined,
        page: dirPageNum,
        size: 10,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
          if (res.items.length === 0 && dirPageNum > 0 && res.page.totalElements > 0) {
            setDirPageNum((p) => Math.min(p - 1, Math.max(0, res.page.totalPages - 1)));
            return;
          }
          setDirItems(res.items);
          setDirPage(res.page);
        }
      })
      .catch((err) => {
        if (!controller.signal.aborted) {
          setDirError(err);
        }
      })
      .finally(() => {
        if (!controller.signal.aborted) {
          setDirLoading(false);
        }
      });
    return () => controller.abort();
  }, [client, debouncedDirKeyword, dirActive, dirProfileType, dirPageNum, reloadTick]);

  // Resume by the exact UUID handed off from Auth, regardless of directory size.
  useEffect(() => {
    if (!initialActivateAccountId || resumeHandledRef.current === initialActivateAccountId) {
      return;
    }
    const controller = new AbortController();
    resumeRequest.current = controller;
    (async () => {
      try {
        const id = initialActivateAccountId.toLowerCase();
        const res = await listUnactivatedAccounts(client, { keyword: id, page: 0, size: 1 }, controller.signal);
        const matched = res.items.find((a) => a.accountId.toLowerCase() === id);
        if (controller.signal.aborted) {
          return;
        }
        resumeHandledRef.current = initialActivateAccountId;
        onConsumeRef.current?.();
        if (!matched) {
          setBanner({
            tone: 'warning',
            text: `Tài khoản ${initialActivateAccountId} không nằm trong danh sách chờ kích hoạt.`,
            detail: 'Tài khoản này có thể đã được kích hoạt trên CTSV trước đó hoặc chưa tồn tại.',
          });
          return;
        }
        if (!matched.active || !matched.ctsvAccess) {
          const reasons: string[] = [];
          if (!matched.active) {
            reasons.push('tài khoản đăng nhập đang bị khóa');
          }
          if (!matched.ctsvAccess) {
            reasons.push('chưa được cấp quyền truy cập cổng CTSV');
          }
          setBanner({
            tone: 'warning',
            text: `Chưa thể kích hoạt trên CTSV cho ${matched.username} (${reasons.join(' và ')}).`,
            detail:
              'Vui lòng mở Quản trị tài khoản để mở khóa hoặc cấp quyền vào cổng CTSV, sau đó quay lại kích hoạt tiếp.',
            showAuthLink: canManageAuth && hasAuthAccountsLink,
          });
          return;
        }
        setActivatingAccount(matched);
      } catch (err) {
        if (!controller.signal.aborted) {
          setBanner({
            tone: 'danger',
            text: 'Không thể tra cứu tài khoản chờ kích hoạt.',
            detail: errorMessage(err),
            retryResume: true,
          });
        }
      }
    })();
    return () => controller.abort();
  }, [client, initialActivateAccountId, canManageAuth, hasAuthAccountsLink, resumeRetryTick]);

  function cancelPendingHandoff() {
    if (!initialActivateAccountId) {
      return;
    }
    resumeRequest.current?.abort();
    setBanner(null);
    onConsumeRef.current?.();
  }

  const reloadAll = useCallback(() => {
    setReloadTick((t) => t + 1);
  }, []);

  const handleClose = useCallback(() => {
    onConsumeRef.current?.();
    onClose();
  }, [onClose]);

  const hasDirFilters = Boolean(dirKeyword.trim() || dirActive || dirProfileType);
  const pendingExactCount =
    !pendingLoading && !pendingError && !pendingKeyword.trim() && pendingPage.number === 0 && !pendingPage.hasNext
      ? pendingItems.length
      : null;

  const tabs: EditorialTabItem<DirectoryTabId>[] = [
    { id: 'pending', label: 'Chờ kích hoạt', count: pendingExactCount },
    {
      id: 'directory',
      label: 'Danh bạ CTSV',
      count: !dirLoading && !dirError && !hasDirFilters ? dirPage.totalElements : null,
    },
  ];

  if (activatingAccount) {
    return (
      <ActivateIdentityModal
        key={activatingAccount.accountId}
        client={client}
        account={activatingAccount}
        onClose={() => setActivatingAccount(null)}
        onCreated={(created) => {
          setActivatingAccount(null);
          setActiveTab('directory');
          setBanner({
            tone: 'success',
            text: `Đã kích hoạt hồ sơ CTSV cho ${displayIdentityName(created.fullName, created.email, created.userId)} (${created.email ?? '—'}).`,
            user: created,
          });
          reloadAll();
          onIdentityMutated?.(created);
        }}
      />
    );
  }

  return (
    <AdminDialog
      title="Kích hoạt và quản lý hồ sơ CTSV"
      size="lg"
      busy={Boolean(editingUserId)}
      onClose={handleClose}
      footer={
        <>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            onClick={reloadAll}
          >
            <Icon name="refresh" size={14} /> Tải lại
          </button>
          <button
            type="button"
            className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
            onClick={handleClose}
          >
            Đóng
          </button>
        </>
      }
    >
      <div className={styles.modalStack}>
        {banner && (
          <InlineBanner
            tone={banner.tone}
            title={banner.text}
            action={
              <>
                {banner.user && banner.user.active && (
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnPrimary} ${kitStyles.btnCompact}`}
                    onClick={() => onGrantForUser(banner.user!)}
                  >
                    Cấp quyền cho tài khoản này
                  </button>
                )}
                {banner.showAuthLink && onNavigateAuthAccounts && (
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    onClick={onNavigateAuthAccounts}
                  >
                    Mở Quản trị tài khoản
                  </button>
                )}
                {banner.retryResume && (
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                    onClick={() => {
                      setBanner(null);
                      setResumeRetryTick((t) => t + 1);
                    }}
                  >
                    Thử lại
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
          </InlineBanner>
        )}

        <EditorialTabs
          baseId={tabsBaseId}
          ariaLabel="Danh mục tài khoản chờ kích hoạt và danh bạ CTSV"
          tabs={tabs}
          activeTab={activeTab}
          onSelect={setActiveTab}
        />

        {activeTab === 'pending' && (
          <div
            id={`${tabsBaseId}-panel-pending`}
            role="tabpanel"
            aria-labelledby={`${tabsBaseId}-tab-pending`}
            className={styles.modalStack}
          >
            <FilterBar
              end={
                canManageAuth && onNavigateAuthAccounts ? (
                  <button
                    type="button"
                    className={`${kitStyles.btn} ${kitStyles.btnSecondary}`}
                    onClick={onNavigateAuthAccounts}
                  >
                    <Icon name="plus" size={14} /> Tạo tài khoản đăng nhập
                  </button>
                ) : undefined
              }
            >
              <SearchBox
                id={pendingSearchId}
                label="Tìm tài khoản chờ kích hoạt"
                value={pendingKeyword}
                placeholder="Tìm tên đăng nhập…"
                className={styles.dirSearchGrow}
                onChange={(nextValue) => {
                  setPendingKeyword(nextValue);
                  setPendingPageNum(0);
                }}
              />
            </FilterBar>

            {(pendingLoading && pendingItems.length === 0) || pendingError || (!pendingLoading && pendingItems.length === 0) ? (
              <StatePanel
                loading={pendingLoading && pendingItems.length === 0}
                error={pendingError}
                empty={!pendingLoading && !pendingError && pendingItems.length === 0}
                emptyTitle={
                  pendingKeyword.trim()
                    ? 'Không tìm thấy tài khoản chờ kích hoạt phù hợp'
                    : 'Không có tài khoản chờ kích hoạt'
                }
                emptyMessage={
                  pendingKeyword.trim()
                    ? 'Thử nhập tên đăng nhập khác hoặc xóa từ khóa tìm kiếm.'
                    : 'Tài khoản mới tạo chưa có hồ sơ CTSV sẽ hiển thị tại đây.'
                }
                emptyAction={
                  pendingKeyword.trim() ? (
                    <button
                      type="button"
                      className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                      onClick={() => {
                        setPendingKeyword('');
                        setPendingPageNum(0);
                      }}
                    >
                      Xóa từ khóa
                    </button>
                  ) : undefined
                }
                onRetry={reloadAll}
              />
            ) : (
              <>
                <div className={styles.flatList} aria-label="Danh sách tài khoản chờ kích hoạt">
                  {pendingItems.map((acc) => {
                    const canActivate = acc.active && acc.ctsvAccess;
                    return (
                      <div key={acc.accountId} className={styles.flatRow}>
                        <div className={styles.flatRowMeta}>
                          <div className={styles.pillRow}>
                            <strong className={styles.cellPrimary}>{acc.username}</strong>
                            <StatusTag tone="warn" label="Chờ kích hoạt" />
                            {!acc.active && <StatusTag tone="err" label="Đang khóa" />}
                            {!acc.ctsvAccess && <StatusTag tone="err" label="Chưa mở cổng CTSV" />}
                          </div>
                          <div className={styles.pillRow}>
                            {acc.verifiedProfileLinks.length > 0 ? (
                              acc.verifiedProfileLinks.map((link) => (
                                <StatusTag
                                  key={`${link.sourceSystem}-${link.profileType}-${link.sourceId}`}
                                  tone="muted"
                                  label={`${link.profileType === 'staff' ? 'Cán bộ' : 'Sinh viên'} · ${link.sourceSystem}:${link.sourceId}`}
                                />
                              ))
                            ) : (
                              <span className={styles.fieldHint}>
                                Chưa gắn hồ sơ nguồn (phù hợp tài khoản quản trị).
                              </span>
                            )}
                          </div>
                          {!canActivate && (
                            <span className={styles.fieldHint}>
                              {canManageAuth ? 'Mở Quản trị tài khoản để kiểm tra quyền truy cập CTSV.' : 'Liên hệ quản trị tài khoản để mở quyền truy cập CTSV.'}
                            </span>
                          )}
                          <details className={styles.fieldHint}>
                            <summary>Mã tài khoản</summary>
                            <span className={styles.mono} translate="no">{acc.accountId}</span>
                          </details>
                        </div>
                        <button
                          type="button"
                          className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                          disabled={!canActivate}
                          onClick={() => {
                            cancelPendingHandoff();
                            setActivatingAccount(acc);
                          }}
                        >
                          Kích hoạt
                        </button>
                      </div>
                    );
                  })}
                </div>
                <HasNextPaginationBar
                  page={pendingPage}
                  itemCount={pendingItems.length}
                  disabled={pendingLoading}
                  onPageChange={setPendingPageNum}
                />
              </>
            )}
          </div>
        )}

        {activeTab === 'directory' && (
          <div
            id={`${tabsBaseId}-panel-directory`}
            role="tabpanel"
            aria-labelledby={`${tabsBaseId}-tab-directory`}
            className={styles.modalStack}
          >
            <FilterBar>
              <SearchBox
                id={dirSearchId}
                label="Tìm trong danh bạ CTSV"
                value={dirKeyword}
                placeholder="Họ tên, email, mã CB hoặc MSSV…"
                className={styles.dirSearchGrow}
                onChange={(nextValue) => {
                  setDirKeyword(nextValue);
                  setDirPageNum(0);
                }}
              />

              <label htmlFor={dirActiveId} className={kitStyles.srOnly}>
                Trạng thái tài khoản
              </label>
              <select
                id={dirActiveId}
                className={`${kitStyles.filterSelect} ${styles.dirSelectCompact}${
                  dirActive ? ` ${kitStyles.filterSelectActive}` : ''
                }`}
                value={dirActive}
                onChange={(e) => {
                  setDirActive(e.currentTarget.value);
                  setDirPageNum(0);
                }}
              >
                <option value="">Tất cả trạng thái</option>
                <option value="true">Đang hoạt động</option>
                <option value="false">Đang khóa</option>
              </select>

              <label htmlFor={dirProfileId} className={kitStyles.srOnly}>
                Hồ sơ gắn kèm
              </label>
              <select
                id={dirProfileId}
                className={`${kitStyles.filterSelect} ${styles.dirSelectCompact}${
                  dirProfileType ? ` ${kitStyles.filterSelectActive}` : ''
                }`}
                value={dirProfileType}
                onChange={(e) => {
                  setDirProfileType(e.currentTarget.value);
                  setDirPageNum(0);
                }}
              >
                <option value="">Tất cả hồ sơ</option>
                <option value="staff">Có hồ sơ cán bộ</option>
                <option value="student">Có hồ sơ sinh viên</option>
              </select>

              {hasDirFilters && (
                <button
                  type="button"
                  className={kitStyles.filterResetBtn}
                  onClick={() => {
                    setDirKeyword('');
                    setDirActive('');
                    setDirProfileType('');
                    setDirPageNum(0);
                  }}
                >
                  <Icon name="close" size={13} /> Xóa lọc
                </button>
              )}
            </FilterBar>

            {(dirLoading && dirItems.length === 0) || dirError || (!dirLoading && dirItems.length === 0) ? (
              <StatePanel
                loading={dirLoading && dirItems.length === 0}
                error={dirError}
                empty={!dirLoading && !dirError && dirItems.length === 0}
                emptyTitle={
                  hasDirFilters
                    ? 'Không tìm thấy hồ sơ CTSV phù hợp'
                    : 'Chưa có hồ sơ CTSV nào được kích hoạt'
                }
                emptyMessage={
                  hasDirFilters
                    ? 'Thử điều chỉnh bộ lọc hoặc xóa lọc để xem lại toàn bộ danh bạ.'
                    : 'Chuyển sang tab Chờ kích hoạt để kích hoạt tài khoản mới.'
                }
                emptyAction={
                  hasDirFilters ? (
                    <button
                      type="button"
                      className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                      onClick={() => {
                        setDirKeyword('');
                        setDirActive('');
                        setDirProfileType('');
                        setDirPageNum(0);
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
                <DataTable ariaLabel="Danh bạ tài khoản CTSV đã kích hoạt" busy={dirLoading}>
                  <thead>
                    <tr>
                      <th scope="col">Người dùng</th>
                      <th scope="col">Trạng thái</th>
                      <th scope="col">Hồ sơ nguồn</th>
                      <th scope="col" className={kitStyles.textRight}>
                        Thao tác
                      </th>
                    </tr>
                  </thead>
                  <tbody>
                    {dirItems.map((u) => {
                      const primaryName = displayIdentityName(u.fullName, u.email, u.userId);
                      const subMeta =
                        u.email && u.email.trim() !== primaryName
                          ? `${u.email.trim()} · ID #${u.userId}`
                          : `ID #${u.userId}`;
                      return (
                        <tr key={u.userId}>
                          <td data-label="Người dùng">
                            <div className={styles.cellStack}>
                              <span className={styles.cellPrimary}>{primaryName}</span>
                              <span className={styles.cellSub}>{subMeta}</span>
                            </div>
                          </td>
                          <td data-label="Trạng thái">
                            <StatusTag
                              tone={u.active ? 'ok' : 'err'}
                              label={u.active ? 'Đang hoạt động' : 'Đang khóa'}
                            />
                          </td>
                          <td data-label="Hồ sơ nguồn">
                            <div className={styles.pillRow}>
                              {u.staffId && <StatusTag tone="info" label={`Cán bộ #${u.staffId}`} />}
                              {u.studentId && (
                                <StatusTag tone="muted" label={`Sinh viên #${u.studentId}`} />
                              )}
                              {!u.staffId && !u.studentId && (
                                <span className={styles.fieldHint}>Chưa gắn hồ sơ</span>
                              )}
                            </div>
                          </td>
                          <td
                            data-label="Thao tác"
                            className={`${kitStyles.textRight} ${styles.dirTableActionCell}`}
                          >
                            <div className={styles.rowActions}>
                              <button
                                type="button"
                                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                                onClick={() => {
                                  cancelPendingHandoff();
                                  setEditingUserId(u.userId);
                                }}
                              >
                                Cập nhật
                              </button>
                              <button
                                type="button"
                                className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
                                disabled={!u.active}
                                onClick={() => onGrantForUser(u)}
                              >
                                Cấp quyền
                              </button>
                            </div>
                          </td>
                        </tr>
                      );
                    })}
                  </tbody>
                </DataTable>
                <PaginationBar
                  page={dirPage}
                  disabled={dirLoading}
                  onPageChange={setDirPageNum}
                />
              </>
            )}
          </div>
        )}
      </div>

      {editingUserId && (
        <EditIdentityModal
          client={client}
          userId={editingUserId}
          onClose={() => setEditingUserId('')}
          onUpdated={(updated) => {
            setEditingUserId('');
            setBanner({
              tone: 'success',
              text: `Đã cập nhật hồ sơ CTSV cho ${displayIdentityName(updated.fullName, updated.email, updated.userId)}.`,
              user: updated.active ? updated : undefined,
            });
            reloadAll();
            onIdentityMutated?.(updated);
          }}
        />
      )}
    </AdminDialog>
  );
}
