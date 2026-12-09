import { useCallback, useEffect, useId, useRef, useState } from 'react';
import { errorMessage } from '../../../shared/api/error-message';
import type { AuthClient } from '../../../shared/types/api';
import { Button } from '../../../shared/ui/Button';
import { Icon } from '../../../shared/ui/Icon';
import { listIdentities, listUnactivatedAccounts } from './authzAdminApi';
import {
  AdminDialog,
  HasNextPaginationBar,
  InlineBanner,
  OffsetPaginationBar,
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

const RESUME_SCAN_PAGE_SIZE = 100;
const RESUME_MAX_SCAN_PAGES = 10;

export function IdentityDirectoryModal({
  client,
  canManageAuth,
  initialActivateAccountId,
  onConsumeActivateAccountId,
  onNavigateAuthAccounts,
  onGrantForUser,
  onClose,
}: {
  client: AuthClient;
  canManageAuth: boolean;
  initialActivateAccountId?: string;
  onConsumeActivateAccountId?: () => void;
  onNavigateAuthAccounts?: () => void;
  onGrantForUser: (user: IdentitySummaryResponse) => void;
  onClose: () => void;
}) {
  const pendingSearchId = useId();
  const dirSearchId = useId();
  const dirActiveId = useId();
  const dirProfileId = useId();

  const [pendingKeyword, setPendingKeyword] = useState('');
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
        keyword: pendingKeyword.trim() || undefined,
        page: pendingPageNum,
        size: 10,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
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
  }, [client, pendingKeyword, pendingPageNum, reloadTick]);

  useEffect(() => {
    const controller = new AbortController();
    setDirLoading(true);
    setDirError(null);
    listIdentities(
      client,
      {
        keyword: dirKeyword.trim() || undefined,
        active: dirActive || undefined,
        profileType: dirProfileType || undefined,
        page: dirPageNum,
        size: 10,
      },
      controller.signal,
    )
      .then((res) => {
        if (!controller.signal.aborted) {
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
  }, [client, dirKeyword, dirActive, dirProfileType, dirPageNum, reloadTick]);

  // Resume activation cleanly via uniform page-size scan (page=0..9, size=100) with AbortController
  useEffect(() => {
    if (!initialActivateAccountId || resumeHandledRef.current === initialActivateAccountId) {
      return;
    }
    const controller = new AbortController();
    (async () => {
      try {
        let matched: UnactivatedAccountResponse | null = null;
        for (let page = 0; page < RESUME_MAX_SCAN_PAGES; page += 1) {
          const res = await listUnactivatedAccounts(
            client,
            { page, size: RESUME_SCAN_PAGE_SIZE },
            controller.signal,
          );
          if (controller.signal.aborted) {
            return;
          }
          const found = res.items.find((a) => a.accountId === initialActivateAccountId);
          if (found) {
            matched = found;
            break;
          }
          if (!res.page.hasNext) {
            break;
          }
        }
        if (controller.signal.aborted) {
          return;
        }
        resumeHandledRef.current = initialActivateAccountId;
        onConsumeRef.current?.();
        if (!matched) {
          setBanner({
            tone: 'warning',
            text: `Tài khoản Auth ${initialActivateAccountId} không nằm trong danh sách chờ kích hoạt.`,
            detail: 'Tài khoản này có thể đã được kích hoạt L1A trước đó hoặc chưa tồn tại.',
          });
          return;
        }
        if (!matched.active || !matched.ctsvAccess) {
          const reasons: string[] = [];
          if (!matched.active) {
            reasons.push('tài khoản Auth đang bị khóa');
          }
          if (!matched.ctsvAccess) {
            reasons.push('chưa được cấp vai trò cổng CTSV_USER');
          }
          setBanner({
            tone: 'warning',
            text: `Chưa thể kích hoạt L1A cho ${matched.username} (${reasons.join(' và ')}).`,
            detail:
              'Vui lòng mở Quản trị tài khoản Auth để mở khóa hoặc cấp vai trò CTSV_USER, sau đó quay lại kích hoạt tiếp đúng tài khoản này.',
            showAuthLink: canManageAuth && hasAuthAccountsLink,
          });
          return;
        }
        setActivatingAccount(matched);
      } catch (err) {
        if (!controller.signal.aborted) {
          setBanner({
            tone: 'danger',
            text: 'Không thể tra cứu tài khoản chờ kích hoạt L1A.',
            detail: errorMessage(err),
            retryResume: true,
          });
        }
      }
    })();
    return () => controller.abort();
  }, [client, initialActivateAccountId, canManageAuth, hasAuthAccountsLink, resumeRetryTick]);

  const reloadAll = useCallback(() => {
    setReloadTick((t) => t + 1);
  }, []);

  const handleClose = useCallback(() => {
    onConsumeRef.current?.();
    onClose();
  }, [onClose]);

  return (
    <AdminDialog
      title="Danh tính L1A & Kích hoạt tài khoản CTSV"
      size="lg"
      busy={Boolean(activatingAccount || editingUserId)}
      onClose={handleClose}
      footer={
        <>
          <Button variant="secondary" onClick={reloadAll}>
            <Icon name="refresh" size={14} /> Tải lại
          </Button>
          <Button variant="primary" onClick={handleClose}>
            Đóng
          </Button>
        </>
      }
    >
      <div className={styles.formStack}>
        {banner && (
          <InlineBanner
            tone={banner.tone}
            title={banner.text}
            action={
              <>
                {banner.user && banner.user.active && (
                  <Button
                    variant="primary"
                    className={styles.compactBtn}
                    onClick={() => onGrantForUser(banner.user!)}
                  >
                    Cấp quyền cho tài khoản này
                  </Button>
                )}
                {banner.showAuthLink && onNavigateAuthAccounts && (
                  <Button
                    variant="secondary"
                    className={styles.compactBtn}
                    onClick={onNavigateAuthAccounts}
                  >
                    Mở Quản trị tài khoản
                  </Button>
                )}
                {banner.retryResume && (
                  <Button
                    variant="secondary"
                    className={styles.compactBtn}
                    onClick={() => {
                      setBanner(null);
                      setResumeRetryTick((t) => t + 1);
                    }}
                  >
                    Thử lại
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

        <section className={styles.subCard} aria-label="Tài khoản Auth chờ kích hoạt L1A">
          <div className={styles.toolbar}>
            <div>
              <h3>Tài khoản Auth chờ kích hoạt L1A</h3>
              <p className={styles.fieldHint}>
                Tài khoản đã tạo ở lớp Auth nhưng chưa kích hoạt hồ sơ CTSV. Chọn đúng tài khoản để
                tiếp tục kích hoạt mà không tạo trùng Auth.
              </p>
            </div>
            {canManageAuth && onNavigateAuthAccounts && (
              <Button
                variant="secondary"
                className={styles.compactBtn}
                onClick={onNavigateAuthAccounts}
              >
                <Icon name="plus" size={14} /> Tạo tài khoản Auth
              </Button>
            )}
          </div>

          <div className={styles.filterField}>
            <label htmlFor={pendingSearchId}>Tìm tài khoản chờ kích hoạt</label>
            <input
              id={pendingSearchId}
              type="search"
              value={pendingKeyword}
              placeholder="Nhập tên đăng nhập Auth…"
              onChange={(e) => {
                setPendingKeyword(e.currentTarget.value);
                setPendingPageNum(0);
              }}
            />
          </div>

          {pendingLoading || pendingError || pendingItems.length === 0 ? (
            <StatePanel
              loading={pendingLoading}
              error={pendingError}
              empty={!pendingLoading && !pendingError && pendingItems.length === 0}
              emptyTitle="Không có tài khoản chờ kích hoạt"
              emptyMessage="Mọi tài khoản Auth phù hợp bộ lọc đã được kích hoạt L1A hoặc chưa có tài khoản mới."
              onRetry={reloadAll}
            />
          ) : (
            <div className={styles.formStack}>
              {pendingItems.map((acc) => {
                const canActivate = acc.active && acc.ctsvAccess;
                return (
                  <div key={acc.accountId} className={styles.pendingItem}>
                    <div className={styles.cellStack}>
                      <div className={styles.pillRow}>
                        <strong className={styles.cellPrimary}>{acc.username}</strong>
                        <span className={`${styles.badgeInline} ${styles.badgeScheduled}`}>
                          Auth đã tạo · Chờ kích hoạt L1A
                        </span>
                        {!acc.active && (
                          <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                            Auth đang khóa
                          </span>
                        )}
                        {!acc.ctsvAccess && (
                          <span className={`${styles.badgeInline} ${styles.badgeDanger}`}>
                            Thiếu cổng CTSV_USER
                          </span>
                        )}
                      </div>
                      <span className={`${styles.cellSub} ${styles.mono}`}>
                        accountId: {acc.accountId}
                      </span>
                      <div className={styles.pillRow}>
                        {acc.verifiedProfileLinks.length > 0 ? (
                          acc.verifiedProfileLinks.map((link) => (
                            <span
                              key={`${link.sourceSystem}-${link.profileType}-${link.sourceId}`}
                              className={`${styles.badgeInline} ${styles.badgeEnded}`}
                            >
                              {link.profileType === 'staff' ? 'Cán bộ' : 'Sinh viên'} ·{' '}
                              {link.sourceSystem}:{link.sourceId}
                            </span>
                          ))
                        ) : (
                          <span className={styles.fieldHint}>
                            Chưa có liên kết hồ sơ nguồn (phù hợp tài khoản quản trị thuần).
                          </span>
                        )}
                      </div>
                    </div>
                    <Button
                      variant="primary"
                      className={styles.compactBtn}
                      disabled={!canActivate}
                      onClick={() => setActivatingAccount(acc)}
                    >
                      Kích hoạt L1A
                    </Button>
                  </div>
                );
              })}
              <HasNextPaginationBar
                page={pendingPage}
                itemCount={pendingItems.length}
                disabled={pendingLoading}
                onPageChange={setPendingPageNum}
              />
            </div>
          )}
        </section>

        <section className={styles.subCard} aria-label="Danh bạ danh tính L1A">
          <h3>Danh bạ danh tính L1A đã kích hoạt</h3>
          <div className={styles.filterGrid}>
            <div className={styles.filterField}>
              <label htmlFor={dirSearchId}>Từ khóa</label>
              <input
                id={dirSearchId}
                type="search"
                value={dirKeyword}
                placeholder="Họ tên, email, mã CB hoặc MSSV…"
                onChange={(e) => {
                  setDirKeyword(e.currentTarget.value);
                  setDirPageNum(0);
                }}
              />
            </div>
            <div className={styles.filterField}>
              <label htmlFor={dirActiveId}>Trạng thái</label>
              <select
                id={dirActiveId}
                value={dirActive}
                onChange={(e) => {
                  setDirActive(e.currentTarget.value);
                  setDirPageNum(0);
                }}
              >
                <option value="">Tất cả</option>
                <option value="true">Đang hoạt động</option>
                <option value="false">Đang khóa</option>
              </select>
            </div>
            <div className={styles.filterField}>
              <label htmlFor={dirProfileId}>Hồ sơ gắn kèm</label>
              <select
                id={dirProfileId}
                value={dirProfileType}
                onChange={(e) => {
                  setDirProfileType(e.currentTarget.value);
                  setDirPageNum(0);
                }}
              >
                <option value="">Tất cả</option>
                <option value="staff">Có hồ sơ cán bộ</option>
                <option value="student">Có hồ sơ sinh viên</option>
              </select>
            </div>
          </div>

          {dirLoading || dirError || dirItems.length === 0 ? (
            <StatePanel
              loading={dirLoading}
              error={dirError}
              empty={!dirLoading && !dirError && dirItems.length === 0}
              emptyTitle="Không tìm thấy danh tính L1A"
              emptyMessage="Thử điều chỉnh bộ lọc hoặc kích hoạt tài khoản Auth chờ phía trên."
              onRetry={reloadAll}
            />
          ) : (
            <>
              <div className={styles.tableScroll}>
                <table className={styles.dataTable}>
                  <thead>
                    <tr>
                      <th scope="col">Người dùng</th>
                      <th scope="col">Trạng thái</th>
                      <th scope="col">Hồ sơ nguồn</th>
                      <th scope="col">Thao tác</th>
                    </tr>
                  </thead>
                  <tbody>
                    {dirItems.map((u) => (
                      <tr key={u.userId}>
                        <td>
                          <div className={styles.cellStack}>
                            <span className={styles.cellPrimary}>
                              {displayIdentityName(u.fullName, u.email, u.userId)}
                            </span>
                            <span className={styles.cellSub}>
                              {u.email ?? '—'} · ID #{u.userId}
                            </span>
                          </div>
                        </td>
                        <td>
                          <span
                            className={`${styles.badgeInline} ${u.active ? styles.badgeActive : styles.badgeDanger}`}
                          >
                            {u.active ? 'Đang hoạt động' : 'Đang khóa'}
                          </span>
                        </td>
                        <td>
                          <div className={styles.pillRow}>
                            {u.staffId && (
                              <span className={`${styles.badgeInline} ${styles.badgeActive}`}>
                                Cán bộ #{u.staffId}
                              </span>
                            )}
                            {u.studentId && (
                              <span className={`${styles.badgeInline} ${styles.badgeEnded}`}>
                                Sinh viên #{u.studentId}
                              </span>
                            )}
                            {!u.staffId && !u.studentId && (
                              <span className={styles.fieldHint}>Chưa gắn hồ sơ</span>
                            )}
                          </div>
                        </td>
                        <td>
                          <div className={styles.actionGroup}>
                            <Button
                              variant="secondary"
                              className={styles.compactBtn}
                              onClick={() => setEditingUserId(u.userId)}
                            >
                              Sửa danh tính
                            </Button>
                            <Button
                              variant="secondary"
                              className={styles.compactBtn}
                              disabled={!u.active}
                              onClick={() => onGrantForUser(u)}
                            >
                              Cấp quyền
                            </Button>
                          </div>
                        </td>
                      </tr>
                    ))}
                  </tbody>
                </table>
              </div>
              <OffsetPaginationBar
                page={dirPage}
                disabled={dirLoading}
                onPageChange={setDirPageNum}
              />
            </>
          )}
        </section>
      </div>

      {activatingAccount && (
        <ActivateIdentityModal
          client={client}
          account={activatingAccount}
          onClose={() => setActivatingAccount(null)}
          onCreated={(created) => {
            setActivatingAccount(null);
            setBanner({
              tone: 'success',
              text: `Đã kích hoạt hồ sơ CTSV (L1A) cho ${displayIdentityName(created.fullName, created.email, created.userId)} (${created.email ?? '—'}).`,
              user: created,
            });
            reloadAll();
          }}
        />
      )}

      {editingUserId && (
        <EditIdentityModal
          client={client}
          userId={editingUserId}
          onClose={() => setEditingUserId('')}
          onUpdated={(updated) => {
            setEditingUserId('');
            setBanner({
              tone: 'success',
              text: `Đã cập nhật danh tính L1A cho ${displayIdentityName(updated.fullName, updated.email, updated.userId)}.`,
              user: updated.active ? updated : undefined,
            });
            reloadAll();
          }}
        />
      )}
    </AdminDialog>
  );
}
