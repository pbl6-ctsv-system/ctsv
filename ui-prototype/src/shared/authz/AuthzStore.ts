import { ApiError, BOOTSTRAP_PATH } from '../api/ApiClient.ts';
import type { ApiClient, ApiRequest, ApiResponse } from '../api/ApiClient.ts';
import type { AuthzState, Capabilities } from './types.ts';
function freeze<T>(value: T): T {
  if (value && typeof value === 'object') {
    Object.freeze(value);
    for (const child of Object.values(value)) freeze(child);
  }
  return value;
}
export interface AuthzStoreOptions {
  refreshSession?: () => Promise<boolean>;
  canAccess?: (snapshot: Capabilities | null, path: string) => boolean;
}
/** Session and capabilities live only in memory. The transport owns authentication. */
export class AuthzStore implements ApiClient {
  private client: ApiClient;
  private options: AuthzStoreOptions;
  private refreshFlight: Promise<boolean> | null = null;
  private state: AuthzState = { status: 'unauthenticated', snapshot: null, refreshing: false, message: '' };
  private listeners = new Set<() => void>();
  private flight: Promise<void> | null = null;
  private generation = 0;
  private lastRevocation = -Infinity;
  private lastVisible = -Infinity;
  private pendingRevision: string | undefined;
  private revisionTimer: ReturnType<typeof setTimeout> | undefined;

