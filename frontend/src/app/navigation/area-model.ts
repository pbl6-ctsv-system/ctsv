import {
  AUTH_ACCOUNTS_PATH,
  AUTH_CATALOG_PATH,
  ROLES_PATH,
  SYNC_PATH,
  USERS_PATH,
  legacyAccountId,
} from '../../shared/authz/adminPaths.mjs';
import type {
  AccessMode,
  AreaAccessView,
  AuthSelfProfile,
  AuthzStoreState,
  DynamicScope,
  ManagementSubMenuSpec,
  SubsystemCode,
  SubsystemModuleDescriptor,
} from '../../shared/authz/authzTypes';

export type { ManagementSubMenuSpec, SubsystemModuleDescriptor };

export type NavIconName = 'home' | 'user' | 'users' | 'building' | 'grid' | 'shield' | 'file' | 'calendar' | 'check';

export interface NavLinkItem {
  readonly navigationGroup?: { readonly id: string; readonly label: string };
  readonly id: string;
  readonly label: string;
  readonly path: string;
  readonly href: string;
  readonly sectionLabel: string;
  readonly groupLabel: string;
  readonly description?: string;
  readonly badge?: string;
  readonly badgeTone?: 'history' | 'warning';
  readonly degraded?: boolean;
  readonly mode?: AccessMode;
  readonly subsystem?: SubsystemCode;
}

export interface NavGroup {
  readonly id: string;
  readonly label: string;
  readonly kind: 'link' | 'dropdown';
  readonly icon: NavIconName;
  readonly path?: string;
  readonly href?: string;
  readonly items: readonly NavLinkItem[];
}

export type ResolvedAppRoute =
  | { readonly kind: 'home' }
  | {
      readonly kind: 'area';
      readonly module: SubsystemModuleDescriptor;
      readonly scope: DynamicScope | 'QUAN_LY';
      readonly area: AreaAccessView | null;
      readonly managementPermissions: readonly string[];
      readonly activeSubMenu: ManagementSubMenuSpec | null;
      readonly subPath: string;
      readonly degraded: boolean;
      readonly title: string;
    }
  | {
      readonly kind: 'platform_admin';
      readonly page: 'authz' | 'sync' | 'users' | 'signing-support' | 'signing-certificates';
      readonly title: string;
      readonly subPath: string;
    }
  | {
      readonly kind: 'auth_admin';
      readonly view: 'auth' | 'rbac';
      readonly title: string;
    }
  | { readonly kind: 'legacy'; readonly path: string }
  | {
      readonly kind: 'denied';
      readonly path: string;
      readonly reason: 'ctsv_access_denied' | 'area_forbidden' | 'admin_forbidden';
    }
  | { readonly kind: 'missing'; readonly path: string };

const DYNAMIC_SCOPE_CONFIG: readonly {
  readonly scope: DynamicScope;
  readonly groupId: string;
  readonly slug: string;
  readonly label: string;
  readonly icon: NavIconName;
}[] = [
  { scope: 'CA_NHAN', groupId: 'area-ca-nhan', slug: 'ca-nhan', label: 'Cá nhân', icon: 'user' },
  { scope: 'LOP', groupId: 'area-lop', slug: 'lop', label: 'Lớp', icon: 'users' },
  { scope: 'DON_VI', groupId: 'area-don-vi', slug: 'don-vi', label: 'Đơn vị', icon: 'building' },
];

const LEGACY_PREFIXES: readonly string[] = [
  '/mghp',
  '/shcn',
  '/hoc-bong',
  '/du-lieu-nen',
  '/quan-tri/phan-quyen-mghp',
  '/thong-bao',
];

export function normalizePathname(rawPath: string): string {
  const withoutQuery = rawPath.split('?')[0].split('#')[0] || '/';
  const normalized = withoutQuery.replace(/\/+$/, '');
  return normalized || '/';
}

export function isLegacyPath(rawPath: string): boolean {
  const pathname = normalizePathname(rawPath);
  return LEGACY_PREFIXES.some((prefix) => pathname === prefix || pathname.startsWith(prefix + '/'));
}

export function isLegacySkinFeature(rawPath: string): boolean {
  const pathname = normalizePathname(rawPath);
  return pathname === '/shcn' || pathname.startsWith('/shcn/') || pathname === '/hoc-bong' || pathname.startsWith('/hoc-bong/');
}

