type Marker = { read(): Promise<boolean>; write(blocked: boolean): Promise<void> };
type Token = { accountId: string; accessToken: string; refreshExpiresAt: string; expiresAt: number };
type Result<T> = { status:number; value: T; etag: string | null };
type WriteMethod = 'POST' | 'PUT' | 'PATCH' | 'DELETE';
type ResponseEvent = { path: string; status: number; revision: string | null; action: string };
type FieldError = {
  field: string; code: string; message: string;
  scope?: string; column?: string; groupId?: string; criterionId?: string; ballotId?: string;
};

function fieldErrors(raw: unknown): FieldError[] {
  if (!Array.isArray(raw)) return [];
  const errors: FieldError[] = [];
  for (const item of raw) {
    if (typeof item?.field !== 'string' || typeof item.code !== 'string' || typeof item.message !== 'string') continue;
    const issue: FieldError = { field: item.field, code: item.code, message: item.message };
    for (const key of ['scope', 'column', 'groupId', 'criterionId', 'ballotId'] as const) {
      if (typeof item[key] === 'string') issue[key] = item[key];
    }
    errors.push(issue);
  }
  return errors;
}

export class SessionError extends Error {
  readonly status: number;
  readonly code: string;
  readonly authzAction: string;
  readonly errors: FieldError[];
  readonly revision: string | null;

  constructor(status: number, code: string, action = 'NONE', errors: FieldError[] = [], revision: string | null = null) {
    super(code);
    this.status = status;
    this.code = code;
    this.authzAction = action;
    this.errors = errors;
    this.revision = revision;
  }
}

async function pdfBytes(response:Response){
  const size=Number(response.headers.get('Content-Length'));
  if(response.status!==200||response.headers.get('Content-Type')?.split(';')[0].trim()!=='application/pdf'
    ||!Number.isSafeInteger(size)||size<5||size>32*1024*1024)throw new SessionError(502,'INVALID_PDF');
  const bytes=new Uint8Array(await response.arrayBuffer());
  if(bytes.length!==size||String.fromCharCode(...bytes.slice(0,5))!=='%PDF-')throw new SessionError(502,'INVALID_PDF');
  return bytes;
}

export class Session {
  onResponse?: (event: ResponseEvent) => void;
  onInvalidated?: () => void;
  private readonly transport: typeof fetch;
  private readonly baseURL: string;
  private readonly origin: string;
  private readonly marker: Marker;
  private token: Token | null = null;
  private generation = 0;
  private changing: Promise<void> | null = null;
  private rotating: Promise<void> | null = null;
  private loggedOut = false;
  private readonly pendingWrites = new Set<string>();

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

  private async request(path: string, options: RequestInit, pdf=false) {
    const controller = new AbortController();
    const timer = setTimeout(() => controller.abort(), 20_000);
    try {
      const response = await this.transport(this.baseURL + path, {
        ...options, redirect: 'error', cache: 'no-store', signal: controller.signal,
      });
      // Expo fetch resolves at the headers. Keep the timer through body consumption.
      const value = response.ok&&pdf ? await pdfBytes(response) : response.status === 204 ? null : await response.json().catch(() => {
        if (response.ok && options.credentials !== 'include') {
          throw new SessionError(502, 'INVALID_RESPONSE');
        }
        return null;
      });
      if (controller.signal.aborted) throw new SessionError(0, 'TIMEOUT');
      if (!response.ok) {
        const code = value?.errorCode ?? value?.code;
        const action = value?.authzAction;
        throw new SessionError(response.status,
          typeof code === 'string' && /^[A-Z][A-Z0-9_]{0,99}$/.test(code) ? code : 'REQUEST_FAILED',
          action === 'RELOGIN' || action === 'RELOAD_CAPABILITIES' ? action : 'NONE',
          fieldErrors(value?.errors), response.headers.get('X-Authz-Revision'));
      }
      return {
        status: response.status, value, etag: response.headers.get('ETag'),
        revision: response.headers.get('X-Authz-Revision'),
      };
    } catch (error) {
      if (controller.signal.aborted) throw new SessionError(0, 'TIMEOUT');
      if (error instanceof SessionError) throw error;
      throw new SessionError(0, 'NETWORK_ERROR');
    } finally {
      clearTimeout(timer);
    }
  }

  private invalidate() {
    const active = this.token !== null;
    this.generation++;
    this.token = null;
    if (active) this.onInvalidated?.();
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
      const started = Date.now();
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
      this.token = {
        accountId: value.accountId, accessToken: value.accessToken, refreshExpiresAt: value.refreshExpiresAt,
        expiresAt: started + value.expiresIn * 1000,
      };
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
    return (await this.read<T>(path)).value;
  }

