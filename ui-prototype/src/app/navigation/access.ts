import { DRL_PAGES } from '../../features/drl/navigation.ts';
import type { AreaAccess, AreaMode, Capabilities, DynamicScope, ModuleCode } from '../../shared/authz/types.ts';
export const MODULES: Record<ModuleCode, { slug: string; label: string; icon: string }> = {
  DRL: { slug: 'drl', label: 'Điểm rèn luyện', icon: 'clipboard-check' },
  MGHP: { slug: 'mghp', label: 'Miễn giảm học phí', icon: 'wallet-cards' },
  HOC_BONG: { slug: 'hoc-bong', label: 'Học bổng', icon: 'award' },
  SHCN: { slug: 'shcn', label: 'Sinh hoạt công dân', icon: 'calendar-days' },
};
const SCOPES: { code: DynamicScope; slug: string; label: string; icon: string }[] = [
  { code: 'CA_NHAN', slug: 'ca-nhan', label: 'Cá nhân', icon: 'circle-user-round' },
  { code: 'LOP', slug: 'lop', label: 'Lớp', icon: 'users' },
  { code: 'DON_VI', slug: 'don-vi', label: 'Đơn vị', icon: 'building-2' },
];
const PLATFORM = [
  { href: '/quan-tri/phan-quyen', label: 'Quản trị Phân quyền', icon: 'shield-check', permission: 'ctsv.roles.manage' },
  { href: '/quan-tri/dong-bo', label: 'Quản trị Đồng bộ', icon: 'database', permission: 'ctsv.sync.manage' },
  { href: '/nen-tang/sinh-vien', label: 'Tra cứu sinh viên', icon: 'users', permission: 'ctsv.student.read' },
  { href: '/nen-tang/xac-minh', label: 'Xác minh dữ liệu nền', icon: 'circle-check', permission: 'ctsv.foundation.verify' },
];
export interface NavItem { id: string; label: string; icon: string; href: string; children?: NavItem[]; mode?: AreaMode; roles?: AreaAccess['roleAccess']; degraded?: boolean }
export function navigation(snapshot: Capabilities): NavItem[] {
  const items: NavItem[] = [{ id: 'home', label: 'Trang chủ', icon: 'layout-dashboard', href: '/' }];
  for (const scope of SCOPES) {
    const children: NavItem[] = [];
    for (const [code, module] of Object.entries(MODULES) as [ModuleCode, typeof MODULES[ModuleCode]][]) {
      const area = snapshot.contextualAreas[code]?.[scope.code];
      if (area?.navPermissions.length && !snapshot.degradedModules?.includes(code)) children.push({
        id: `${scope.slug}-${code}`, label: module.label, icon: module.icon, mode: area.mode, roles: area.roleAccess,
        href: `/${scope.slug}/${module.slug}?roundLifecycle=${area.mode === 'HISTORY_ONLY' ? 'HISTORY' : 'ACTIVE'}`,
      });
    }
    if (children.length) items.push({ id: scope.slug, label: scope.label, icon: scope.icon, href: children[0].href, children });
  }
  for (const [code, module] of Object.entries(MODULES) as [ModuleCode, typeof MODULES[ModuleCode]][]) {
    if (snapshot.degradedModules?.includes(code)) {
      items.push({ id: `degraded-${code}`, label: module.label, icon: 'triangle-alert', href: `/quan-ly/${module.slug}`, degraded: true });
      continue;
    }
    const permissions = snapshot.managementPermissions[code];
    if (!permissions?.length) continue;
    items.push({ id: `management-${code}`, label: `Quản lý ${code === 'DRL' ? 'ĐRL' : module.label}`, icon: module.icon,
      href: `/quan-ly/${module.slug}`, children: code === 'DRL' ? DRL_PAGES.filter(p => permissions.includes(p.permission)).map(p => ({
        id: p.slug, label: p.label, icon: p.icon, href: `/quan-ly/drl/${p.slug}`,
      })) : undefined });
  }
  const platform = PLATFORM.filter(p => snapshot.platformPermissions.includes(p.permission)).map(p => ({ ...p, id: p.href }));
  if (platform.length) items.push({ id: 'platform', label: 'Nền tảng CTSV', icon: 'database', href: platform[0].href, children: platform });
  return items;
}
export interface RouteResult { kind: 'loading' | 'allowed' | 'forbidden' | 'not_found' | 'degraded'; href?: string; title?: string; area?: AreaAccess; module?: ModuleCode; management?: boolean }
export function resolveRoute(snapshot: Capabilities | null, url: string): RouteResult {
  if (!snapshot) return { kind: 'loading' };
  const parsed = new URL(url, 'https://prototype.invalid');
  const pathname = parsed.pathname.replace(/\/$/, '') || '/';
  if (pathname === '/' || pathname === '/home') return { kind: 'allowed', href: '/', title: 'Trang chủ' };
  const platform = PLATFORM.find(p => pathname === p.href || pathname.startsWith(`${p.href}/`));
  if (platform) return { kind: snapshot.platformPermissions.includes(platform.permission) ? 'allowed' : 'forbidden', title: platform.label };
  const [, scopeSlug, moduleSlug, page] = pathname.split('/');
  const moduleEntry = (Object.entries(MODULES) as [ModuleCode, typeof MODULES[ModuleCode]][]).find(([, m]) => m.slug === moduleSlug);
  const scope = SCOPES.find(s => s.slug === scopeSlug);
  if (!moduleEntry || (!scope && scopeSlug !== 'quan-ly')) return { kind: 'not_found' };
  const [code, module] = moduleEntry;
  if (snapshot.degradedModules?.includes(code)) return { kind: 'degraded', module: code, title: module.label };
  if (scopeSlug === 'quan-ly') {
    const permissions = snapshot.managementPermissions[code];
    if (!permissions?.length) return { kind: 'forbidden' };
    const subpage = code === 'DRL' && page ? DRL_PAGES.find(p => p.slug === page) : undefined;
    if (code === 'DRL' && page && !subpage) return { kind: 'not_found' };
    if (subpage && !permissions.includes(subpage.permission)) return { kind: 'forbidden' };
    return { kind: 'allowed', title: subpage?.label ?? `Quản lý ${module.label}`, module: code, management: true };
  }
  const area = snapshot.contextualAreas[code]?.[scope!.code];
  if (!area?.navPermissions.length) return { kind: 'forbidden' };
  if (parsed.searchParams.get('roundLifecycle') === 'DRAFT') return { kind: 'forbidden' };
  const lifecycle = area.mode === 'HISTORY_ONLY' ? 'HISTORY' : parsed.searchParams.get('roundLifecycle') === 'HISTORY' ? 'HISTORY' : 'ACTIVE';
  parsed.searchParams.set('roundLifecycle', lifecycle);
  return { kind: 'allowed', href: `${parsed.pathname}${parsed.search}`, title: `${scope!.label} · ${module.label}`, area, module: code };
}