export function activeAuthFunctions(authProfile: AuthSelfProfile | null, authzState: AuthzStoreState): Set<string> {
  const codes = new Set<string>();
  if (authProfile && Array.isArray(authProfile.functions)) {
    for (const fn of authProfile.functions) {
      if (fn && fn.active === true && typeof fn.code === 'string' && fn.code.startsWith('auth.')) {
        codes.add(fn.code);
      }
    }
  }
  if (authzState.status === 'ready' && authzState.snapshot) {
    for (const code of authzState.snapshot.authFunctions) {
      if (code.startsWith('auth.')) {
        codes.add(code);
      }
    }
  }
  return codes;
}

function buildAreaHref(path: string, mode: AccessMode): string {
  return path + '?roundLifecycle=' + (mode === 'HISTORY_ONLY' ? 'HISTORY' : 'ACTIVE');
}

function buildDynamicAreaGroups(
  modules: readonly SubsystemModuleDescriptor[],
  snapshot: NonNullable<AuthzStoreState['snapshot']>,
): NavGroup[] {
  const groups: NavGroup[] = [];
  for (const cfg of DYNAMIC_SCOPE_CONFIG) {
    const items: NavLinkItem[] = [];
    for (const mod of modules) {
      const area = snapshot.contextualAreas[mod.code]?.[cfg.scope];
      if (!area || (mod.releasedNavigation && !mod.releasedNavigation.dynamicScopes.includes(cfg.scope))) {
        continue;
      }
      const path = '/' + cfg.slug + '/' + mod.slug;
      const historyOnly = area.mode === 'HISTORY_ONLY';
      items.push({
        id: cfg.groupId + '-' + mod.slug,
        label: mod.label,
        path,
        href: buildAreaHref(path, area.mode),
        sectionLabel: cfg.label,
        groupLabel: cfg.label,
        description: mod.description,
        ...(historyOnly ? { badge: 'Chỉ xem lịch sử', badgeTone: 'history' as const } : {}),
        mode: area.mode,
        subsystem: mod.code,
      });
    }
    if (items.length > 0) {
      groups.push({ id: cfg.groupId, label: cfg.label, kind: 'dropdown', icon: cfg.icon, items });
    }
  }
  return groups;
}

function buildManagementGroups(
  modules: readonly SubsystemModuleDescriptor[],
  snapshot: NonNullable<AuthzStoreState['snapshot']>,
): NavGroup[] {
  const groups: NavGroup[] = [];
  for (const mod of modules) {
    const perms = snapshot.managementPermissions[mod.code];
    if (!perms || perms.length === 0) {
      continue;
    }
    const permSet = new Set(perms);
    const rootPath = '/quan-ly/' + mod.slug;
    const items: NavLinkItem[] = [];
    for (const sub of mod.managementSubMenus) {
      if (
        sub.hideFromNavigation ||
        (mod.releasedNavigation && !mod.releasedNavigation.managementSubMenuIds.includes(sub.id)) ||
        !sub.requiredPermissions.some((code) => permSet.has(code))
      ) {
        continue;
      }
      const subPath = rootPath + '/' + sub.slug;
      items.push({
        id: sub.id,
        label: sub.label,
        path: subPath,
        href: subPath,
        sectionLabel: mod.label,
        groupLabel: mod.label,
        description: sub.description,
        subsystem: mod.code,
        ...(sub.navigationGroup ? { navigationGroup: sub.navigationGroup } : {}),
      });
    }
    if (mod.showManagementRoot === true || (mod.showManagementRoot !== false && !mod.releasedNavigation && items.length === 0)) {
      items.unshift({
        id: 'area-quan-ly-' + mod.slug + '-root',
        label: mod.label,
        path: rootPath,
        href: rootPath,
        sectionLabel: mod.label,
        groupLabel: mod.label,
        description: mod.description,
        subsystem: mod.code,
      });
    }
    if (items.length === 0) {
      continue;
    }
    groups.push({
      id: 'area-quan-ly-' + mod.slug,
      label: mod.label,
      kind: 'dropdown',
      icon: 'grid',
      items,
    });
  }
  return groups;
}

