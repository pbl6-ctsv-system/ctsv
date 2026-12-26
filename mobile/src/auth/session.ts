type Marker = { read(): Promise<boolean>; write(blocked: boolean): Promise<void> };
type Token = { accountId: string; accessToken: string; refreshExpiresAt: string };

export class SessionError extends Error {
  readonly status: number;
  readonly code: string;
  readonly authzAction: string;

  constructor(status: number, code: string, action = 'NONE') {
    super(code);
    this.status = status;
    this.code = code;
    this.authzAction = action;
  }
}

export class Session {
  private readonly transport: typeof fetch;
  private readonly baseURL: string;
  private readonly origin: string;
  private readonly marker: Marker;
  private token: Token | null = null;
  private generation = 0;
  private changing: Promise<void> | null = null;
  private rotating: Promise<void> | null = null;
  private loggedOut = false;

  constructor(transport: typeof fetch, baseURL: string, origin: string, marker: Marker) {
    if (![baseURL, origin].every(value => /^https:\/\/[a-zA-Z0-9.-]+(?::\d{1,5})?$/.test(value))) {
      throw new SessionError(400, 'INVALID_ORIGIN');
    }
    this.transport = transport;
    this.baseURL = baseURL;
    this.origin = origin;
    this.marker = marker;
  }

  get accountId() { return this.token?.accountId ?? null; }
  get refreshExpiresAt() { return this.token?.refreshExpiresAt ?? null; }

