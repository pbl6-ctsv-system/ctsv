import { systemAccountUrl } from '../shared/authz/adminPaths.mjs';
import { Component, lazy, Suspense, useCallback, useEffect, useMemo, useRef, useState, type ComponentType, type ReactNode } from 'react';
import { AuthProvider, useAuth } from './providers/AuthProvider';
import { AppShell } from './layouts/AppShell';
import {accountDisplayName} from './layouts/account-display-name.mjs';
import {AuthzRevisionContext} from '../shared/authz/AuthzRevisionContext';
import { HomePage } from './pages/HomePage';
import { useShcnNavigation } from '../features/shcn/navigation';
import {
  activeAuthFunctions,
  buildNavigationGroups,
  isLegacySkinFeature,
  normalizePathname,
  pickFallbackPath,
  resolveAppRoute,
} from './navigation/area-model';
import { findRegisteredModule, subsystemModules } from './navigation/areaRegistry';
import { createAuthzStore, useAuthzStore } from '../shared/authz/authzStore';
import { ApiError } from '../shared/auth/auth-client.mjs';
import { setDefaultAuthzHooks } from '../shared/api/http';
import { errorMessage } from '../shared/api/error-message';
import { allowNavigation } from '../shared/hooks/useDirtyGuard';
import { AuthLoginControls, CreateAccountModal, LoginLayout, LoginPage, newPasswordError } from '../features/auth';
import { Alert } from '../shared/ui/Alert';
import { Button } from '../shared/ui/Button';
import { FeedbackProvider } from '../shared/ui/Feedback';
import styles from './App.module.css';
import './layouts/WorkspaceSkin.css';
import {mghpLegacyTarget} from '../features/mghp/api/navigation.mjs';

// Load after the route guard. Let the page start its requests as soon as the module resolves,
// without waiting for the Suspense fallback interval on the first visit.
function adminPage<P extends object>(load: () => Promise<ComponentType<P>>, label: string) {
  let cached: ComponentType<P> | undefined;
  let pending: Promise<ComponentType<P>> | undefined;

  function resolve() {
    pending ??= load()
      .then((page) => {
        cached = page;
        return page;
      })
      .finally(() => {
        pending = undefined;
      });
    return pending;
  }

  return function AdminPage(props: P) {
    const [Page, setPage] = useState(() => cached);
    const [error, setError] = useState<unknown>();
    useEffect(() => {
      if (Page) {
        return;
      }
      let active = true;
      (cached ? Promise.resolve(cached) : resolve()).then(
        (page) => {
          if (active) {
            setPage(() => page);
          }
        },
        (reason) => {
          if (active) {
            setError(reason);
          }
        },
      );
      return () => {
        active = false;
      };
    }, [Page]);
    if (error) {
      throw error;
    }
    return Page ? <Page {...props} /> : <p role="status" aria-busy="true">{label}</p>;
  };
}

const LegacyAdapter = lazy(() =>
  import('./legacy/LegacyAdapter').then((m) => ({ default: m.LegacyAdapter })),
);
const AuthAdminPage = lazy(() =>
  import('../features/auth').then((m) => ({ default: m.AuthAdminPage })),
);
const UserAdminPage = adminPage(
  () => import('../features/foundation').then((m) => m.UserAdminPage),
  'Đang tải danh sách người dùng…',
);
const ChangePasswordModal = lazy(() =>
  import('../features/auth').then((m) => ({ default: m.ChangePasswordModal })),
);
const AuthzAdminPage = adminPage(
  () => import('../features/foundation').then((m) => m.AuthzAdminPage),
  'Đang tải màn hình phân quyền CTSV…',
);
const SyncAdminPage = adminPage(
  () => import('../features/sync').then((m) => m.SyncAdminPage),
  'Đang tải trang đồng bộ…',
);
const MghpSigningSupportPage=lazy(()=>import('../features/mghp/mghpModule').then(m=>({default:m.MghpSigningSupportPage})));

const authzStore = createAuthzStore();

function HocBongLegacyRedirect({navigate}:{navigate:(href:string)=>void}){
 useEffect(()=>{navigate('/quan-ly/hoc-bong/'+(new URLSearchParams(window.location.search).get('view')==='rules'||window.location.pathname.includes('quy-tac')?'quy-tac':'dot-xet')+window.location.search);},[navigate]);
 return <p role="status">Đang mở Học bổng…</p>;
}
function MghpLegacyRedirect({target,navigate}:{target:string;navigate:(href:string)=>void}){useEffect(()=>{navigate(target);},[target,navigate]);return <p role="status">Đang mở MGHP…</p>;}