  constructor(client: ApiClient, options: AuthzStoreOptions = {}) {
    this.client = client;
    this.options = options;
  }
  getState = () => this.state;
  subscribe = (listener: () => void) => {
    this.listeners.add(listener);
    return () => { this.listeners.delete(listener); };
  };
  private publish(state: AuthzState) {
    this.state = freeze(state);
    this.listeners.forEach(listener => listener());
  }
  clearMessage = () => this.publish({ ...this.state, message: '' });
  signOut = (message = '') => {
    this.generation++;
    this.pendingRevision = undefined;
    clearTimeout(this.revisionTimer);
    this.flight = null;
    this.refreshFlight = null;
    this.publish({ status: 'unauthenticated', snapshot: null, refreshing: false, message });
  };
  private async send<T>(request: ApiRequest): Promise<ApiResponse<T>> {
    const generation = this.generation;
    try { return await this.client.request<T>(request); }
    catch (error) {
      if (generation !== this.generation || !(error instanceof ApiError) || error.problem.status !== 401 ||
          error.problem.errorCode === 'TOKEN_REVOKED' || !this.options.refreshSession) throw error;
      if (!this.refreshFlight) {
        const refresh = Promise.resolve().then(() => this.options.refreshSession!()).catch(() => false);
        this.refreshFlight = refresh;
        void refresh.then(() => { if (this.refreshFlight === refresh) this.refreshFlight = null; });
      }
      const refreshed = await this.refreshFlight;
      if (!refreshed || generation !== this.generation) throw error;
      // A 401 may retry once after cookie refresh. 403 is never retried.
      return this.client.request<T>(request);
    }
  }
  bootstrap = (): Promise<void> => {
    if (this.flight) return this.flight;
    const generation = this.generation;
    this.publish({ ...this.state, status: this.state.snapshot ? 'ready' : 'bootstrapping', refreshing: true, message: '' });
    const pending = this.load(generation);
    this.flight = pending;
    void pending.finally(() => { if (this.flight === pending) this.flight = null; });
    return pending;
  };
  private async load(generation: number) {
    try {
      const response = await this.send<Capabilities>({ method: 'GET', path: BOOTSTRAP_PATH });
      if (generation !== this.generation) return;
      if (this.pendingRevision === response.data.authzRevision) {
        this.pendingRevision = undefined;
        clearTimeout(this.revisionTimer);
      }
      this.publish({ status: 'ready', snapshot: freeze(structuredClone(response.data)), refreshing: false, message: '' });
    } catch (error) {
      if (generation !== this.generation) return;
      const problem = error instanceof ApiError ? error.problem : null;
      if (problem?.status === 401 || problem?.errorCode === 'ACCOUNT_DISABLED') { this.signOut(problem.detail); return; }
      this.publish({ status: problem?.errorCode === 'CTSV_ACCESS_DENIED' ? 'access_denied' : 'error',
        snapshot: null, refreshing: false, message: problem?.detail ?? 'Không thể tải quyền. Vui lòng thử lại.' });
    }
  }
  async request<T>(request: ApiRequest): Promise<ApiResponse<T>> {
    const generation = this.generation;
    const previouslyAllowed = request.contextPath && this.options.canAccess?.(this.state.snapshot, request.contextPath);
    try {
      const response = await this.send<T>(request);
      if (generation === this.generation) {
        const revision = Object.entries(response.headers).find(([key]) => key.toLowerCase() === 'x-authz-revision')?.[1];
        if (request.path !== BOOTSTRAP_PATH) this.observeRevision(revision);
      }
      return response;
    } catch (error) {
      if (generation !== this.generation || !(error instanceof ApiError)) throw error;
      const problem = error.problem;
      if (problem.status !== 401 && problem.errorCode !== 'ACCOUNT_DISABLED' && problem.errorCode !== 'CTSV_ACCESS_DENIED' && request.path !== BOOTSTRAP_PATH) {
        this.observeRevision(Object.entries(error.headers).find(([key]) => key.toLowerCase() === 'x-authz-revision')?.[1]);
      }
      if (problem.status === 401 || (problem.status === 403 && problem.errorCode === 'ACCOUNT_DISABLED')) this.signOut(problem.detail);
      else if (problem.status === 403 && problem.errorCode === 'CTSV_ACCESS_DENIED') {
        this.generation++;
        this.pendingRevision = undefined;
        clearTimeout(this.revisionTimer);
        this.publish({ status: 'access_denied', snapshot: null, refreshing: false, message: problem.detail });
      } else if (problem.status === 403 && problem.authzAction === 'RELOAD_CAPABILITIES' && previouslyAllowed) {
        if (this.flight) await this.flight;
        else if (Date.now() - this.lastRevocation >= 5000) {
          this.lastRevocation = Date.now();
          await this.bootstrap();
        }
        if (this.state.status === 'ready') this.publish({ ...this.state, message: problem.detail });
      }
      throw error;
    }
  }
  observeRevision(revision?: string) {
    if (this.state.status !== 'ready' || !revision || revision === this.state.snapshot?.authzRevision) return;
    this.pendingRevision = revision;
    clearTimeout(this.revisionTimer);
    this.revisionTimer = setTimeout(() => { void this.reloadObservedRevision(); }, 500);
  }
  private async reloadObservedRevision() {
    // Wait for an older in-flight snapshot before deciding whether a trailing read is needed.
    if (this.flight) await this.flight;
    if (this.state.status === 'ready' && this.pendingRevision && this.pendingRevision !== this.state.snapshot?.authzRevision) {
      await this.bootstrap();
    }
  }
  onVisible = async () => {
    if (this.state.status !== 'ready' || Date.now() - this.lastVisible < 30000) return;
    this.lastVisible = Date.now();
    await this.bootstrap();
  };
  attachBrowserSignals(windowTarget: Window, documentTarget: Document) {
    const focus = () => { if (documentTarget.visibilityState === 'visible') void this.onVisible(); };
    windowTarget.addEventListener('focus', focus);
    documentTarget.addEventListener('visibilitychange', focus);
    return () => {
      windowTarget.removeEventListener('focus', focus);
      documentTarget.removeEventListener('visibilitychange', focus);
    };
  }
  dispose() {
    this.generation++;
    this.pendingRevision = undefined;
    clearTimeout(this.revisionTimer);
    this.listeners.clear();
  }
}
