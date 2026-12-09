export class ApiError extends Error {
  constructor(status, code, fields = [], meta = {}) {
    super(code);
    this.status = status;
    this.code = code;
    this.errorCode = code;
    this.fields = fields;
    this.authzAction = typeof meta.authzAction === 'string' ? meta.authzAction : 'NONE';
    this.detail = typeof meta.detail === 'string' ? meta.detail : null;
    this.fieldErrors = Array.isArray(meta.fieldErrors) ? meta.fieldErrors : [];
    this.authzRevision = typeof meta.authzRevision === 'string' ? meta.authzRevision : null;
  }
}

function buildSignal(callerSignal) {
  const timeout = AbortSignal.timeout(20000);
  if (callerSignal) {
    return AbortSignal.any([callerSignal, timeout]);
  }
  return timeout;
}

function parseErrorPayload(status, value, headers) {
  const code = value?.errorCode ?? value?.code ?? 'REQUEST_FAILED';
  const rawErrors = Array.isArray(value?.errors) ? value.errors : [];
  const fields = rawErrors
    .map((item) => item?.field)
    .filter((field) => typeof field === 'string');
  const fieldErrors = rawErrors
    .filter((item) => item && typeof item === 'object')
    .map((item) => ({
      field: typeof item.field === 'string' ? item.field : '',
      message: typeof item.message === 'string' ? item.message : '',
      code: typeof item.code === 'string' ? item.code : code,
      ...(typeof item.scope === 'string' ? { scope: item.scope } : {}),
      ...(item.ballotId != null ? { ballotId: String(item.ballotId) } : {}),
      ...(item.groupId != null ? { groupId: String(item.groupId) } : {}),
      ...(item.criterionId != null ? { criterionId: String(item.criterionId) } : {}),
      ...(typeof item.column === 'string' ? { column: item.column } : {}),
    }));
  const authzRevision = headers?.get?.('X-Authz-Revision') ?? null;
  return new ApiError(status, code, fields, {
    authzAction: value?.authzAction,
    detail: value?.detail,
    fieldErrors,
    authzRevision,
  });
}

