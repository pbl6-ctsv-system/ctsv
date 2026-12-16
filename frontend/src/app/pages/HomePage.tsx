import type { MouseEvent } from 'react';
import { Icon } from '../../shared/ui/Icon';
import {
  DataTable,
  NoticeBanner,
  SplitWorkspace,
  StatePanel,
  StatusTag,
  kitStyles,
  type StatusTagTone,
} from '../../shared/ui/kit';
import { errorMessage } from '../../shared/api/error-message';
import { ApiError } from '../../shared/auth/auth-client.mjs';
import type { AuthzStoreState, SubsystemCode } from '../../shared/authz/authzTypes';
import { isPlainPrimaryClick, type NavGroup, type SubsystemModuleDescriptor } from '../navigation/area-model';
import styles from './HomePage.module.css';

export interface HomePageProps {
  displayName: string;
  authzState: AuthzStoreState;
  groups: readonly NavGroup[];
  modules: readonly SubsystemModuleDescriptor[];
  onNavigate: (href: string) => void;
  onRetryAuthz: () => void;
  loadingAdditionalAreas?: boolean;
}

export function HomePage({
  displayName,
  authzState,
  groups,
  modules,
  onNavigate,
  onRetryAuthz,
  loadingAdditionalAreas = false,
}: HomePageProps) {
  const areaGroups = groups.filter((group) => group.id !== 'home');
  const degradedModules =
    authzState.status === 'ready' && authzState.snapshot
      ? authzState.snapshot.degradedModules
      : [];

  function labelForModule(code: SubsystemCode): string {
    return modules.find((m) => m.code === code)?.label ?? code;
  }

  function handleLinkClick(event: MouseEvent<HTMLAnchorElement>, href: string) {
    if (!isPlainPrimaryClick(event)) {
      return;
    }
    event.preventDefault();
    onNavigate(href);
  }

  const isLoading = loadingAdditionalAreas || authzState.status === 'bootstrapping' || authzState.status === 'unauthenticated';

  const statusBadge: { tone: StatusTagTone; label: string } =
    authzState.status === 'ready'
      ? { tone: 'ok', label: 'Đã kết nối' }
      : isLoading
        ? { tone: 'muted', label: 'Đang kiểm tra quyền' }
        : authzState.status === 'access_denied'
          ? { tone: 'warn', label: 'Chưa kích hoạt CTSV' }
          : { tone: 'err', label: 'Tạm gián đoạn' };

  return (
    <SplitWorkspace wide>
      <header className={styles.pageHeader}>
        <div className={styles.titleGroup}>
          <h1 className={styles.pageTitle}>Tổng quan</h1>
          <p className={styles.greeting}>
            Xin chào, <strong>{displayName}</strong>
          </p>
        </div>
        <StatusTag tone={statusBadge.tone} label={statusBadge.label} />
      </header>

      {isLoading && (
        <NoticeBanner tone="info" title="Đang tải quyền truy cập CTSV…">
          <span>Các khu vực và chức năng sẽ xuất hiện ngay khi máy chủ xác minh xong.</span>
        </NoticeBanner>
      )}

      {authzState.status === 'ready' && authzState.refreshErrorCode && (
        <NoticeBanner
          tone="err"
          title="Không thể làm mới quyền truy cập vào lúc này"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={onRetryAuthz}
            >
              Thử lại
            </button>
          }
        >
          <span>
            {errorMessage(new ApiError(503, authzState.refreshErrorCode))} Hệ thống vẫn giữ danh
            mục quyền hiện tại.
          </span>
        </NoticeBanner>
      )}

      {authzState.status === 'error' && (
        <NoticeBanner
          tone="err"
          title="Chưa tải được quyền Cổng Công tác Sinh viên"
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={onRetryAuthz}
            >
              Thử lại
            </button>
          }
        >
          <span>
            {errorMessage(new ApiError(503, authzState.errorCode ?? 'DEPENDENCY_UNAVAILABLE'))}{' '}
            Phiên đăng nhập vẫn được giữ nguyên.
          </span>
        </NoticeBanner>
      )}

      {authzState.status === 'access_denied' && (
        <NoticeBanner tone="warn" title="Tài khoản chưa được kích hoạt quyền CTSV">
          <span>
            Bạn chưa có hồ sơ hoạt động trong Cổng Công tác Sinh viên. Nếu được cấp quyền Quản trị
            tài khoản Auth, bạn vẫn có thể truy cập bên dưới.
          </span>
        </NoticeBanner>
      )}

      {degradedModules.map((code) => (
        <NoticeBanner
          key={code}
          tone="warn"
          title={`Phân hệ ${labelForModule(code)} tạm thời gián đoạn`}
          action={
            <button
              type="button"
              className={`${kitStyles.btn} ${kitStyles.btnSecondary} ${kitStyles.btnCompact}`}
              onClick={onRetryAuthz}
            >
              Thử lại
            </button>
          }
        >
          <span>
            Hệ thống chưa đọc được phân công của phân hệ này. Các khu vực và màn quản trị khác vẫn
            hoạt động bình thường.
          </span>
        </NoticeBanner>
      ))}

      <section className={styles.section} aria-labelledby="quick-access-heading">
        <div className={styles.sectionHead}>
          <h2 id="quick-access-heading" className={styles.sectionTitle}>
            Truy cập nhanh
          </h2>
          <span className={styles.sectionMeta}>{areaGroups.length} nhóm</span>
        </div>

        {areaGroups.length > 0 ? (
          <DataTable ariaLabel="Danh sách khu vực truy cập nhanh">
            <thead>
              <tr>
                <th scope="col">Khu vực</th>
                <th scope="col">Chức năng được cấp</th>
                <th scope="col">Trạng thái</th>
                <th scope="col" className={kitStyles.textRight}>
                  Điều hướng
                </th>
              </tr>
            </thead>
            <tbody>
              {areaGroups.map((group) => {
                const firstItem = group.items[0];
                const isDegradedGroup = group.id === 'degraded-subsystems';
                const hasHistoryOnly = group.items.some((item) => item.mode === 'HISTORY_ONLY');
                return (
                  <tr key={group.id}>
                    <td data-label="Khu vực">
                      <div className={styles.areaName}>
                        <span className={styles.areaIcon} aria-hidden="true">
                          <Icon
                            name={
                              group.icon === 'shield'
                                ? 'shield'
                                : group.icon === 'grid'
                                  ? 'grid'
                                  : 'users'
                            }
                            size={15}
                          />
                        </span>
                        <strong>{group.label}</strong>
                      </div>
                    </td>
                    <td data-label="Chức năng được cấp">
                      <div className={styles.linkList}>
                        {group.items.map((item) => (
                          <a
                            key={item.id}
                            href={item.href}
                            className={styles.pillLink}
                            onClick={(event) => handleLinkClick(event, item.href)}
                          >
                            <span>{item.label}</span>
                            {item.badge && (
                              <span
                                className={`${styles.inlineTag} ${
                                  item.badgeTone === 'warning'
                                    ? styles.inlineTagErr
                                    : styles.inlineTagWarn
                                }`}
                              >
                                {item.badge}
                              </span>
                            )}
                          </a>
                        ))}
                      </div>
                    </td>
                    <td data-label="Trạng thái">
                      {isDegradedGroup ? (
                        <StatusTag tone="err" label="Gián đoạn" />
                      ) : hasHistoryOnly ? (
                        <StatusTag tone="warn" label="Có mục chỉ xem lịch sử" />
                      ) : (
                        <StatusTag tone="ok" label="Có quyền truy cập" />
                      )}
                    </td>
                    <td data-label="Điều hướng" className={kitStyles.textRight}>
                      {firstItem && (
                        <a
                          href={firstItem.href}
                          className={styles.openLink}
                          aria-label={
                            isDegradedGroup
                              ? `Xem trạng thái ${group.label}`
                              : `Mở khu vực ${group.label}`
                          }
                          onClick={(event) => handleLinkClick(event, firstItem.href)}
                        >
                          <span>{isDegradedGroup ? 'Xem trạng thái' : 'Mở khu vực'}</span>
                          <Icon name="arrow" size={14} />
                        </a>
                      )}
                    </td>
                  </tr>
                );
              })}
            </tbody>
          </DataTable>
        ) : (
          <StatePanel
            loading={isLoading}
            empty={!isLoading}
            emptyTitle="Chưa có khu vực được cấp quyền"
            emptyMessage={
              authzState.status === 'ready'
                ? 'Quyền truy cập sẽ tự động hiển thị tại đây ngay khi bạn có phân công hoặc đợt hoạt động.'
                : 'Vui lòng kiểm tra trạng thái kích hoạt tài khoản hoặc thử tải lại quyền.'
            }
          />
        )}
      </section>
    </SplitWorkspace>
  );
}
