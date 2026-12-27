import { useSyncExternalStore } from 'react';
import { ApiError } from '../auth/auth-client.mjs';
import type { AuthClient } from '../types/api';
import type {
  AccessMode,
  AreaAccessView,
  AuthzBootstrapSnapshot,
  AuthzStoreState,
  DynamicScope,
  SubsystemCode,
} from './authzTypes';

export const AUTHZ_BOOTSTRAP_PATH = '/api/ctsv/nen-tang/toi/quyen-han';
const RELOAD_COOLDOWN_MS = 5_000;
const FOCUS_THROTTLE_MS = 30_000;

const VALID_SUBSYSTEM_PATTERN = /^[A-Z][A-Z0-9_]{1,31}$/;
const VALID_DYNAMIC_SCOPES = new Set<string>(['CA_NHAN', 'LOP', 'DON_VI']);

export type RefreshTrigger =
  | { trigger: 'reload_required'; hadPermissionCheck?: boolean }
  | { trigger: 'revision_mismatch'; observedRevision: string }
  | { trigger: 'visibility_focus' }
  | { trigger: 'manual' };

export interface AuthzStoreOptions {
  now?: () => number;
}

export interface AuthzStore {
  getState: () => AuthzStoreState;
  subscribe: (listener: () => void) => () => void;
  bootstrap: (client: Pick<AuthClient, 'request'>, accountId?: string) => Promise<void>;
  refreshPermissions: (client: Pick<AuthClient, 'request'>, trigger: RefreshTrigger) => Promise<void>;
  clear: () => void;
}

const UNAUTHENTICATED_STATE: AuthzStoreState = Object.freeze({
  status: 'unauthenticated',
  snapshot: null,
  errorCode: null,
  refreshErrorCode: null,
});

