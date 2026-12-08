import { useState } from 'react';
import type { ReactNode } from 'react';
import type { AuthSession } from '../runtime.ts';
import type { AuthzState } from '../../shared/authz/types.ts';
import { Icon } from '../../shared/ui/index.tsx';
import { ApiError } from '../../shared/api/ApiClient.ts';
import { navigation } from '../navigation/access.ts';
import { Navbar } from '../navigation/Navbar.tsx';
import { Link } from '../../shared/navigation/browserRoute.tsx';
import styles from './AppShell.module.css';
export function AppShell({ session, state, route, children }: { session: AuthSession; state: AuthzState; route: string; children: ReactNode }) {
  const [collapsed, setCollapsed] = useState(false);
  const [mobileOpen, setMobileOpen] = useState(false);
  const [simulationBusy, setSimulationBusy] = useState(false);
  const { account, store, simulation } = session;
  const visibleSnapshot = state.status === 'ready' ? state.snapshot : null;
  const areas = visibleSnapshot ? navigation(visibleSnapshot).filter(n => n.id !== 'home').length : 0;
  async function simulateChange() {
    if (!simulation) return;
    setSimulationBusy(true);
    const changed = !simulation.isChanged(); simulation.setChanged(changed);
    if (!changed) await store.bootstrap();
    else {
      const items = state.snapshot ? navigation(state.snapshot) : [];
      const target = items.find(n => n.id === 'management-DRL' || n.id === 'don-vi' || n.id === 'lop')?.href ?? items.find(n => n.id !== 'home')?.href ?? '/';
      try { await store.request({ method: 'GET', path: '/api/ctsv/demo/thay-doi-quyen', contextPath: target }); }
      catch (error) { if (!(error instanceof ApiError)) throw error; }
    }
    setSimulationBusy(false);
  }
  return <div className={`workspace-app ${styles.shell}`}>
    <a className="skip-link" href="#main-content" onClick={event => { event.preventDefault(); document.getElementById('main-content')?.focus(); }}>Đến nội dung chính</a>
    <div className={`${styles.frame}${collapsed ? ` ${styles.collapsed}` : ''}${mobileOpen ? ` ${styles.mobileOpen}` : ''}`}>
      <button type="button" className={styles.sidebarToggle} aria-expanded={!collapsed} aria-controls="workspace-navigation"
        aria-label={collapsed ? 'Mở rộng thanh điều hướng' : 'Thu gọn thanh điều hướng'} title={collapsed ? 'Mở rộng thanh điều hướng' : 'Thu gọn thanh điều hướng'} onClick={() => setCollapsed(!collapsed)}>
        <Icon name={collapsed ? 'panel-left-open' : 'panel-left-close'} />
      </button>
      <aside className={styles.sidebar} onKeyDown={event => { if (event.key === 'Escape' && mobileOpen) { setMobileOpen(false); document.getElementById('navigation-toggle')?.focus(); } }}>
        <div className={styles.brandBar}>
          <Link href="/" className={styles.brand} aria-label="DUT · Trang chủ" title="DUT · Công tác Sinh viên" onClick={() => setMobileOpen(false)}>
            <img src="/ui/assets/images/dut-logo.png" alt="Logo DUT" /><span><strong>DUT</strong><small>Công tác Sinh viên</small></span>
          </Link>
          <button id="navigation-toggle" type="button" className={styles.mobileToggle} aria-expanded={mobileOpen} aria-controls="workspace-navigation" aria-label={mobileOpen ? 'Đóng menu' : 'Mở menu'} onClick={() => setMobileOpen(!mobileOpen)}><Icon name={mobileOpen ? 'x' : 'menu'} /></button>
        </div>
        <button type="button" className={styles.roleShortcut} title="Không gian làm việc" aria-label="Mở rộng không gian làm việc" onClick={() => setCollapsed(false)}><Icon name="layers" /></button>
        <div className={styles.sidebarBody}>
          <div className={styles.identity}><Icon name="layers" /><div><span className={styles.identityLabel}>Không gian làm việc</span><strong>Cổng Công tác Sinh viên</strong><small>{visibleSnapshot ? `${areas} khu vực được cấp quyền` : 'Đang kiểm tra quyền truy cập'}</small></div></div>
          <div className={styles.menuLabel}>CHỨC NĂNG</div>
          <Navbar snapshot={visibleSnapshot} route={route} collapsed={collapsed} onExpand={() => setCollapsed(false)} onNavigate={() => setMobileOpen(false)} />
          <nav className={styles.accountDock} aria-label="Tài khoản và đăng xuất">
            <div className={styles.accountRow} title={`${account.displayName} (${account.username})`}><Icon name="circle-user-round" /><span>{account.displayName}</span></div>
            <button type="button" className={styles.logoutBtn} title="Đăng xuất" aria-label="Đăng xuất" onClick={() => store.signOut()}><Icon name="log-out" /><span>Đăng xuất</span></button>
          </nav>
        </div>
      </aside>
      <section className={styles.content}>
        <div className={styles.demo}><span><strong>CỔNG CTSV</strong> · <code>{state.snapshot?.authzRevision ?? 'Đang tải quyền'}</code></span>
          {simulation && <div className={styles.demoControls}>
            <button type="button" className={styles.demoBtn} disabled={state.refreshing || simulationBusy} onClick={() => { void store.bootstrap(); }}>Kiểm tra lại quyền</button>
            <button type="button" className={`${styles.demoBtn}${simulation.isDegraded() ? ` ${styles.demoBtnAlert}` : ''}`} disabled={state.refreshing || simulationBusy} aria-pressed={simulation.isDegraded()}
              onClick={() => { simulation.setDegraded(!simulation.isDegraded()); void store.bootstrap(); }}>Giả lập lỗi SPI ĐRL</button>
            <button type="button" className={`${styles.demoBtn}${simulation.isChanged() ? ` ${styles.demoBtnAlert}` : ''}`} disabled={state.refreshing || simulationBusy} aria-pressed={simulation.isChanged()} onClick={() => { void simulateChange(); }}>Giả lập 403 Đổi quyền không đăng xuất</button>
          </div>}
        </div>
        <div className={styles.scrollPane}><main id="main-content" className={styles.main} tabIndex={-1}>{children}</main>
          <footer className={styles.footer}>Phòng Công tác Sinh viên · Trường Đại học Bách khoa · Đại học Đà Nẵng</footer>
        </div>
      </section>
    </div>
  </div>;
}