  private async request(path: string, options: RequestInit) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 20_000);
    try {
      const response = await this.transport(this.baseURL + path, {
        ...options, redirect: 'error', cache: 'no-store', signal: controller.signal,
      });
      // Expo fetch resolves at the headers. Keep the timer through body consumption.
      const value = response.status === 204 ? null : await response.json().catch(() => {
        if (response.ok && options.method === 'GET') throw new SessionError(502, 'INVALID_RESPONSE');
        return null;
      });
      if (controller.signal.aborted) throw new SessionError(0, 'TIMEOUT');
      if (!response.ok) {
        const code = value?.errorCode ?? value?.code;
        const action = value?.authzAction;
        throw new SessionError(response.status,
          typeof code === 'string' && /^[A-Z][A-Z0-9_]{0,99}$/.test(code) ? code : 'REQUEST_FAILED',
          action === 'RELOGIN' || action === 'RELOAD_CAPABILITIES' ? action : 'NONE');
      }
      return {status: response.status, value};
    } catch (error) {
      if (controller.signal.aborted) throw new SessionError(0, 'TIMEOUT');
      if (error instanceof SessionError) throw error;
      throw new SessionError(0, 'NETWORK_ERROR');
    } finally {
      clearTimeout(timer);
    }
  }

  private invalidate() {
    this.generation++;
    this.token = null;
  }

  private check(generation: number) {
    if (generation !== this.generation) throw new SessionError(401, 'SESSION_CHANGED');
  }

  private async setBlocked(blocked: boolean) {
    try {
      await this.marker.write(blocked);
    } catch {
      throw new SessionError(0, 'SESSION_STORAGE_ERROR');
    }
  }

  private async cookie(action: string, credentials?: { username: string; password: string }) {
    return this.request('/api/xac-thuc/' + action, {
      method: 'POST', credentials: 'include',
      headers: {
        Origin: this.origin, 'X-CSRF-Protection': '1',
        ...(credentials && { 'Content-Type': 'application/json' }),
      },
      ...(credentials && { body: JSON.stringify(credentials) }),
    });
  }

  private async issue(credentials?: { username: string; password: string }) {
    const generation = this.generation;
    try {
      if (!credentials) {
        const blocked = await this.marker.read().catch(() => {
          throw new SessionError(0, 'SESSION_STORAGE_ERROR');
        });
        if (blocked) throw new SessionError(401, 'LOGIN_REQUIRED', 'RELOGIN');
      }
      this.check(generation);
      // A crash after dispatch could leave an already consumed cookie in the native jar.
      await this.setBlocked(true);
      const {status, value} = await this.cookie(credentials ? 'dang-nhap' : 'lam-moi-token', credentials);
      this.check(generation);
      if (status !== 200 || value?.tokenType !== 'Bearer' || value.expiresIn !== 900 ||
          typeof value.accessToken !== 'string' || !value.accessToken ||
          typeof value.accountId !== 'string' || !value.accountId ||
          typeof value.refreshExpiresAt !== 'string' || !Number.isFinite(Date.parse(value.refreshExpiresAt))) {
        throw new SessionError(503, 'INVALID_AUTH_RESPONSE');
      }
      if (this.token && this.token.accountId !== value.accountId) {
        throw new SessionError(401, 'TOKEN_REVOKED', 'RELOGIN');
      }
      if (this.token && Date.parse(this.token.refreshExpiresAt) !== Date.parse(value.refreshExpiresAt)) {
        throw new SessionError(503, 'INVALID_AUTH_RESPONSE');
      }
      await this.setBlocked(false);
      this.check(generation);
      this.token = value;
      this.loggedOut = false;
    } catch (error) {
      if (generation === this.generation) this.invalidate();
      throw error;
    }
  }

  async login(username: string, password: string): Promise<void> {
    if (!username.trim() || !password) throw new SessionError(400, 'INVALID_CREDENTIALS');
    if (this.changing || this.rotating) throw new SessionError(409, 'AUTH_BUSY');
    this.invalidate();
    this.changing = this.issue({ username, password }).finally(() => { this.changing = null; });
    return this.changing;
  }

  private rotate() {
    if (this.changing) throw new SessionError(409, 'AUTH_BUSY');
    this.rotating ??= this.issue().finally(() => { this.rotating = null; });
    return this.rotating;
  }

  async restore(): Promise<boolean> {
    if (this.loggedOut) return false;
    if (this.token) return true;
    try {
      await this.rotate();
      return true;
    } catch (error) {
      if (error instanceof SessionError && error.status === 401) return false;
      throw error;
    }
  }

  async refresh(): Promise<void> {
    if (!this.token) throw new SessionError(401, 'LOGIN_REQUIRED', 'RELOGIN');
    return this.rotate();
  }

  async logout(): Promise<void> {
    if (this.changing) throw new SessionError(409, 'AUTH_BUSY');
    this.invalidate();
    this.loggedOut = true;
    // Serialize native Set-Cookie changes. A late rotation cannot sign us back in.
    this.changing = (async () => {
      await this.rotating?.catch(() => undefined);
      // Revocation can still succeed if local storage is full. A 204 alone does not
      // prove revocation, so surface storage failure even if the server answered.
      const storageError = await this.setBlocked(true).catch(error => error);
      const response = await this.cookie('dang-xuat').catch(error => { throw storageError ?? error; });
      if (storageError) throw storageError;
      if (response.status !== 204) throw new SessionError(503, 'INVALID_AUTH_RESPONSE');
    })().finally(() => { this.changing = null; });
    return this.changing;
  }

  async get<T>(path: string): Promise<T> {
    if (!/^\/api\/(?:xac-thuc\/toi|(?:ctsv|shcn)\/[\w/-]+)(?:\?[^#\s\\]*)?$/.test(path)) {
      throw new SessionError(400, 'INVALID_API_PATH');
    }
    const generation = this.generation;
    for (let attempt = 0; ; attempt++) {
      this.check(generation);
      const sent = this.token;
      if (!sent) throw new SessionError(401, 'LOGIN_REQUIRED', 'RELOGIN');
      try {
        const response = await this.request(path, {
          method: 'GET', credentials: 'omit',
          headers: { Authorization: 'Bearer ' + sent.accessToken },
        });
        if (response.status === 204) throw new SessionError(502, 'INVALID_RESPONSE');
        this.check(generation);
        return response.value;
      } catch (error) {
        this.check(generation);
        if (!(error instanceof SessionError)) throw error;
        if (attempt === 0 && error.status === 401 &&
            (error.code === 'TOKEN_EXPIRED' || error.code === 'TOKEN_MISSING')) {
          // A late 401 can arrive after a different GET already refreshed this session.
          if (sent === this.token) await this.refresh();
          continue;
        }
        if (sent === this.token && (error.status === 401 || error.code === 'ACCOUNT_DISABLED' ||
            error.authzAction === 'RELOGIN')) {
          this.invalidate();
          await this.setBlocked(true);
        }
        throw error;
      }
    }
  }
}