function buildAdminGroup(
  snapshot: AuthzStoreState['snapshot'],
  authFns: ReadonlySet<string>,
): NavGroup | null {
  const items: NavLinkItem[] = [];
  if (snapshot) {
    const platform = new Set(snapshot.platformPermissions);
    if (platform.has('ctsv.users.manage')) {
      items.push({
        id: 'platform-users',
        label: 'Quản lý người dùng',
        path: USERS_PATH,
        href: USERS_PATH,
        sectionLabel: 'Quản trị hệ thống',
        groupLabel: 'Nền tảng CTSV',
        description: 'Tài khoản và danh tính của sinh viên, cán bộ và người dùng hệ thống',
      });
    }
    if (platform.has('ctsv.roles.manage')) {
      items.push({
        id: 'platform-authz',
        label: 'Phân quyền CTSV',
        path: ROLES_PATH,
        href: ROLES_PATH,
        sectionLabel: 'Quản trị hệ thống',
        groupLabel: 'Nền tảng CTSV',
        description: 'Quản lý bản cấp quyền 3 cấp, mẫu vai trò, tắt khẩn cấp và nhật ký',
      });
    }
    if (platform.has('ctsv.sync.manage')) {
      items.push({
        id: 'platform-sync',
        label: 'Đồng bộ dữ liệu',
        path: SYNC_PATH,
        href: SYNC_PATH,
        sectionLabel: 'Quản trị hệ thống',
        groupLabel: 'Nền tảng CTSV',
        description: 'Vận hành đồng bộ dữ liệu nền từ hệ thống Đào tạo',
      });
    }
    if(platform.has('ctsv.signing.support')) {
      for(const [slug,page,label] of [['chung-thu','certificates','Quản lý chứng thư'],['su-co','support','Xử lý sự cố ký số']])items.push({id:'platform-signing-'+page,label,path:'/quan-tri/ky-so/'+slug,href:'/quan-tri/ky-so/'+slug,sectionLabel:'Quản trị hệ thống',groupLabel:'Hỗ trợ ký số',description:label});
    }
  }
  const integrated = snapshot?.platformPermissions.includes('ctsv.users.manage');
  if (!integrated && authFns.has('auth.accounts.manage')) {
    items.push({
      id: 'auth-accounts',
      label: 'Quản trị tài khoản',
      path: AUTH_ACCOUNTS_PATH,
      href: AUTH_ACCOUNTS_PATH,
      sectionLabel: 'Quản trị hệ thống',
      groupLabel: 'Tài khoản Auth',
      description: 'Tạo tài khoản, cấp cổng CTSV và liên kết hồ sơ nguồn',
    });
  }
  if (!integrated && !authFns.has('auth.accounts.manage') && authFns.has('auth.rbac.read')) {
    items.push({
      id: 'auth-rbac',
      label: 'Danh mục quyền Auth',
      path: AUTH_CATALOG_PATH,
      href: AUTH_CATALOG_PATH,
      sectionLabel: 'Quản trị hệ thống',
      groupLabel: 'Tài khoản Auth',
      description: 'Tra cứu vai trò và chức năng xác thực hệ thống',
    });
  }
  return items.length > 0
    ? { id: 'platform-admin', label: 'Quản trị hệ thống', kind: 'dropdown', icon: 'shield', items }
    : null;
}

function buildDegradedGroup(
  modules: readonly SubsystemModuleDescriptor[],
  snapshot: NonNullable<AuthzStoreState['snapshot']>,
): NavGroup | null {
  if (snapshot.degradedModules.length === 0) {
    return null;
  }
  const degradedSet = new Set<SubsystemCode>(snapshot.degradedModules);
  const items: NavLinkItem[] = [];
  for (const mod of modules) {
    // With an explicit release list, only surface degraded CA_NHAN entry once CA_NHAN is released.
    if (!degradedSet.has(mod.code)
      || (mod.releasedNavigation && !mod.releasedNavigation.dynamicScopes.includes('CA_NHAN'))) {
      continue;
    }
    const path = '/ca-nhan/' + mod.slug;
    items.push({
      id: 'degraded-' + mod.slug,
      label: mod.label,
      path,
      href: path,
      sectionLabel: 'Tạm gián đoạn',
      groupLabel: 'Tạm gián đoạn',
      description: 'Phân hệ tạm thời gián đoạn khi kiểm tra phân công',
      badge: 'Gián đoạn',
      badgeTone: 'warning',
      degraded: true,
      subsystem: mod.code,
    });
  }
  return items.length > 0
    ? { id: 'degraded-subsystems', label: 'Tạm gián đoạn', kind: 'dropdown', icon: 'calendar', items }
    : null;
}

export function buildNavigationGroups(
  modules: readonly SubsystemModuleDescriptor[],
  authzState: AuthzStoreState,
  authProfile: AuthSelfProfile | null,
): readonly NavGroup[] {
  const groups: NavGroup[] = [
    { id: 'home', label: 'Tổng quan', kind: 'link', icon: 'home', path: '/', href: '/', items: [] },
  ];
  const snapshot = authzState.status === 'ready' ? authzState.snapshot : null;

  if (snapshot) {
    groups.push(...buildDynamicAreaGroups(modules, snapshot));
    groups.push(...buildManagementGroups(modules, snapshot));
  }

  const adminGroup = buildAdminGroup(snapshot, activeAuthFunctions(authProfile, authzState));
  if (adminGroup) {
    groups.push(adminGroup);
  }

  if (snapshot) {
    const degradedGroup = buildDegradedGroup(modules, snapshot);
    if (degradedGroup) {
      groups.push(degradedGroup);
    }
  }

  return groups;
}