  async read<T>(path: string, accept?:string): Promise<Result<T>> {
    if(accept!==undefined&&(!path.startsWith('/api/ctsv/hoc-bong/ca-nhan/')||
      !/^application\/vnd\.ctsv\.hocbong\.(?:sponsored-(?:notices|applications|supplements|review)|awards-signing)-1\+json$/.test(accept))){
      throw new SessionError(400,'INVALID_HEADER');
    }
    return this.authorized<T>(path, 'GET', accept?{Accept:accept}:{});
  }

  async publishedPdf(id:string){
    if(!/^[1-9]\d{0,18}$/.test(id))throw new SessionError(400,'INVALID_API_PATH');
    const path='/api/ctsv/hoc-bong/ca-nhan/kkht/ket-qua-cong-bo/'+id+'/noi-dung';
    return (await this.authorized<Uint8Array>(path,'GET',{Accept:'application/pdf'})).value;
  }

  async write<T>(path: string, method: WriteMethod, body: unknown, headers: Record<string, string> = {}): Promise<Result<T>> {
    if (!['POST', 'PUT', 'PATCH', 'DELETE'].includes(method)) throw new SessionError(400, 'INVALID_METHOD');
    const safe: Record<string, string> = {};
    for (const [key, value] of Object.entries(headers)) {
      if (!['If-Match', 'Idempotency-Key', 'X-Request-Id'].includes(key) ||
          typeof value !== 'string' || /[\r\n\0]/.test(value)) {
        throw new SessionError(400, 'INVALID_HEADER');
      }
      safe[key] = value;
    }
    if (body !== undefined) safe['Content-Type'] = 'application/json';
    const key = this.generation + ':' + path;
    if (this.pendingWrites.has(key)) throw new SessionError(409, 'WRITE_BUSY');
    this.pendingWrites.add(key);
    try {
      return await this.authorized<T>(path, method, safe, JSON.stringify(body));
    } finally {
      this.pendingWrites.delete(key);
    }
  }

  private async authorized<T>(path: string, method: 'GET' | WriteMethod, headers: Record<string, string>,
                              body?: string): Promise<Result<T>> {
    if (method !== 'GET' && path.startsWith('/api/xac-thuc/')) throw new SessionError(400, 'INVALID_API_PATH');
    if (!/^\/api\/(?:xac-thuc\/toi|(?:ctsv|shcn)\/[\w/-]+)(?:\?[^#\s\\]*)?$/.test(path)) {
      throw new SessionError(400, 'INVALID_API_PATH');
    }
    const generation = this.generation;
    // Like the web client, reserve ten seconds before dispatching a non-replayable command.
    if (method !== 'GET' && this.token && (this.rotating || Date.now() >= this.token.expiresAt - 10_000)) {
      await this.refresh();
    }
    for (let attempt = 0; ; attempt++) {
      this.check(generation);
      const sent = this.token;
      if (!sent) throw new SessionError(401, 'LOGIN_REQUIRED', 'RELOGIN');
      try {
        const response = await this.request(path, {
          method, body, credentials: 'omit',
          headers: { ...headers, Authorization: 'Bearer ' + sent.accessToken },
        },headers.Accept==='application/pdf');
        if (method === 'GET' && response.status === 204) throw new SessionError(502, 'INVALID_RESPONSE');
        this.check(generation);
        if (sent === this.token) {
          this.onResponse?.({ path, status: response.status, revision: response.revision, action: 'NONE' });
        }
        return { status:response.status, value: response.value, etag: response.etag };
      } catch (error) {
        this.check(generation);
        if (!(error instanceof SessionError)) throw error;
        if (method === 'GET' && attempt === 0 && error.status === 401 &&
            (error.code === 'TOKEN_EXPIRED' || error.code === 'TOKEN_MISSING')) {
          // A late 401 can arrive after a different GET already refreshed this session.
          if (sent === this.token) await this.refresh();
          continue;
        }
        if (sent === this.token && (error.status === 401 || error.code === 'ACCOUNT_DISABLED' ||
            error.authzAction === 'RELOGIN')) {
          this.invalidate();
          await this.setBlocked(true);
        } else if (sent === this.token && error.status > 0) {
          this.onResponse?.({ path, status: error.status, revision: error.revision, action: error.authzAction });
        }
        throw error;
      }
    }
  }
}