function readBrowserUrl(): string {
  const pathname = normalizePathname(window.location.pathname);
  return pathname + (window.location.search || '');
}

function RouteNotice({
  ariaLabel,
  title,
  message,
  onBackHome,
  onRetry,
}: {
  ariaLabel: string;
  title: string;
  message: string;
  onBackHome: () => void;
  onRetry?: () => void;
}) {
  return (
    <section aria-label={ariaLabel}>
      <h1>{title}</h1>
      <p>{message}</p>
      <div className={styles.actionRow}>
        {onRetry && (
          <Button variant="secondary" onClick={onRetry}>
            Thử tải lại quyền
          </Button>
        )}
        <Button variant="secondary" onClick={onBackHome}>
          Về không gian làm việc
        </Button>
      </div>
    </section>
  );
}

class ChunkErrorBoundary extends Component<
  { resetKey: string; onBackHome: () => void; children: ReactNode },
  { hasError: boolean }
> {
  state = { hasError: false };

  static getDerivedStateFromError(): { hasError: boolean } {
    return { hasError: true };
  }

  componentDidUpdate(prevProps: { resetKey: string }) {
    if (this.state.hasError && prevProps.resetKey !== this.props.resetKey) {
      this.setState({ hasError: false });
    }
  }

  render() {
    if (this.state.hasError) {
      return (
        <section aria-label="Lỗi tải màn hình chức năng">
          <h1>Chưa tải được màn hình chức năng</h1>
          <p>
            Không thể nạp giao diện do kết nối mạng gián đoạn hoặc hệ thống vừa cập nhật phiên bản mới.
          </p>
          <div className={styles.actionRow}>
            <Button variant="primary" onClick={() => window.location.reload()}>
              Tải lại trang
            </Button>
            <Button variant="secondary" onClick={this.props.onBackHome}>
              Về không gian làm việc
            </Button>
          </div>
        </section>
      );
    }
    return this.props.children;
  }
}

function Workspace() {
  const auth = useAuth();
  const [url, setUrl] = useState<string>(() => readBrowserUrl());
  const [restoring, setRestoring] = useState<boolean>(() => normalizePathname(window.location.pathname) !== '/');
  const attemptedRestore = useRef(false);
  const accepted = useRef({ href: url, index: Number(window.history.state?.ctsvEntry ?? 0) });

  useEffect(() => {
    if (window.history.state?.ctsvEntry == null) {
      window.history.replaceState({ ...window.history.state, ctsvEntry: 0 }, '');
    }
    const onPopState = (event: PopStateEvent) => {
      const href = readBrowserUrl();
      const index = event.state?.ctsvEntry;
      const last = accepted.current;
      if (!allowNavigation(last.href, href)) {
        // Traversal already changed the address. Restore its entry without remounting the form.
        if (Number.isInteger(index) && last.index !== index) window.history.go(last.index - index);
        else window.history.pushState({ ctsvEntry: last.index }, '', last.href);
        return;
      }
      accepted.current = { href, index: Number.isInteger(index) ? index : 0 };
      setUrl(href);
    };
    window.addEventListener('popstate', onPopState);
    return () => window.removeEventListener('popstate', onPopState);
  }, []);

  useEffect(() => {
    if (!restoring || attemptedRestore.current) {
      return;
    }
    attemptedRestore.current = true;
    void auth.restore().finally(() => setRestoring(false));
  }, [auth.restore, restoring]);

  useEffect(() => {
    if (!auth.me) {
      authzStore.clear();
    }
  }, [auth.me]);

  const navigate = useCallback((nextHref: string, replace = false) => {
    if (
      window.location.pathname.startsWith('/shcn') &&
      !window.dispatchEvent(new Event('shcn-leave', { cancelable: true }))
    ) {
      return;
    }
    const targetUrl = new URL(nextHref, window.location.origin);
    const normalized = normalizePathname(targetUrl.pathname) + targetUrl.search;
    const current = readBrowserUrl();
    if (current !== normalized) {
      const index = accepted.current.index + (replace ? 0 : 1);
      window.history[replace ? 'replaceState' : 'pushState']({ ctsvEntry: index }, '', normalized);
      accepted.current = { href: normalized, index };
    }
    setUrl(normalized);
  }, []);

  if (auth.me) {
    return (
      <AccountWorkspace
        key={auth.me.accountId}
        auth={auth}
        me={auth.me}
        url={url}
        onNavigate={navigate}
      />
    );
  }

  return (
    <LoginLayout>
      {restoring ? (
        <p role="status" aria-busy="true">
          Đang khôi phục đăng nhập…
        </p>
      ) : (
        <>
          {auth.error && <Alert>{auth.error}</Alert>}
          <LoginPage
            onLogin={(username, password) => {
              navigate('/', true);
              return auth.login(username, password);
            }}
            onRestore={auth.restore}
            busy={auth.busy}
          />
        </>
      )}
    </LoginLayout>
  );
}

