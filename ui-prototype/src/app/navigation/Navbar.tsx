import { useState } from 'react';
import type { Capabilities } from '../../shared/authz/types.ts';
import { navigation } from './access.ts';
import type { NavItem } from './access.ts';
import { Badge, Icon } from '../../shared/ui/index.tsx';
import { Link } from '../../shared/navigation/browserRoute.tsx';
import styles from './Navbar.module.css';
export function Navbar({ snapshot, route, collapsed, onExpand, onNavigate }: {
  snapshot: Capabilities | null; route: string; collapsed: boolean; onExpand: () => void; onNavigate: () => void;
}) {
  const [closed, setClosed] = useState<Record<string, boolean>>({});
  const pathname = route.split('?')[0];
  const active = (item: NavItem) => pathname === item.href.split('?')[0] || (item.href !== '/' && pathname.startsWith(`${item.href.split('?')[0]}/`));
  const renderLink = (item: NavItem, child = false) => <Link key={item.id} href={item.href}
    className={`${child ? styles.sublink : styles.link}${item.degraded ? ` ${styles.errorLink}` : ''}`}
    title={`${item.label}${item.mode === 'HISTORY_ONLY' ? ' · Lịch sử' : ''}`} aria-label={`${item.label}${item.mode === 'HISTORY_ONLY' ? ' · Lịch sử' : ''}`}
    aria-current={active(item) ? 'page' : undefined} onClick={onNavigate}>
    <Icon name={item.icon} /><span>{item.label}</span>{item.mode === 'HISTORY_ONLY' && <Badge tone="history">Lịch sử</Badge>}
    {item.degraded && <Badge tone="danger">Gián đoạn</Badge>}
  </Link>;
  return <nav id="workspace-navigation" aria-label="Điều hướng chính" className={`${styles.nav}${collapsed ? ` ${styles.collapsed}` : ''}`}>
    {!snapshot ? <span className={styles.loadingState} role="status">Đang tải quyền…</span> : navigation(snapshot).map(item => {
      if (!item.children?.length) return renderLink(item);
      const open = !closed[item.id]; const isActive = item.children.some(active) || active(item);
      return <div key={item.id} className={styles.group}>
        <button type="button" className={`${styles.groupTrigger}${isActive ? ` ${styles.groupActive}` : ''}`}
          aria-label={item.label} title={item.label} aria-expanded={open} aria-controls={`nav-${item.id}`} onClick={() => {
            if (collapsed) { onExpand(); setClosed(prev => ({ ...prev, [item.id]: false })); }
            else setClosed(prev => ({ ...prev, [item.id]: open }));
          }}><Icon name={item.icon} /><span>{item.label}</span><span className={styles.chevron}><Icon name={open ? 'chevron-down' : 'chevron-right'} /></span></button>
        <div id={`nav-${item.id}`} className={styles.subnav} hidden={!open}>{item.children.map(child => renderLink(child, true))}</div>
      </div>;
    })}
  </nav>;
}
