// Adapted from Lucian UX/UI Prompt #417 · MIT License (c) 2026 Seokwoooo · https://lucianlabs.dev/uxui-prompt/#417
import { useEffect, useLayoutEffect, useRef, useState, type MouseEvent } from 'react';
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

function mapIconName(icon: NavIconName, groupId: string) {
  switch (groupId) {
    case 'area-quan-ly-drl':
      return 'clipboard-check' as const;
    case 'area-quan-ly-hoc-bong':
      return 'graduation-cap' as const;
    case 'area-quan-ly-mghp':
      return 'badge-percent' as const;
    case 'legacy-shcn':
    case 'area-quan-ly-shcn':
      return 'users' as const;
  }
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
  const navRef = useRef<HTMLElement>(null);
  const highlightRef = useRef<HTMLSpanElement>(null);

  useLayoutEffect(() => {
    const nav = navRef.current;
    const indicator = highlightRef.current;
    if (!nav || !indicator) return;
    const updateHighlight = () => {
      const active = Array.from(nav.querySelectorAll<HTMLElement>('[aria-current="page"], [data-active-group="true"]'))
        .filter(element => element.getClientRects().length > 0);
      const target = active.find(element => element.getAttribute('aria-current') === 'page') ?? active[0];
      if (!target) { indicator.style.visibility = 'hidden'; return; }
      // Offsets stay in the nav's coordinate space while scrolling or zooming.
      // Keep transient geometry out of React state while the sidebar resizes.
      Object.assign(indicator.style, { left: `${target.offsetLeft}px`, width: `${target.offsetWidth}px`, height: `${target.offsetHeight}px`, transform: `translateY(${target.offsetTop}px)`, visibility: 'visible' });
    };
    updateHighlight();
    const observer = new ResizeObserver(updateHighlight);
    observer.observe(nav);
    nav.querySelectorAll('a, button').forEach(element => observer.observe(element));
    return () => observer.disconnect();
  }, [pathname, groups, toggled, collapsed, loading]);

  useEffect(() => {
    const activeGroup = groups.find(
      (g) => g.kind === 'dropdown' && g.items.some((item) => isItemActive(item.path, pathname)),
    );
    if (activeGroup) {
      setToggled((prev) => {
        const isCurrentlyOpen = defaultExpandAll ? prev[activeGroup.id] !== false : prev[activeGroup.id] === true;
        const child = activeGroup.items.find(item => isItemActive(item.path, pathname));
        const subgroupKey = child?.navigationGroup ? `${activeGroup.id}--${child.navigationGroup.id}` : null;
        const subgroupOpen = !subgroupKey || (defaultExpandAll ? prev[subgroupKey] !== false : prev[subgroupKey] === true);
        if (isCurrentlyOpen && subgroupOpen) {
          return prev;
        }
        return { ...prev, [activeGroup.id]: true, ...(subgroupKey ? { [subgroupKey]: true } : {}) };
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
      ref={navRef}
      id="workspace-navigation"
      aria-label="Chức năng CTSV"
      className={`${styles.nav}${collapsed ? ` ${styles.collapsed}` : ''}`}
      onKeyDown={event => {
        if (event.altKey || event.ctrlKey || event.metaKey || !['ArrowDown', 'ArrowUp'].includes(event.key)) return;
        const entries = Array.from(event.currentTarget.querySelectorAll<HTMLAnchorElement | HTMLButtonElement>('a[href], button:not(:disabled)'))
          .filter(element => element.getClientRects().length > 0);
        const index = entries.indexOf(event.target as HTMLAnchorElement | HTMLButtonElement);
        const next = index < 0 ? undefined : entries[index + (event.key === 'ArrowDown' ? 1 : -1)];
        if (next) { event.preventDefault(); next.focus(); }
      }}
    >
      <span ref={highlightRef} className={styles.activeIndicator} data-sidebar-highlight aria-hidden="true" />
      {loading && groups.length <= 1 ? (
        <span className={styles.loadingState} role="status" aria-busy="true">
          Đang tải quyền…
        </span>
      ) : (
        groups.map((group) => {
          const icon = <Icon name={mapIconName(group.icon, group.id)} size={16} />;
          if (group.kind === 'link' && group.href && group.path) {
            const active = isItemActive(group.path, pathname);
            return (
              <a
                key={group.id}
                href={group.href}
                className={styles.link}
                title={group.label}
                aria-label={group.label}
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
                data-active-group={hasActiveChild ? 'true' : undefined}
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
                {(() => {
                  // Keep the public navigation model flat for home/search/route guards.
                  // Only opted-in entries are grouped visually inside this dropdown.
                  const sections: ({ kind: 'link'; item: NavLinkItem } | { kind: 'section'; id: string; label: string; items: NavLinkItem[] })[] = [];
                  for (const item of group.items) {
                    if (!item.navigationGroup) { sections.push({ kind: 'link', item }); continue; }
                    const existing = sections.find(section => section.kind === 'section' && section.id === item.navigationGroup!.id);
                    if (existing?.kind === 'section') existing.items.push(item);
                    else sections.push({ kind: 'section', id: item.navigationGroup.id, label: item.navigationGroup.label, items: [item] });
                  }
                  return sections.map(section => {
                    if (section.kind === 'link') return renderSubLink(section.item);
                    const key = `${group.id}--${section.id}`;
                    const active = section.items.some(item => isItemActive(item.path, pathname));
                    const open = toggled[key] ?? (defaultExpandAll || active);
                    return <div key={key} className={styles.subgroup} data-navigation-section={section.id}>
                      <button type="button" className={styles.subgroupTrigger} aria-expanded={open} aria-controls={`nav-section-${key}`} onClick={() => setToggled(previous => ({ ...previous, [key]: !open }))}>
                        <span>{section.label}</span><Icon name="chevron" size={12} />
                      </button>
                      <div id={`nav-section-${key}`} className={styles.subgroupLinks} hidden={!open}>{section.items.map(renderSubLink)}</div>
                    </div>;
                  });
                })()}
              </div>
            </div>
          );
        })
      )}
    </nav>
  );
}
