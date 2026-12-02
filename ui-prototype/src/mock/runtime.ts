import { MockDrlBackend } from './drl/MockDrlBackend.ts';
import { MockSyncBackend } from './sync/MockSyncBackend.ts';
import { tabSyncPersistence } from './sync/persistence.ts';
import { MockAuthzBackend } from './authz/MockAuthzBackend.ts';
import { authenticateDemoAccount } from '../features/auth/demoAccounts.ts';
import { resolveRoute } from '../app/navigation/access.ts';
import { AuthzStore } from '../shared/authz/AuthzStore.ts';
import { MockApiClient } from './MockApiClient.ts';
import type { AppRuntime } from '../app/runtime.ts';
/** The only mock composition root. Replace this factory with CTSV Auth + ApiClient. */
export function createPrototypeRuntime(): AppRuntime {
  const backend = new MockAuthzBackend();
  const sync = new MockSyncBackend(backend, tabSyncPersistence());
  const drl = new MockDrlBackend(backend, sync);
  if (typeof window !== 'undefined') window.addEventListener('pagehide', event => { if (!event.persisted) sync.close(); });
  return { async signIn(username, password) {
    const login = authenticateDemoAccount(username, password);
    if (!login.ok) throw new Error(login.message);
    const scenario = { degraded: false, changed: false };
    const client = new MockApiClient(login.account.userId, scenario, backend, sync, drl);
    return { account: login.account, store: new AuthzStore(client, { canAccess: (snapshot, path) => resolveRoute(snapshot, path).kind === 'allowed' }), simulation: {
      isDegraded: () => scenario.degraded, isChanged: () => scenario.changed,
      setDegraded: enabled => client.setScenario({ degraded: enabled }),
      setChanged: enabled => client.setScenario({ changed: enabled }),
    } };
  } };
}