export function flattenNavItems(groups: readonly NavGroup[]): readonly NavLinkItem[] {
  const result: NavLinkItem[] = [];
  for (const group of groups) {
    if (group.kind === 'dropdown') {
      for (const item of group.items) {
        result.push(item);
      }
    }
  }
  return result;
}

function resolveSubsystemRoute(
  pathname: string,
  modules: readonly SubsystemModuleDescriptor[],
  snapshot: AuthzStoreState['snapshot'],
  deniedReason: 'ctsv_access_denied' | 'area_forbidden',
): ResolvedAppRoute {
  const segments = pathname.slice(1).split('/');
  const scopeSlug = segments[0];
  const moduleSlug = segments[1];
  const restSegments = segments.slice(2);
  const subPath = restSegments.length > 0 ? '/' + restSegments.join('/') : '';

  const mod = moduleSlug ? modules.find((item) => item.slug === moduleSlug) : undefined;
  if (!mod) {
    return { kind: 'missing', path: pathname };
  }

  const dynamicCfg = DYNAMIC_SCOPE_CONFIG.find((cfg) => cfg.slug === scopeSlug);
  if (dynamicCfg) {
    if (!snapshot) {
      return { kind: 'denied', path: pathname, reason: deniedReason };
    }
    const area = snapshot.contextualAreas[mod.code]?.[dynamicCfg.scope] ?? null;
    const isDegraded = snapshot.degradedModules.includes(mod.code);
    if (!area && !isDegraded) {
      return { kind: 'denied', path: pathname, reason: 'area_forbidden' };
    }
    return {
      kind: 'area',
      module: mod,
      scope: dynamicCfg.scope,
      area,
      managementPermissions: snapshot.managementPermissions[mod.code] ?? [],
      activeSubMenu: null,
      subPath,
      degraded: isDegraded && !area,
      title: mod.label + ' · ' + dynamicCfg.label,
    };
  }

  if (scopeSlug === 'quan-ly') {
    if (!snapshot) {
      return { kind: 'denied', path: pathname, reason: deniedReason };
    }
    const mgmtPerms = snapshot.managementPermissions[mod.code] ?? [];
    if (mgmtPerms.length === 0) {
      return { kind: 'denied', path: pathname, reason: 'area_forbidden' };
    }
    const permSet = new Set(mgmtPerms);
    let activeSubMenu: ManagementSubMenuSpec | null = null;
    let remainingSubPath = subPath;
    if (restSegments.length > 0) {
      const matched = mod.managementSubMenus.find((sub) => sub.slug === restSegments[0]);
      if (matched) {
        if (!matched.requiredPermissions.some((code) => permSet.has(code))) {
          return { kind: 'denied', path: pathname, reason: 'area_forbidden' };
        }
        activeSubMenu = matched;
        remainingSubPath = restSegments.length > 1 ? '/' + restSegments.slice(1).join('/') : '';
      }
    }
    return {
      kind: 'area',
      module: mod,
      scope: 'QUAN_LY',
      area: null,
      managementPermissions: mgmtPerms,
      activeSubMenu,
      subPath: remainingSubPath,
      degraded: false,
      title: activeSubMenu ? activeSubMenu.label : mod.label + ' · Quản lý',
    };
  }

  return { kind: 'missing', path: pathname };
}

