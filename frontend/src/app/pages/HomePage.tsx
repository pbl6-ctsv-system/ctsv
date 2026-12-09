import type { MouseEvent } from 'react';
import { Button } from '../../shared/ui/Button';
import { Icon } from '../../shared/ui/Icon';
import pageStyles from '../../shared/ui/WorkspacePage.module.css';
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
}

export function HomePage({
  displayName,
  authzState,
  groups,
  modules,
  onNavigate,
  onRetryAuthz,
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

  const isLoading = authzState.status === 'bootstrapping' || authzState.status === 'unauthenticated';

  const statusBadge =
    authzState.status === 'ready'
      ? { tone: pageStyles.badgeSuccess, text: 'Đã kết nối' }
      : isLoading
        ? { tone: pageStyles.badgeNeutral, text: 'Đang kiểm tra quyền' }
        : authzState.status === 'access_denied'
          ? { tone: pageStyles.badgeWarning, text: 'Chưa kích hoạt CTSV' }
          : { tone: pageStyles.badgeDanger, text: 'Tạm gián đoạn' };

  return (
    <div className={pageStyles.page}>
      <header className={pageStyles.heading}>
        <div>
          <p className={pageStyles.eyebrow}>CỔNG CÔNG TÁC SINH VIÊN</p>
          <h1>Không gian làm việc</h1>
          <p className={pageStyles.summary}>
            Xin chào, <strong>{displayName}</strong>. Chọn khu vực được phân công để bắt đầu công việc.
          </p>
        </div>
        <span className={`${pageStyles.badge} ${statusBadge.tone}`}>{statusBadge.text}</span>
      </header>

      {isLoading && (
        <div className={styles.statusBanner} role="status" aria-busy="true">
          <Icon name="clock" size={18} />
          <div>
            <strong>Đang tải quyền truy cập CTSV…</strong>
            <p>Các khu vực và chức năng sẽ xuất hiện ngay khi máy chủ xác minh xong.</p>
          </div>
        </div>
      )}

      {authzState.status === 'ready' && authzState.refreshErrorCode && (
        <div className={styles.errorBanner} role="alert">
          <div>
            <strong>Không thể làm mới quyền truy cập vào lúc này</strong>
            <p>
              {errorMessage(new ApiError(503, authzState.refreshErrorCode))} Hệ thống vẫn giữ danh mục quyền hiện tại.
            </p>
          </div>
          <Button variant="secondary" onClick={onRetryAuthz}>
            Thử lại
          </Button>
        </div>
      )}

      {authzState.status === 'error' && (
        <div className={styles.errorBanner} role="alert">
          <div>
            <strong>Chưa tải được quyền Cổng Công tác Sinh viên</strong>
            <p>
              {errorMessage(new ApiError(503, authzState.errorCode ?? 'DEPENDENCY_UNAVAILABLE'))} Phiên đăng nhập vẫn được giữ nguyên.
            </p>
          </div>
          <Button variant="secondary" onClick={onRetryAuthz}>
            Thử lại
          </Button>
        </div>
      )}

      {authzState.status === 'access_denied' && (
        <div className={styles.warningBanner} role="status">
          <div>
            <strong>Tài khoản chưa được kích hoạt quyền CTSV</strong>
            <p>
              Bạn chưa có hồ sơ hoạt động trong Cổng Công tác Sinh viên. Nếu được cấp quyền Quản trị tài khoản Auth, bạn vẫn có thể truy cập bên dưới.
            </p>
          </div>
        </div>
      )}

      {degradedModules.map((code) => (
        <div key={code} className={styles.warningBanner} role="status">
          <div>
            <strong>Phân hệ {labelForModule(code)} tạm thời gián đoạn</strong>
            <p>
              Hệ thống chưa đọc được phân công của phân hệ này. Các khu vực và màn quản trị khác vẫn hoạt động bình thường.
            </p>
          </div>
          <Button variant="secondary" onClick={onRetryAuthz}>
            Thử lại
          </Button>
        </div>
      ))}

      <section className={styles.card} aria-labelledby="quick-access-heading">
        <header className={styles.cardHeader}>
          <div>
            <h2 id="quick-access-heading">Truy cập nhanh</h2>
            <p>Các khu vực và chức năng hiện được cấp quyền cho tài khoản của bạn.</p>
          </div>
          <span className={styles.metaCount}>{areaGroups.length} nhóm</span>
        </header>

        {areaGroups.length > 0 ? (
          <div className={styles.tableWrap}>
            <table className={styles.table}>
              <thead>
                <tr>
                  <th scope="col">Khu vực</th>
                  <th scope="col">Chức năng được cấp</th>
                  <th scope="col">Trạng thái</th>
                  <th scope="col">Điều hướng</th>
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
                            <Icon name={group.icon === 'shield' ? 'shield' : group.icon === 'grid' ? 'grid' : 'users'} size={16} />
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
                                  className={`${pageStyles.badgeCompact} ${
                                    item.badgeTone === 'warning'
                                      ? pageStyles.badgeDanger
                                      : pageStyles.badgeHistory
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
                          <span className={`${pageStyles.badge} ${pageStyles.badgeDanger}`}>Gián đoạn</span>
                        ) : hasHistoryOnly ? (
                          <span className={`${pageStyles.badge} ${pageStyles.badgeHistory}`}>Có mục chỉ xem lịch sử</span>
                        ) : (
                          <span className={`${pageStyles.badge} ${pageStyles.badgeSuccess}`}>Có quyền truy cập</span>
                        )}
                      </td>
                      <td data-label="Điều hướng">
                        {firstItem && (
                          <a
                            href={firstItem.href}
                            className={styles.openLink}
                            aria-label={isDegradedGroup ? `Xem trạng thái ${group.label}` : `Mở khu vực ${group.label}`}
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
            </table>
          </div>
        ) : (
          <div className={styles.emptyState}>
            <Icon name="check" size={20} />
            <div>
              <strong>Chưa có khu vực được cấp quyền</strong>
              <p>
                {authzState.status === 'ready'
                  ? 'Quyền truy cập sẽ tự động hiển thị tại đây ngay khi bạn có phân công hoặc đợt hoạt động.'
                  : 'Vui lòng kiểm tra trạng thái kích hoạt tài khoản hoặc thử tải lại quyền.'}
              </p>
            </div>
          </div>
        )}
      </section>

      <div className={styles.infoNote}>
        <Icon name="check" size={16} />
        <p>
          Quyền truy cập được đồng bộ trực tiếp theo phân công hiện hành. Người kiêm nhiều vai trò có thể mở song song nhiều khu vực mà không cần chuyển vai trò.
        </p>
      </div>
    </div>
  );
}
