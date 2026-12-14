import { useEffect, useRef, useState, type ReactNode } from 'react';
import { Icon } from '../../shared/ui/Icon';
import dutLogo from '../../shared/assets/dut-logo.png';
import controls from '../../shared/ui/Controls.module.css';
import { isPlainPrimaryClick, type NavGroup } from '../navigation/area-model';
import { Navbar } from '../navigation/Navbar';
import styles from './AppShell.module.css';

export interface AppShellProps {
  username: string;
  displayName?: string;
  busy: boolean;
  onLogout: () => Promise<void>;
  onChangePassword: () => void;
  groups: readonly NavGroup[];
  loadingPermissions?: boolean;
  currentPath: string;
  onNavigate: (href: string) => void;
  skin?: 'dut' | 'legacy' | 'editorial';
  children: ReactNode;
}

export function AppShell({
  username,
  displayName,
  busy,
  onLogout,
  onChangePassword,
  groups,
  loadingPermissions = false,
  currentPath,
  onNavigate,
  skin = 'dut',
  children,
}: AppShellProps) {
  const [collapsed, setCollapsed] = useState(() => {
    try {
      return localStorage.getItem('ctsv.ui.sidebar-collapsed') === 'true';
    } catch {
      return false;
    }
  });
  const [mobileOpen, setMobileOpen] = useState(false);
  const [notificationsOpen, setNotificationsOpen] = useState(false);

  const scrollRef = useRef<HTMLDivElement>(null);
  const mobileToggleRef = useRef<HTMLButtonElement>(null);
  const notifyWrapRef = useRef<HTMLDivElement>(null);
  const notifyBtnRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    scrollRef.current?.scrollTo({ top: 0 });
  }, [currentPath]);

  useEffect(() => {
    if (!notificationsOpen) {
      return;
    }
    const onPointerDown = (event: PointerEvent) => {
      if (event.target instanceof Node && !notifyWrapRef.current?.contains(event.target)) {
        setNotificationsOpen(false);
      }
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key === 'Escape') {
        event.stopPropagation();
        setNotificationsOpen(false);
        notifyBtnRef.current?.focus();
      }
    };
    document.addEventListener('pointerdown', onPointerDown);
    document.addEventListener('keydown', onKeyDown);
    return () => {
      document.removeEventListener('pointerdown', onPointerDown);
      document.removeEventListener('keydown', onKeyDown);
    };
  }, [notificationsOpen]);

  function updateCollapsed(next: boolean) {
    setCollapsed(next);
    try {
      localStorage.setItem('ctsv.ui.sidebar-collapsed', String(next));
    } catch {
      // Ignore private browsing storage restrictions
    }
  }

  function handleNavigate(href: string) {
    setMobileOpen(false);
    setNotificationsOpen(false);
    onNavigate(href);
  }

  const shownName = displayName && displayName.trim() ? displayName : username;

  return (
    <div className={styles.shell}>
      <a
        className={styles.skip}
        href="#ctsv-main"
        onClick={(event) => {
          event.preventDefault();
          document.getElementById('ctsv-main')?.focus();
        }}
      >
        Đến nội dung chính
      </a>

      <div
        className={`${styles.frame}${collapsed ? ` ${styles.collapsed}` : ''}${mobileOpen ? ` ${styles.mobileOpen}` : ''}`}
      >
        <button
          type="button"
          className={styles.sidebarToggle}
          aria-expanded={!collapsed}
          aria-controls="workspace-navigation"
          aria-label={collapsed ? 'Mở rộng thanh điều hướng' : 'Thu gọn thanh điều hướng'}
          title={collapsed ? 'Mở rộng thanh điều hướng' : 'Thu gọn thanh điều hướng'}
          onClick={() => updateCollapsed(!collapsed)}
        >
          <Icon name={collapsed ? 'panel-left-open' : 'panel-left-close'} size={15} />
        </button>

        <aside
          className={styles.sidebar}
          aria-label="Không gian làm việc"
          onKeyDown={(event) => {
            if (event.key === 'Escape' && mobileOpen && !notificationsOpen) {
              setMobileOpen(false);
              mobileToggleRef.current?.focus();
            }
          }}
        >
          <div className={styles.brandBar}>
            <a
              className={styles.brand}
              href="/"
              aria-label="DUT · Trang chủ"
              title="DUT · Công tác Sinh viên"
              onClick={(event) => {
                if (isPlainPrimaryClick(event)) {
                  event.preventDefault();
                  handleNavigate('/');
                }
              }}
            >
              <img src={dutLogo} alt="Logo DUT" />
              <span>
                <strong>DUT</strong>
                <small>Công tác Sinh viên</small>
              </span>
            </a>

            <button
              ref={mobileToggleRef}
              id="navigation-toggle"
              type="button"
              className={styles.mobileToggle}
              aria-expanded={mobileOpen}
              aria-controls="workspace-navigation"
              aria-label={mobileOpen ? 'Đóng menu' : 'Mở menu'}
              onClick={() => setMobileOpen((open) => !open)}
            >
              <Icon name={mobileOpen ? 'close' : 'menu'} size={18} />
            </button>
          </div>

          <button
            type="button"
            className={styles.roleShortcut}
            title="Không gian làm việc"
            aria-label="Mở rộng không gian làm việc"
            onClick={() => updateCollapsed(false)}
          >
            <Icon name="layers" size={17} />
          </button>

          <div className={styles.sidebarBody}>
            <div className={styles.identity}>
              <Icon name="layers" size={18} />
              <strong>Cổng Công tác Sinh viên</strong>
            </div>

            <div className={styles.menuLabel}>CHỨC NĂNG</div>

            <Navbar
              groups={groups}
              loading={loadingPermissions}
              currentPath={currentPath}
              collapsed={collapsed && !mobileOpen}
              onExpand={() => updateCollapsed(false)}
              onNavigate={handleNavigate}
            />

            <div className={styles.accountDock} aria-label="Tài khoản và đăng xuất">
              <div className={styles.accountRow}>
                <div className={styles.accountIdentity} title={`${shownName} (${username})`}>
                  <Icon name="user-circle" size={16} />
                  <span className={styles.accountName}>{shownName}</span>
                </div>

                <div ref={notifyWrapRef} className={styles.notifyWrap}>
                  <button
                    ref={notifyBtnRef}
                    type="button"
                    className={`${styles.notifyBtn}${notificationsOpen ? ` ${styles.notifyBtnActive}` : ''}`}
                    aria-label="Thông báo"
                    title="Thông báo"
                    aria-haspopup="dialog"
                    aria-expanded={notificationsOpen}
                    onClick={() => setNotificationsOpen((open) => !open)}
                  >
                    <Icon name="bell" size={16} />
                  </button>

                  {notificationsOpen && (
                    <div className={styles.notifyPopover} role="dialog" aria-label="Thông báo">
                      <div className={styles.notifyHead}>
                        <strong>Thông báo</strong>
                        <button
                          type="button"
                          className={styles.notifyClose}
                          aria-label="Đóng thông báo"
                          onClick={() => {
                            setNotificationsOpen(false);
                            notifyBtnRef.current?.focus();
                          }}
                        >
                          <Icon name="close" size={14} />
                        </button>
                      </div>
                      <div className={styles.notifyBody}>
                        <span className={styles.notifyEmptyIcon} aria-hidden="true">
                          <Icon name="bell" size={17} />
                        </span>
                        <strong>Hiện chưa có thông báo mới</strong>
                        <span>Các cập nhật mới từ hệ thống sẽ hiển thị tại đây.</span>
                      </div>
                      <div className={styles.notifyFoot}>
                        <a
                          href="/thong-bao"
                          className={styles.notifyAllLink}
                          onClick={(event) => {
                            if (isPlainPrimaryClick(event)) {
                              event.preventDefault();
                              handleNavigate('/thong-bao');
                            }
                          }}
                        >
                          Xem tất cả thông báo
                        </a>
                      </div>
                    </div>
                  )}
                </div>
              </div>

              <button type="button" className={styles.logoutBtn} title="Đổi mật khẩu"
                aria-label="Đổi mật khẩu" disabled={busy} onClick={onChangePassword}>
                <Icon name="lock" size={16} /><span>Đổi mật khẩu</span>
              </button>
              <button
                type="button"
                className={styles.logoutBtn}
                title="Đăng xuất"
                aria-label="Đăng xuất"
                disabled={busy}
                onClick={() => void onLogout()}
              >
                <Icon name="logout" size={16} />
                <span>Đăng xuất</span>
              </button>
            </div>
          </div>
        </aside>

        <section className={`${styles.content}${skin === 'editorial' ? ` ${styles.contentEditorial}` : ''}`}>
          <div
            className={`${styles.scrollPane}${skin === 'editorial' ? ` ${styles.scrollPaneEditorial}` : ''}`}
            ref={scrollRef}
          >
            <main
              id="ctsv-main"
              tabIndex={-1}
              data-content-skin={skin}
              className={
                skin === 'editorial'
                  ? `${styles.main} ${styles.mainEditorial}`
                  : `${styles.main} ${controls.controls}`
              }
            >
              {children}
            </main>
          </div>
        </section>
      </div>
    </div>
  );
}