export function createAuthClient({
  fetcher = fetch,
  locks = navigator.locks,
  storage = localStorage,
  channel = new BroadcastChannel('ctsv-auth-state'),
} = {}) {
  let access = null;
  let expires = 0;
  let flight = null;
  let generation = 0;
  let currentAccountId = null;
  let hasActiveSession = false;

  const listeners = new Set();
  const sessionEndedListeners = new Set();
  const uncertain = 'ctsv.auth.uncertain';

  function clearMemorySession() {
    access = null;
    expires = 0;
    currentAccountId = null;
  }

  function notifySessionEnded(reason) {
    generation++;
    hasActiveSession = false;
    clearMemorySession();
    for (const listener of sessionEndedListeners) {
      listener(reason);
    }
  }

  channel.onmessage = (event) => {
    if (event.data === 'signed-out' || event.data === 'login-changed') {
      generation++;
      hasActiveSession = false;
      clearMemorySession();
      for (const listener of listeners) {
        listener();
      }
    }
  };

  const locked = (fn) => {
    if (!locks) {
      throw new ApiError(503, 'WEB_LOCKS_REQUIRED');
    }
    return locks.request('ctsv-auth-cookie', fn);
  };

  async function cookie(action, body) {
    const startGeneration = generation;
    return locked(async () => {
      if (action === 'lam-moi-token' && generation !== startGeneration) {
        throw new ApiError(401, 'TOKEN_EXPIRED', [], { authzAction: 'RELOGIN' });
      }
      if (action === 'lam-moi-token' && storage.getItem(uncertain)) {
        throw new ApiError(401, 'LOGIN_REQUIRED');
      }
      // Marker contains no token; persists a failed/aborted/crashed rotation as login-required.
      storage.setItem(uncertain, '1');
      try {
        const response = await fetcher('/api/xac-thuc/' + action, {
          method: 'POST',
          credentials: 'include',
          cache: 'no-store',
          signal: AbortSignal.timeout(20000),
          headers: {
            'X-CSRF-Protection': '1',
            ...(body ? { 'Content-Type': 'application/json' } : {}),
          },
          ...(body ? { body: JSON.stringify(body) } : {}),
          redirect: 'error',
        });
        if (!response.ok) {
          if (action !== 'lam-moi-token' || generation === startGeneration) {
            clearMemorySession();
          }
          const error = await response.json().catch(() => ({ code: 'REQUEST_FAILED' }));
          throw parseErrorPayload(response.status, error, response.headers);
        }
        if (action === 'dang-xuat') {
          generation++;
          hasActiveSession = false;
          clearMemorySession();
          channel.postMessage('signed-out');
          storage.removeItem(uncertain);
          return;
        }
        const value = await response.json();
        if (typeof value.accessToken !== 'string' || value.expiresIn !== 900) {
          throw new ApiError(503, 'INVALID_AUTH_RESPONSE');
        }
        storage.removeItem(uncertain);
        if (action === 'lam-moi-token' && generation !== startGeneration) {
          throw new ApiError(401, 'TOKEN_EXPIRED', [], { authzAction: 'RELOGIN' });
        }
        access = value.accessToken;
        expires = Date.now() + 900000;
        currentAccountId = typeof value.accountId === 'string' ? value.accountId : null;
        hasActiveSession = true;
        if (action === 'dang-nhap') {
          generation++;
          channel.postMessage('login-changed');
        }
        return value;
      } catch (error) {
        if (action !== 'lam-moi-token' || generation === startGeneration) {
          clearMemorySession();
        }
        throw error;
      }
    });
  }

  const refresh = () => {
    if (!flight) {
      flight = cookie('lam-moi-token').finally(() => {
        flight = null;
      });
    }
    return flight;
  };

  async function refreshForActiveSession(expectedGeneration, expectedAccountId, fallbackCode) {
    try {
      await refresh();
    } catch (refreshError) {
      if (generation === expectedGeneration) {
        const reason = refreshError instanceof ApiError ? refreshError.code : fallbackCode;
        notifySessionEnded(reason);
      }
      throw refreshError;
    }
    if (generation !== expectedGeneration) {
      return false;
    }
    if (expectedAccountId && expectedAccountId !== currentAccountId) {
      notifySessionEnded('TOKEN_REVOKED');
      throw new ApiError(401, 'TOKEN_REVOKED', [], { authzAction: 'RELOGIN' });
    }
    return Boolean(access);
  }

  async function sendAuthorized(path, options, allowExpiredRetry) {
    const requestGeneration = generation;
    const requestAccountId = currentAccountId;
    const sentAccess = access;
    if (!sentAccess) {
      throw new ApiError(401, 'TOKEN_EXPIRED', [], { authzAction: 'RELOGIN' });
    }

    const response = await fetcher(path, {
      ...options,
      redirect: 'error',
      cache: 'no-store',
      signal: buildSignal(options.signal),
      credentials: 'include',
      headers: {
        ...options.headers,
        Authorization: 'Bearer ' + sentAccess,
      },
    });
    if (response.ok) {
      return response;
    }

    const value = await response.json().catch(() => null);
    const apiError = parseErrorPayload(response.status, value, response.headers);
    // SHCN's missing-class extension is a list of public business codes, never raw Problem data.
    if (
      path.startsWith('/api/shcn/') &&
      value?.code === 'SHCN_PHAN_CONG_THIEU_LOP' &&
      Array.isArray(value.missingClasses)
    ) {
      apiError.missingClasses = value.missingClasses.filter(
        (code) => typeof code === 'string' && code.length <= 32,
      );
    }

    // Late error from a superseded session must never mutate or terminate the active session.
    if (requestGeneration !== generation) {
      throw apiError;
    }

    const method = (options.method ?? 'GET').toUpperCase();
    const isReadMethod = method === 'GET' || method === 'HEAD';
    const isRefreshableCode = apiError.code === 'TOKEN_EXPIRED' || apiError.code === 'TOKEN_MISSING';

    if (response.status === 401) {
      if (allowExpiredRetry && isReadMethod && isRefreshableCode) {
        // Another concurrent request already refreshed the token for this exact session.
        if (access && access !== sentAccess) {
          return sendAuthorized(path, options, false);
        }
        const canRetry = await refreshForActiveSession(requestGeneration, requestAccountId, apiError.code);
        if (canRetry) {
          return sendAuthorized(path, options, false);
        }
        throw apiError;
      }
      notifySessionEnded(apiError.code);
      throw apiError;
    }

    if (response.status === 403 && apiError.code === 'ACCOUNT_DISABLED') {
      notifySessionEnded('ACCOUNT_DISABLED');
    }

    throw apiError;
  }

  return {
    subscribe: (listener) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    onSessionEnded: (listener) => {
      sessionEndedListeners.add(listener);
      return () => {
        sessionEndedListeners.delete(listener);
      };
    },
    token: () => access,
    accountId: () => currentAccountId,
    sessionGeneration: () => generation,
    login: (username, password) => cookie('dang-nhap', { username, password }),
    refresh,
    logout: () => cookie('dang-xuat'),
    async request(path, options = {}) {
      if (!path.startsWith('/api/') || path.startsWith('/api/xac-thuc/dang-xuat')) {
        throw new Error('Unsupported API request');
      }
      if (!access || Date.now() >= expires - 10000) {
        if (hasActiveSession) {
          const canProceed = await refreshForActiveSession(generation, currentAccountId, 'TOKEN_EXPIRED');
          if (!canProceed) {
            throw new ApiError(401, 'TOKEN_EXPIRED', [], { authzAction: 'RELOGIN' });
          }
        } else {
          await refresh();
        }
      }
      return sendAuthorized(path, options, true);
    },
  };
}
