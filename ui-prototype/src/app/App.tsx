import { FormsPage } from '../features/drl/FormsPage.tsx';
import { RoundsPage } from '../features/drl/RoundsPage.tsx';
import { SyncAdminPage } from '../features/sync-admin/SyncAdminPage.tsx';
import { AuthzAdminPage } from '../features/authz-admin/AuthzAdminPage.tsx';
import { useEffect, useRef, useState, useSyncExternalStore } from 'react';
import { LoginPage } from '../features/auth/index.ts';
import type { AppRuntime, AuthSession } from './runtime.ts';
import { AppShell } from './layouts/AppShell.tsx';
import { navigate, useBrowserRoute, Link } from '../shared/navigation/browserRoute.tsx';
import { navigation, resolveRoute } from './navigation/access.ts';
import { Banner, Button, StateView } from '../shared/ui/index.tsx';
import { HomePage } from './pages/HomePage.tsx';
import { PlaceholderPage } from './pages/PlaceholderPage.tsx';
function SessionScreen({ session, onSignOut }: { session: AuthSession; onSignOut: (message: string) => void }) {
  const state = useSyncExternalStore(session.store.subscribe, session.store.getState);
  const url = useBrowserRoute();
  const route = resolveRoute(state.status === 'ready' ? state.snapshot : null, url);
  const previous = useRef({ snapshot: state.snapshot, allowed: route.kind === 'allowed' });
  useEffect(() => session.store.attachBrowserSignals(window, document), [session]);
  useEffect(() => {
    if (state.status === 'unauthenticated') { onSignOut(state.message); navigate('/login', true); }
  }, [state.status, state.message, onSignOut]);
  useEffect(() => {
    if (state.status !== 'ready') return;
    const changed = previous.current.snapshot !== state.snapshot;
    if (changed && previous.current.allowed && route.kind === 'forbidden' && state.snapshot) {
      const candidates = navigation(state.snapshot).filter(item => item.id !== 'home' && !item.degraded);
      const nearest = candidates.find(item => item.href.split('/')[1] === url.split('/')[1])?.href ?? '/';
      navigate(nearest, true);
    } else if (route.kind === 'allowed' && route.href && route.href !== url) navigate(route.href, true);
    previous.current = { snapshot: state.snapshot, allowed: route.kind === 'allowed' };
    document.title = `${route.title ?? 'Không gian làm việc'} · CTSV DUT`;
  }, [state.snapshot, state.status, route.kind, route.href, route.title, url]);
  const retry = () => { void session.store.bootstrap(); };
  let content;
  if (state.status === 'bootstrapping' || state.status === 'unauthenticated') content = <StateView state="loading" title="Đang kiểm tra quyền truy cập…" />;
  else if (state.status === 'access_denied') content = <StateView state="forbidden" title="Tài khoản chưa có quyền vào CTSV" detail={state.message} action={<Button onClick={() => session.store.signOut()}>Dùng tài khoản khác</Button>} />;
  else if (state.status === 'error') content = <StateView state="error" detail={state.message} onRetry={retry} />;
  else if (route.kind === 'degraded') content = <StateView state="error" title={`${route.title} tạm thời gián đoạn`} detail="Không tải được quyền của phân hệ. Các khu vực khác vẫn hoạt động bình thường." onRetry={retry} />;
  else if (route.kind === 'forbidden' || route.kind === 'not_found') content = <StateView state={route.kind} action={<Link href="/" className="text-link">Về trang chủ</Link>} />;
  else if (route.kind === 'allowed' && url.split('?')[0] === '/quan-tri/phan-quyen') content = <AuthzAdminPage api={session.store} contextPath="/quan-tri/phan-quyen" />;
  else if (route.kind === 'allowed' && url.split('?')[0] === '/quan-tri/dong-bo') content = <SyncAdminPage api={session.store} contextPath="/quan-tri/dong-bo" />;
  else if (route.kind === 'allowed' && url.split('?')[0] === '/quan-ly/drl/bieu-mau') content = <FormsPage api={session.store} contextPath="/quan-ly/drl/bieu-mau" />;
  else if (route.kind === 'allowed' && url.split('?')[0] === '/quan-ly/drl/quan-ly-dot') content = <RoundsPage api={session.store} contextPath="/quan-ly/drl/quan-ly-dot" />;
  else if (state.snapshot) content = route.href === '/' ? <HomePage snapshot={state.snapshot} name={session.account.displayName} onRetry={retry} /> : <PlaceholderPage route={route} url={url} />;
  return <AppShell session={session} state={state} route={url}>
    {state.status === 'ready' && state.message && <div className="page-notice"><Banner title={state.message} action={<Button size="sm" variant="ghost" onClick={session.store.clearMessage}>Đóng</Button>} /></div>}
    {content}
  </AppShell>;
}
export function App({ runtime }: { runtime: AppRuntime }) {
  const [session, setSession] = useState<AuthSession | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  async function signIn(username: string, password: string) {
    if (busy) return;
    setBusy(true); setError('');
    try {
      const next = await runtime.signIn(username, password);
      if (window.location.pathname === '/login') navigate('/', true);
      void next.store.bootstrap();
      setSession(next);
    } catch (failure) { setError(failure instanceof Error ? failure.message : 'Không thể đăng nhập. Vui lòng thử lại.'); }
    finally { setBusy(false); }
  }
  useEffect(() => () => session?.store.dispose(), [session]);
  return session ? <SessionScreen session={session} onSignOut={message => { setSession(null); setError(message); }} /> : <LoginPage signIn={signIn} busy={busy} error={error} />;
}


