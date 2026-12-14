import { createContext, useCallback, useContext, useEffect, useState } from 'react';
import { SYNC_API } from '../../shared/authz/adminPaths.mjs';
import { apiJson } from '../../shared/api/http';
import type { AuthClient } from '../../shared/types/api';
import { isId, type Command } from './syncAdminModel';
import type { Overview, Group, History } from './syncAdminTypes';

const GROUPS_API = SYNC_API + '/goi/';

export function overview(client: AuthClient, signal: AbortSignal) {
  return apiJson<Overview>(client, SYNC_API + '/tong-quan', { signal }).then(response => response.data);
}

export function groupDetail(client: AuthClient, id: string, signal: AbortSignal) {
  return apiJson<Group>(client, GROUPS_API + encodeURIComponent(id), { signal }).then(response => response.data);
}

export function history(client: AuthClient, query: string, signal: AbortSignal) {
  return apiJson<History>(client, SYNC_API + '/luot?' + query, { signal }).then(response => response.data);
}

export async function dispatch(client: AuthClient, request: Command, key: string, signal: AbortSignal) {
  const response = await apiJson<{ groupId: string }>(client, SYNC_API + request.path, {
    method: 'POST',
    body: request.body,
    idempotencyKey: key,
    signal,
  });
  const { groupId } = response.data;
  // Poll only the matching, same-service group, never a URL provided by another origin.
  if (response.status !== 202 || !groupId || !isId(groupId) || response.location !== GROUPS_API + groupId) {
    throw new Error('Missing dispatch receipt');
  }
  return groupId;
}

export const emptyFilter = { resource: '', groupId: '', status: '', page: 0 };
export type HistoryFilter = typeof emptyFilter;

export const AccessFailure = createContext<((error: unknown) => void) | null>(null);

interface Load<T> {
  key: string;
  data?: T;
  version?: number;
  error?: unknown;
  at?: Date;
}

export const pollOverview = (data: Overview) => data.activeGroups.length || data.readiness.runningCount ? 10000 : 0;
export const pollGroup = (data: Group) => data.status === 'RUNNING' ? 3000 : 0;

// Arm one timer after completion. Ignore late responses even when the transport ignores abort.
export function useRead<T>(key: string, load: (signal: AbortSignal) => Promise<T>, version: number,
  poll?: (value: T) => number) {
  const failClosed = useContext(AccessFailure);
  const [state, set] = useState<Load<T>>({ key: '' });
  useEffect(() => {
    if (!key) return;
    let controller: AbortController | undefined;
    let timer: number | undefined;
    function clear() {
      window.clearTimeout(timer);
      controller?.abort();
    }
    async function read() {
      clear();
      if (document.hidden) return;
      controller = new AbortController();
      const { signal } = controller;
      try {
        const data = await load(signal);
        if (signal.aborted) return;
        set({ key, data, version, at: new Date() });
        const delay = poll?.(data);
        if (delay) timer = window.setTimeout(read, delay);
      } catch (error) {
        if (signal.aborted) return;
        if ((error as {status?: number})?.status === 403) failClosed?.(error);
        else set(old => ({ ...(old.key === key ? old : { key }), error }));
      }
    }
    void read();
    document.addEventListener('visibilitychange', read);
    return () => {
      clear();
      document.removeEventListener('visibilitychange', read);
    };
  }, [load, key, version, poll, failClosed]);
  return state.key === key ? state : { key } as Load<T>;
}

export function useHistory(client: AuthClient, filter: HistoryFilter, version: number, visible: boolean) {
  const [retry, setRetry] = useState(0);
  const { resource, groupId, status, page } = filter;
  const invalid = groupId !== '' && !isId(groupId);
  const params = new URLSearchParams({ page: String(page), size: '10' });
  if (groupId) params.set('groupId', groupId);
  if (resource) params.set('resource', resource);
  if (status) params.set('status', status);
  const query = !visible || invalid ? '' : params.toString();
  const load = useCallback((signal: AbortSignal) => history(client, query, signal), [client, query]);
  const { data, error } = useRead(query, load, version + retry);
  return { data, error, invalid, retry: () => setRetry(n => n + 1) };
}