function isRecord(value: unknown): value is Record<string, unknown> {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

function isSubsystemCode(value: string): value is SubsystemCode {
  return VALID_SUBSYSTEM_PATTERN.test(value);
}

function isDynamicScope(value: string): value is DynamicScope {
  return VALID_DYNAMIC_SCOPES.has(value);
}

function parseStrictMode(value: unknown): AccessMode {
  if (value === 'ACTIVE' || value === 'HISTORY_ONLY') {
    return value;
  }
  throw new ApiError(503, 'DEPENDENCY_UNAVAILABLE');
}

function freezeStrings(value: unknown): readonly string[] {
  if (!Array.isArray(value)) {
    return Object.freeze([]);
  }
  return Object.freeze(value.filter((item): item is string => typeof item === 'string'));
}

function normalizeSnapshot(raw: unknown): AuthzBootstrapSnapshot {
  if (
    !isRecord(raw) ||
    typeof raw.authzRevision !== 'string' ||
    !raw.authzRevision.trim() ||
    !isRecord(raw.identity)
  ) {
    throw new ApiError(503, 'DEPENDENCY_UNAVAILABLE');
  }
  if (typeof raw.identity.userId !== 'string' || !raw.identity.userId) {
    throw new ApiError(503, 'DEPENDENCY_UNAVAILABLE');
  }

  const mgmtRaw = isRecord(raw.managementPermissions) ? raw.managementPermissions : {};
  const managementPermissions: Partial<Record<SubsystemCode, readonly string[]>> = {};
  for (const [key, value] of Object.entries(mgmtRaw)) {
    if (isSubsystemCode(key)) {
      managementPermissions[key] = freezeStrings(value);
    }
  }

  const areasRaw = isRecord(raw.contextualAreas) ? raw.contextualAreas : {};
  const contextualAreas: Partial<
    Record<SubsystemCode, Readonly<Partial<Record<DynamicScope, Readonly<AreaAccessView>>>>>
  > = {};
  for (const [subKey, scopeMapRaw] of Object.entries(areasRaw)) {
    if (!isSubsystemCode(subKey) || !isRecord(scopeMapRaw)) {
      continue;
    }
    const scopeMap: Partial<Record<DynamicScope, Readonly<AreaAccessView>>> = {};
    for (const [scopeKey, areaRaw] of Object.entries(scopeMapRaw)) {
      if (!isDynamicScope(scopeKey) || !isRecord(areaRaw)) {
        continue;
      }
      const mode = parseStrictMode(areaRaw.mode);
      const roleAccess = Array.isArray(areaRaw.roleAccess)
        ? Object.freeze(
            areaRaw.roleAccess
              .filter(isRecord)
              .filter((r) => typeof r.roleCode === 'string')
              .map((r) =>
                Object.freeze({
                  roleCode: r.roleCode as string,
                  mode: parseStrictMode(r.mode),
                }),
              ),
          )
        : Object.freeze([]);
      scopeMap[scopeKey] = Object.freeze({
        mode,
        roleAccess,
        navPermissions: freezeStrings(areaRaw.navPermissions),
      });
    }
    contextualAreas[subKey] = Object.freeze(scopeMap);
  }

  const degradedModules = Object.freeze(
    freezeStrings(raw.degradedModules).filter(isSubsystemCode),
  );

  return Object.freeze({
    authzRevision: raw.authzRevision,
    identity: Object.freeze({
      userId: raw.identity.userId,
      studentId: typeof raw.identity.studentId === 'string' ? raw.identity.studentId : null,
      staffId: typeof raw.identity.staffId === 'string' ? raw.identity.staffId : null,
      fullName: typeof raw.identity.fullName === 'string' ? raw.identity.fullName.trim() || null : null,
    }),
    authFunctions: freezeStrings(raw.authFunctions),
    platformPermissions: freezeStrings(raw.platformPermissions),
    managementPermissions: Object.freeze(managementPermissions),
    contextualAreas: Object.freeze(contextualAreas),
    degradedModules,
  });
}

export function createAuthzStore(options: AuthzStoreOptions = {}): AuthzStore {
  const now = options.now ?? (() => Date.now());
  const listeners = new Set<() => void>();

  let state: AuthzStoreState = UNAUTHENTICATED_STATE;
  let inFlight: Promise<void> | null = null;
  let activeAccountId: string | null = null;
  let lastReloadErrorAt = Number.NEGATIVE_INFINITY;
  let lastFocusRefreshAt = Number.NEGATIVE_INFINITY;
  let seq = 0;

  function emit(next: AuthzStoreState): void {
    state = Object.freeze(next);
    for (const listener of listeners) {
      listener();
    }
  }

  async function fetchSnapshot(
    client: Pick<AuthClient, 'request'>,
    isHotRefresh: boolean,
    runSeq: number,
  ): Promise<void> {
    try {
      const response = await client.request(AUTHZ_BOOTSTRAP_PATH, { method: 'GET' });
      const payload = await response.json();
      const snapshot = normalizeSnapshot(payload);
      if (runSeq !== seq) {
        return;
      }
      emit({
        status: 'ready',
        snapshot,
        errorCode: null,
        refreshErrorCode: null,
      });
    } catch (error) {
      if (runSeq !== seq) {
        return;
      }
      if (error instanceof ApiError) {
        if (error.status === 401 || (error.status === 403 && error.code === 'ACCOUNT_DISABLED')) {
          emit(UNAUTHENTICATED_STATE);
          return;
        }
        if (error.status === 403 && (error.code === 'CTSV_ACCESS_DENIED' || error.code === 'PERMISSION_DENIED')) {
          emit({
            status: 'access_denied',
            snapshot: null,
            errorCode: error.code,
            refreshErrorCode: null,
          });
          return;
        }
      }
      const errorCode = error instanceof ApiError ? error.code : 'DEPENDENCY_UNAVAILABLE';
      if (isHotRefresh && state.status === 'ready' && state.snapshot) {
        emit({
          status: 'ready',
          snapshot: state.snapshot,
          errorCode: null,
          refreshErrorCode: errorCode,
        });
        return;
      }
      emit({
        status: 'error',
        snapshot: null,
        errorCode,
        refreshErrorCode: null,
      });
    }
  }

  function startFetch(client: Pick<AuthClient, 'request'>, isHotRefresh: boolean): Promise<void> {
    if (inFlight) {
      return inFlight;
    }
    const runSeq = seq;
    inFlight = fetchSnapshot(client, isHotRefresh, runSeq).finally(() => {
      if (runSeq === seq) {
        inFlight = null;
      }
    });
    return inFlight;
  }

  return {
    getState: () => state,
    subscribe: (listener) => {
      listeners.add(listener);
      return () => {
        listeners.delete(listener);
      };
    },
    bootstrap(client, accountId) {
      if (
        accountId &&
        activeAccountId === accountId &&
        (state.status === 'bootstrapping' || state.status === 'ready')
      ) {
        return inFlight ?? Promise.resolve();
      }
      seq++;
      activeAccountId = accountId ?? null;
      inFlight = null;
      lastReloadErrorAt = Number.NEGATIVE_INFINITY;
      lastFocusRefreshAt = Number.NEGATIVE_INFINITY;
      emit({
        status: 'bootstrapping',
        snapshot: null,
        errorCode: null,
        refreshErrorCode: null,
      });
      return startFetch(client, false);
    },
    refreshPermissions(client, trigger) {
      if (trigger.trigger === 'manual') {
        if (state.status === 'bootstrapping' && inFlight) {
          return inFlight;
        }
        if (state.status !== 'ready') {
          const prevAccount = activeAccountId ?? undefined;
          activeAccountId = null;
          return this.bootstrap(client, prevAccount);
        }
        return startFetch(client, true);
      }
      if (state.status !== 'ready' || !state.snapshot) {
        return Promise.resolve();
      }
      if (trigger.trigger === 'reload_required') {
        if (trigger.hadPermissionCheck === false) {
          return Promise.resolve();
        }
        const t = now();
        if (t - lastReloadErrorAt < RELOAD_COOLDOWN_MS) {
          return Promise.resolve();
        }
        lastReloadErrorAt = t;
        return startFetch(client, true);
      }
      if (trigger.trigger === 'revision_mismatch') {
        if (!trigger.observedRevision || trigger.observedRevision === state.snapshot.authzRevision) {
          return Promise.resolve();
        }
        return startFetch(client, true);
      }
      const t = now();
      if (t - lastFocusRefreshAt < FOCUS_THROTTLE_MS) {
        return Promise.resolve();
      }
      lastFocusRefreshAt = t;
      return startFetch(client, true);
    },
    clear() {
      seq++;
      activeAccountId = null;
      inFlight = null;
      lastReloadErrorAt = Number.NEGATIVE_INFINITY;
      lastFocusRefreshAt = Number.NEGATIVE_INFINITY;
      emit(UNAUTHENTICATED_STATE);
    },
  };
}

export function useAuthzStore(store: AuthzStore): AuthzStoreState {
  return useSyncExternalStore(store.subscribe, store.getState, store.getState);
}
