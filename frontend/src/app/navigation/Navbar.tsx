import { useEffect, useState, type MouseEvent } from 'react';
import { Icon } from '../../shared/ui/Icon';
import { isPlainPrimaryClick, normalizePathname, type NavGroup, type NavIconName, type NavLinkItem } from './area-model';
import styles from './Navbar.module.css';

interface NavbarProps {
  groups: readonly NavGroup[];
  loading: boolean;
  currentPath: string;
  collapsed: boolean;
  onExpand: () => void;
  onNavigate: (href: string) => void;
}

function mapIconName(icon: NavIconName) {
  switch (icon) {
    case 'home':
      return 'home' as const;
    case 'user':
    case 'users':
      return 'users' as const;
    case 'building':
      return 'folder' as const;
    case 'grid':
      return 'grid' as const;
    case 'shield':
      return 'shield' as const;
    case 'calendar':
      return 'calendar' as const;
    case 'check':
      return 'check' as const;
    default:
      return 'file' as const;
  }
}

function isItemActive(itemPath: string, currentPathname: string): boolean {
  if (itemPath === '/') {
    return currentPathname === '/';
  }
  if (currentPathname === itemPath) {
    return true;
  }
  // Management root (/quan-ly/<slug>) stays exact so sub-menus highlight cleanly
  if (itemPath.startsWith('/quan-ly/') && itemPath.split('/').length === 3) {
    return false;
  }
  return currentPathname.startsWith(itemPath + '/');
}

export function Navbar({
  groups,
  loading,
  currentPath,
  collapsed,
  onExpand,
  onNavigate,
}: NavbarProps) {
  const pathname = normalizePathname(currentPath);
  const totalItems = groups.reduce((acc, g) => acc + g.items.length, 0);
  const defaultExpandAll = totalItems <= 6;

  const [toggled, setToggled] = useState<Record<string, boolean>>({});

  useEffect(() => {
    const activeGroup = groups.find(
      (g) => g.kind === 'dropdown' && g.items.some((item) => isItemActive(item.path, pathname)),
    );
    if (activeGroup) {
      setToggled((prev) => {
        const isCurrentlyOpen = defaultExpandAll ? prev[activeGroup.id] !== false : prev[activeGroup.id] === true;
        if (isCurrentlyOpen) {
          return prev;
        }
        return { ...prev, [activeGroup.id]: true };
      });
    }
  }, [pathname, groups, defaultExpandAll]);

  function handleFollow(event: MouseEvent<HTMLAnchorElement>, href: string) {
    if (!isPlainPrimaryClick(event)) {
      return;
    }
    event.preventDefault();
    onNavigate(href);
    document.getElementById('ctsv-main')?.focus();
  }

  function renderSubLink(item: NavLinkItem) {
    const active = isItemActive(item.path, pathname);
    const labelWithBadge = item.badge ? `${item.label} · ${item.badge}` : item.label;
    return (
      <a
        key={item.id}
        href={item.href}
        className={`${styles.sublink}${item.degraded ? ` ${styles.degradedLink}` : ''}`}
        title={labelWithBadge}
        aria-current={active ? 'page' : undefined}
        onClick={(event) => handleFollow(event, item.href)}
      >
        <span className={styles.sublinkText}>{item.label}</span>
        {item.badge && (
          <span
            className={
              item.badgeTone === 'warning' ? styles.warningBadge : styles.historyBadge
            }
          >
            {item.badge}
          </span>
        )}
      </a>
    );
  }

  return (
    <nav
      id="workspace-navigation"
      aria-label="Chức năng CTSV"
      className={`${styles.nav}${collapsed ? ` ${styles.collapsed}` : ''}`}
    >
      {loading && groups.length <= 1 ? (
        <span className={styles.loadingState} role="status" aria-busy="true">
          Đang tải quyền…
        </span>
      ) : (
        groups.map((group) => {
          const icon = <Icon name={mapIconName(group.icon)} size={16} />;
          if (group.kind === 'link' && group.href && group.path) {
            const active = isItemActive(group.path, pathname);
            return (
              <a
                key={group.id}
                href={group.href}
                className={styles.link}
                title={group.label}
                aria-current={active ? 'page' : undefined}
                onClick={(event) => handleFollow(event, group.href!)}
              >
                {icon}
                <span className={styles.linkLabel}>{group.label}</span>
              </a>
            );
          }

          const hasActiveChild = group.items.some((item) => isItemActive(item.path, pathname));
          const explicit = toggled[group.id];
          const isOpen = explicit !== undefined ? explicit : defaultExpandAll || hasActiveChild;

          return (
            <div key={group.id} className={styles.group}>
              <button
                type="button"
                className={`${styles.groupTrigger}${hasActiveChild ? ` ${styles.groupActive}` : ''}`}
                aria-label={group.label}
                title={group.label}
                aria-expanded={collapsed ? false : isOpen}
                aria-controls={`nav-panel-${group.id}`}
                onClick={() => {
                  if (collapsed) {
                    onExpand();
                    setToggled((prev) => ({ ...prev, [group.id]: true }));
                  } else {
                    setToggled((prev) => ({ ...prev, [group.id]: !isOpen }));
                  }
                }}
              >
                {icon}
                <span className={styles.linkLabel}>{group.label}</span>
                <span className={`${styles.chevron}${isOpen ? ` ${styles.chevronOpen}` : ''}`}>
                  <Icon name="chevron" size={13} />
                </span>
              </button>

              <div id={`nav-panel-${group.id}`} className={styles.subnav} hidden={!isOpen}>
                {group.items.map((item) => renderSubLink(item))}
              </div>
            </div>
          );
        })
      )}
    </nav>
  );
}