type AuthContextValue = ReturnType<typeof useAuth>;

function AccountWorkspace({
  auth,
  me,
  url,
  onNavigate,
}: {
  auth: AuthContextValue;
  me: NonNullable<AuthContextValue['me']>;
  url: string;
  onNavigate: (href: string, replace?: boolean) => void;
}) {
  const { client } = auth;
  const authzState = useAuthzStore(authzStore);
  const shcnNavigation = useShcnNavigation(
    client, me.accountId, me.functions,
    authzState.status === 'ready' && !subsystemModules.some((module) => module.code === 'SHCN'),
    authzState.snapshot?.authzRevision ?? '',
    authzState.snapshot?.identity.studentId ?? null,
    Boolean(authzState.snapshot?.managementPermissions.SHCN?.length ||
      Object.values(authzState.snapshot?.contextualAreas.SHCN ?? {}).some((area) => !!area?.navPermissions.length)),
  );
  const [hotSyncNotice, setHotSyncNotice] = useState<string>('');
  const lastAuthorizedPathname = useRef<string | null>(null);
  const isAuthorizedRouteRef = useRef<boolean>(true);

  // 1. Single CTSV bootstrap per authenticated account (safe under React StrictMode double-mount)
  useEffect(() => {
    void authzStore.bootstrap(client, me.accountId);
  }, [client, me.accountId]);

  // 2. Channel 1 (403 RELOAD_CAPABILITIES) & Channel 2 (X-Authz-Revision) tab-wide hooks for apiJson/downloadBlob
  useEffect(() => {
    return setDefaultAuthzHooks({
      onRevision: (observedRevision) => {
        void authzStore.refreshPermissions(client, {
          trigger: 'revision_mismatch',
          observedRevision,
        });
      },
      onReloadCapabilities: (errorCode) => {
        setHotSyncNotice(errorMessage(new ApiError(403, errorCode)));
        void authzStore.refreshPermissions(client, {
          trigger: 'reload_required',
          hadPermissionCheck: isAuthorizedRouteRef.current,
        });
      },
    });
  }, [client]);

  // 3. Channel 3 hot sync on visibilitychange / window focus (30s throttle inside AuthzStore)
  useEffect(() => {
    const onVisible = () => {
      if (document.visibilityState === 'visible') {
        void authzStore.refreshPermissions(client, { trigger: 'visibility_focus' });
      }
    };
    const onFocus = () => {
      void authzStore.refreshPermissions(client, { trigger: 'visibility_focus' });
    };
    document.addEventListener('visibilitychange', onVisible);
    window.addEventListener('focus', onFocus);
    return () => {
      document.removeEventListener('visibilitychange', onVisible);
      window.removeEventListener('focus', onFocus);
    };
  }, [client]);

  const pathname = normalizePathname(url);
  const groups = useMemo(
    () => {
      const native = buildNavigationGroups(subsystemModules, authzState, me);
      if (!shcnNavigation.items.length) return native;
      return [...native, {
        id: 'legacy-shcn', label: 'Sinh hoạt chủ nhiệm', kind: 'dropdown' as const, icon: 'calendar' as const,
        items: shcnNavigation.items.map((item) => ({
          ...item, href: item.path, sectionLabel: 'Sinh hoạt chủ nhiệm', groupLabel: 'Sinh hoạt chủ nhiệm',
        })),
      }];
    },
    [authzState, me, shcnNavigation.items],
  );
  const route = useMemo(
    () => resolveAppRoute(url, subsystemModules, authzState, me),
    [url, authzState, me],
  );

  // 4. Hot revocation redirect: if user loses permission on a route they PREVIOUSLY held,
  //    keep Access Token (never logout), show localized notice, and move to nearest valid area.
  useEffect(() => {
    if (
      route.kind === 'area' ||
      route.kind === 'platform_admin' ||
      route.kind === 'auth_admin'
    ) {
      lastAuthorizedPathname.current = pathname;
      isAuthorizedRouteRef.current = true;
      return;
    }
    if (route.kind === 'home') {
      lastAuthorizedPathname.current = null;
      isAuthorizedRouteRef.current = true;
      return;
    }
    if (route.kind === 'legacy' || route.kind === 'missing') {
      lastAuthorizedPathname.current = null;
      isAuthorizedRouteRef.current = false;
      return;
    }
    if (route.kind === 'denied' && authzState.status === 'ready') {
      const wasAuthorizedHere = lastAuthorizedPathname.current === pathname;
      lastAuthorizedPathname.current = null;
      isAuthorizedRouteRef.current = false;
      if (wasAuthorizedHere) {
        setHotSyncNotice(
          'Quyền truy cập của bạn vừa được cập nhật. Hệ thống đã chuyển về khu vực hợp lệ gần nhất.',
        );
        onNavigate(pickFallbackPath(groups, pathname), true);
      }
    }
  }, [route, pathname, authzState.status, groups, onNavigate]);

  const handleRetryAuthz = useCallback(() => {
    setHotSyncNotice('');
    shcnNavigation.refresh();
    void authzStore.refreshPermissions(client, { trigger: 'manual' });
  }, [client, shcnNavigation.refresh]);

  const isAuthzPending = authzState.status === 'bootstrapping' || authzState.status === 'unauthenticated';
  const isCtsvGatedRoute =
    route.kind !== 'home' &&
    route.kind !== 'auth_admin' &&
    route.kind !== 'legacy' &&
    route.kind !== 'missing';
  const isEditorialRoute =
    route.kind === 'home' ||
    route.kind === 'auth_admin' ||
    ((route.kind === 'platform_admin' || route.kind === 'area') &&
      !isAuthzPending &&
      authzState.status !== 'error');
  const skin: 'dut' | 'legacy' | 'editorial' =
    route.kind === 'legacy' && isLegacySkinFeature(pathname)
      ? 'legacy'
      : isEditorialRoute
        ? 'editorial'
        : 'dut';

  const navigateClearingNotice = useCallback(
    (href: string, replace = false) => {
      if (!allowNavigation(readBrowserUrl(), href)) return;
      setHotSyncNotice('');
      onNavigate(href, replace);
    },
    [onNavigate],
  );
  const goHome = useCallback(() => onNavigate('/'), [onNavigate]);

  const [changingPassword, setChangingPassword] = useState(false);
  const canManageUsers = authzState.status === 'ready'
    && Boolean(authzState.snapshot?.platformPermissions.includes('ctsv.users.manage'));
  const canManageRoles =
    authzState.status === 'ready' &&
    Boolean(authzState.snapshot?.platformPermissions.includes('ctsv.roles.manage'));
  const authFunctions = activeAuthFunctions(me, authzState);
  const canManageAuth = authFunctions.has('auth.accounts.manage');

  const content = (() => {
    if (route.kind === 'home') {
      return (
        <div className={styles.editorialRouteWrap}>
          <HomePage
            displayName={me.displayName || me.username}
            authzState={authzState}
            groups={groups}
            modules={subsystemModules}
            onNavigate={navigateClearingNotice}
            onRetryAuthz={handleRetryAuthz}
            loadingAdditionalAreas={shcnNavigation.loading}
          />
        </div>
      );
    }
    if (route.kind === 'auth_admin') {
      return (
        <div className={styles.editorialRouteWrap}>
          <ChunkErrorBoundary resetKey={pathname} onBackHome={goHome}>
            <Suspense
              fallback={
                <p role="status" aria-busy="true">
                  Đang tải màn hình quản trị tài khoản…
                </p>
              }
            >
              <AuthAdminPage
                client={client}
                view={route.view}
                currentUrl={url}
                onNavigate={navigateClearingNotice}
                key={client.sessionGeneration() + '/' + String(authFunctions.has('auth.rbac.read'))}
                canSwitchView={canManageAuth && authFunctions.has('auth.rbac.read')}
                onActivateCtsv={
                  canManageUsers
                    ? (accountId) => navigateClearingNotice(systemAccountUrl(accountId))
                    : undefined
                }
              />
            </Suspense>
          </ChunkErrorBoundary>
        </div>
      );
    }
    if (route.kind === 'legacy') {
      if(pathname.startsWith('/hoc-bong'))return <HocBongLegacyRedirect navigate={navigateClearingNotice}/>;
      const target=mghpLegacyTarget(url,authzState.snapshot);
      if(target){
        if(authzState.status!=='ready')return <Alert>{authzState.status==='bootstrapping'?'Đang kiểm tra quyền MGHP…':'Chưa xác minh được quyền MGHP.'}<Button onClick={handleRetryAuthz}>Tải lại quyền</Button></Alert>;
        return <MghpLegacyRedirect target={target} navigate={navigateClearingNotice}/>;
      }
      return (
        <ChunkErrorBoundary resetKey={pathname} onBackHome={goHome}>
          <Suspense
            fallback={
              <p role="status" aria-busy="true">
                Đang tải phân hệ…
              </p>
            }
          >
            <LegacyAdapter client={client} authProfile={me} path={pathname} onBackHome={goHome} />
          </Suspense>
        </ChunkErrorBoundary>
      );
    }
    if (isAuthzPending && isCtsvGatedRoute) {
      return (
        <p role="status" aria-busy="true">
          Đang tải quyền Cổng Công tác Sinh viên…
        </p>
      );
    }
    if (authzState.status === 'error' && isCtsvGatedRoute) {
      return (
        <RouteNotice
          ariaLabel="Khôi phục tải quyền CTSV"
          title="Chưa tải được quyền truy cập"
          message="Máy chủ chưa xác minh được quyền CTSV cho phiên hiện tại. Bạn có thể thử tải lại mà không cần đăng xuất."
          onRetry={handleRetryAuthz}
          onBackHome={goHome}
        />
      );
    }
    if (route.kind === 'area') {
      const AreaPage = findRegisteredModule(route.module.code)?.AreaPage;
      if (!AreaPage) {
        return (
          <RouteNotice
            ariaLabel="Phân hệ chưa đăng ký"
            title="Phân hệ chưa sẵn sàng"
            message="Phân hệ này chưa đăng ký giao diện hiển thị trong phiên bản hiện tại."
            onBackHome={goHome}
          />
        );
      }
      return (
        <div data-workspace={route.module.slug} className={styles.editorialRouteWrap}>
          <AreaPage
            client={client}
            scope={route.scope}
            area={route.area}
            managementPermissions={route.managementPermissions}
            managementSubMenus={route.module.managementSubMenus}
            activeSubMenu={route.activeSubMenu}
            subPath={route.subPath}
            currentUrl={url}
            degraded={route.degraded}
            onNavigate={navigateClearingNotice}
            onRetryDegraded={handleRetryAuthz}
          />
        </div>
      );
    }
    if (route.kind === 'platform_admin') {
      if (route.page === 'users') {
        return (
          <div data-workspace="user-admin" className={styles.editorialRouteWrap}>
            <ChunkErrorBoundary resetKey={pathname} onBackHome={goHome}>
              <UserAdminPage
                client={client}
                actorId={me.accountId}
                passwordError={newPasswordError}
                authControls={canManageAuth ? AuthLoginControls : undefined}
                authCreate={canManageAuth ? CreateAccountModal : undefined}
                canReadAuthCatalog={authFunctions.has('auth.rbac.read')}
                canManageRoles={canManageRoles}
                currentUrl={url}
                onNavigate={navigateClearingNotice}
              />
            </ChunkErrorBoundary>
          </div>
        );
      }
      if(route.page==='signing-support'||route.page==='signing-certificates')return <div data-workspace="signing-admin" className={styles.editorialRouteWrap}><ChunkErrorBoundary resetKey={pathname} onBackHome={goHome}><Suspense fallback={<p role="status">Đang mở hỗ trợ ký số…</p>}><MghpSigningSupportPage client={client} view={route.page} permissions={authzState.snapshot?.platformPermissions??[]}/></Suspense></ChunkErrorBoundary></div>;
      if (route.page === 'authz') {
        return (
          <div data-workspace="authz-admin" className={styles.editorialRouteWrap}>
            <ChunkErrorBoundary resetKey={pathname} onBackHome={goHome}>
              <AuthzAdminPage
                client={client}
                authzRevision={authzState.snapshot?.authzRevision ?? ''}
                key={client.sessionGeneration() + '/' + String(canManageUsers)}
                canManageUsers={canManageUsers}
                currentUrl={url}
                onNavigate={navigateClearingNotice}
              />
            </ChunkErrorBoundary>
          </div>
        );
      }
      return (
        <div data-workspace="sync-admin" className={styles.editorialRouteWrap}>
          <ChunkErrorBoundary resetKey={pathname} onBackHome={goHome}>
            <SyncAdminPage client={client} accountId={me.accountId} currentUrl={url} onNavigate={navigateClearingNotice} />
          </ChunkErrorBoundary>
        </div>
      );
    }
    if (route.kind === 'denied') {
      return (
        <RouteNotice
          ariaLabel="Không đủ quyền truy cập"
          title="Không có quyền truy cập"
          message={
            route.reason === 'ctsv_access_denied'
              ? 'Tài khoản chưa được kích hoạt hồ sơ Cổng Công tác Sinh viên.'
              : 'Bạn không có quyền truy cập khu vực hoặc chức năng này theo phân công hiện hành.'
          }
          onBackHome={goHome}
        />
      );
    }
    return (
      <RouteNotice
        ariaLabel="Không tìm thấy trang"
        title="Không tìm thấy trang"
        message="Đường dẫn bạn mở không tồn tại trong Cổng Công tác Sinh viên."
        onBackHome={goHome}
      />
    );
  })();

  return (
    <AuthzRevisionContext.Provider value={authzState.snapshot?.authzRevision ?? ''}><AppShell
      username={me.username}
      displayName={accountDisplayName(me.username,me.displayName,authzState.snapshot?.identity.fullName)}
      busy={auth.busy}
      onChangePassword={() => setChangingPassword(true)}
      onLogout={async () => {
        await auth.logout();
      }}
      groups={groups}
      loadingPermissions={isAuthzPending || shcnNavigation.loading}
      currentPath={url}
      onNavigate={navigateClearingNotice}
      skin={skin}
    >
      {changingPassword && (
        <Suspense fallback={<p role="status">Đang mở biểu mẫu…</p>}>
          <ChangePasswordModal client={client} onClose={() => setChangingPassword(false)} />
        </Suspense>
      )}
      {auth.error && <Alert>{auth.error}</Alert>}
      {shcnNavigation.error && (
        <Alert>
          Chưa xác minh được đầy đủ quyền Sinh hoạt chủ nhiệm. Các mục đã xác minh vẫn sử dụng được.{' '}
          <Button variant="secondary" onClick={shcnNavigation.refresh}>Thử tải lại SHCN</Button>
        </Alert>
      )}
      {hotSyncNotice && (
        <div
          role="status"
          className={`${styles.statusBanner}${skin === 'editorial' ? ` ${styles.statusBannerEditorial}` : ''}`}
        >
          <p>{hotSyncNotice}</p>
          <button
            type="button"
            className={styles.closeBtn}
            aria-label="Đóng thông báo"
            onClick={() => setHotSyncNotice('')}
          >
            ×
          </button>
        </div>
      )}
      {authzState.status === 'ready' && authzState.refreshErrorCode && route.kind !== 'home' && (
        <div
          role="status"
          className={`${styles.statusBanner}${skin === 'editorial' ? ` ${styles.statusBannerEditorial}` : ''}`}
        >
          <p>
            {errorMessage(new ApiError(503, authzState.refreshErrorCode))} Hệ thống vẫn giữ danh mục quyền hiện tại.
          </p>
          <Button variant="secondary" onClick={handleRetryAuthz}>
            Thử lại
          </Button>
        </div>
      )}
      {content}
    </AppShell></AuthzRevisionContext.Provider>
  );
}

export default function App() {
  return (
    <FeedbackProvider>
      <AuthProvider>
        <Workspace />
      </AuthProvider>
    </FeedbackProvider>
  );
}