export function resolveAppRoute(
  rawPath: string,
  modules: readonly SubsystemModuleDescriptor[],
  authzState: AuthzStoreState,
  authProfile: AuthSelfProfile | null,
): ResolvedAppRoute {
  const pathname = normalizePathname(rawPath);

  if (pathname === '/') {
    return { kind: 'home' };
  }

  // 1. Auth-only admin routes (independent of CTSV AuthzStore)
  const authFns = activeAuthFunctions(authProfile, authzState);
  if (pathname === AUTH_ACCOUNTS_PATH || pathname.startsWith(AUTH_ACCOUNTS_PATH + '/')) {
    return authFns.has('auth.accounts.manage')
      ? { kind: 'auth_admin', view: 'auth', title: 'Quản trị tài khoản' }
      : { kind: 'denied', path: pathname, reason: 'admin_forbidden' };
  }
  if (pathname === AUTH_CATALOG_PATH || pathname.startsWith(AUTH_CATALOG_PATH + '/')) {
    return authFns.has('auth.rbac.read')
      ? { kind: 'auth_admin', view: 'rbac', title: 'Danh mục quyền Auth' }
      : { kind: 'denied', path: pathname, reason: 'admin_forbidden' };
  }

  // 2. Lazy legacy routes (MGHP / SHCN / Học bổng / Foundation legacy)
  if (isLegacyPath(pathname)) {
    return { kind: 'legacy', path: pathname };
  }

  const snapshot = authzState.status === 'ready' ? authzState.snapshot : null;
  const adminDeniedReason = authzState.status === 'access_denied' ? 'ctsv_access_denied' : 'admin_forbidden';

  // 3. CTSV Platform admin routes
  if(pathname==='/quan-tri/ky-so'||pathname.startsWith('/quan-tri/ky-so/')){
    const certificate=pathname==='/quan-tri/ky-so/chung-thu';
    if(pathname!=='/quan-tri/ky-so'&&pathname!=='/quan-tri/ky-so/su-co'&&!certificate)return {kind:'missing',path:pathname};
    return snapshot&&snapshot.platformPermissions.includes('ctsv.signing.support')?{kind:'platform_admin',page:certificate?'signing-certificates':'signing-support',title:certificate?'Quản lý chứng thư':'Xử lý sự cố ký số',subPath:''}:{kind:'denied',path:pathname,reason:adminDeniedReason};
  }
  const legacyAccount = pathname === ROLES_PATH
    && legacyAccountId(new URL(rawPath, 'https://ctsv.local').searchParams);
  if (pathname === USERS_PATH || legacyAccount) {
    return snapshot?.platformPermissions.includes('ctsv.users.manage')
      ? { kind: 'platform_admin', page: 'users', title: 'Quản lý người dùng', subPath: '' }
      : { kind: 'denied', path: pathname, reason: adminDeniedReason };
  }
  if (pathname === ROLES_PATH || pathname.startsWith(ROLES_PATH + '/')) {
    return snapshot && snapshot.platformPermissions.includes('ctsv.roles.manage')
      ? { kind: 'platform_admin', page: 'authz', title: 'Phân quyền CTSV', subPath: pathname.slice(ROLES_PATH.length) }
      : { kind: 'denied', path: pathname, reason: adminDeniedReason };
  }
  if (pathname === SYNC_PATH || pathname.startsWith(SYNC_PATH + '/')) {
    return snapshot && snapshot.platformPermissions.includes('ctsv.sync.manage')
      ? { kind: 'platform_admin', page: 'sync', title: 'Đồng bộ dữ liệu', subPath: pathname.slice(SYNC_PATH.length) }
      : { kind: 'denied', path: pathname, reason: adminDeniedReason };
  }

  // 4. Four generic subsystem areas: /{ca-nhan|lop|don-vi|quan-ly}/{moduleSlug}[/...]
  return resolveSubsystemRoute(
    pathname,
    modules,
    snapshot,
    authzState.status === 'access_denied' ? 'ctsv_access_denied' : 'area_forbidden',
  );
}

export function pickFallbackPath(groups: readonly NavGroup[], revokedPathname?: string): string {
  const flat = flattenNavItems(groups).filter((item) => !item.degraded);
  if (revokedPathname) {
    const normalized = normalizePathname(revokedPathname);
    // Prefer nearest surviving ancestor area (e.g. /quan-ly/<slug> when /quan-ly/<slug>/<subSlug> is revoked)
    const ancestor = flat
      .filter((item) => normalized.startsWith(item.path + '/'))
      .sort((a, b) => b.path.length - a.path.length)[0];
    if (ancestor) {
      return ancestor.href;
    }
    // Otherwise prefer the first surviving sibling under the same area root (e.g. /quan-ly/<slug>/<otherSubSlug>)
    const segments = normalized.split('/').filter(Boolean);
    if (segments.length >= 3) {
      const areaPrefix = '/' + segments[0] + '/' + segments[1] + '/';
      const sibling = flat.find((item) => item.path.startsWith(areaPrefix));
      if (sibling) {
        return sibling.href;
      }
    }
  }
  const firstHealthy = flat[0];
  return firstHealthy ? firstHealthy.href : '/';
}

export function isPlainPrimaryClick(event: {
  defaultPrevented: boolean;
  button: number;
  ctrlKey: boolean;
  metaKey: boolean;
  shiftKey: boolean;
  altKey: boolean;
}): boolean {
  return !event.defaultPrevented && event.button === 0 && !event.ctrlKey && !event.metaKey && !event.shiftKey && !event.altKey;
}
