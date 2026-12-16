import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import type { AdminLocation, QueryChanges } from './adminLocation';
import { pageNumber, pageSize } from './adminLocation';
import type { PageResponse } from './authzAdminTypes';

export function useDirectoryFilters(location: AdminLocation, active: boolean) {
  const { params, update } = location;
  const keyword = (params.get('keyword') ?? '').slice(0, 256);
  const [draft, setDraft] = useState(keyword);
  useLayoutEffect(() => setDraft(keyword), [keyword]);
  const pending = draft.trim() !== keyword;
  useEffect(() => {
    if (!active || !pending) return;
    const timer = window.setTimeout(() => update({ keyword: draft.trim(), page: null }), 300);
    return () => window.clearTimeout(timer);
  }, [active, draft, pending, update]);

  function apply(changes: QueryChanges) {
    const next = { keyword: draft.trim(), page: null, ...changes };
    setDraft(String(next.keyword ?? ''));
    update(next);
  }
  return {
    keyword, draft, setDraft, pending, apply,
    page: pageNumber(params.get('page')),
    size: pageSize(params.get('size')),
    onPageChange: (page: number) => update({ page: page || null }),
    onPageSizeChange: (size: number) => apply({ size }),
  };
}

type PageResult<T> = {
  client: AuthClient;
  generation: number;
  canManageUsers: boolean;
  key: string;
  data?: PageResponse<T>;
  error?: unknown;
};

/** Keep only the last page for this view. Never expose another session's data while loading. */
export function useDirectoryPage<T>(
  client: AuthClient, enabled: boolean, keyParts: unknown[],
  request: (signal: AbortSignal) => Promise<PageResponse<T>>,
  canManageUsers = false,
) {
  const [attempt, setAttempt] = useState(0);
  const [result, setResult] = useState<PageResult<T>>();
  const read = useRef(request);
  useLayoutEffect(() => { read.current = request; });
  const key = JSON.stringify([...keyParts, attempt]);
  const generation = client.sessionGeneration();
  // The same client instance can survive login changes. A permission downgrade also changes masking.
  const previous = result?.client === client && result.generation === generation &&
    result.canManageUsers === canManageUsers ? result : undefined;
  const data = previous?.data;
  const current = previous?.key === key ? previous : undefined;
  const settled = current != null;
  const retry = useCallback(() => setAttempt((n) => n + 1), []);
  useEffect(() => {
    if (!enabled || settled) return;
    const controller = new AbortController();
    const { signal } = controller;
    const fetchPage = read.current;
    const stale = () => signal.aborted || generation !== client.sessionGeneration();
    queueMicrotask(() => {
      if (stale()) return;
      void fetchPage(signal).then((next) => {
        if (!stale()) setResult({ client, generation, canManageUsers, key, data: next });
      }).catch((error: unknown) => {
        if (stale()) return;
        const status = (error as { status?: number } | null)?.status;
        setResult({
          client, generation, canManageUsers, key, error,
          data: status === 401 || status === 403 ? undefined : data,
        });
      });
    });
    return () => controller.abort();
  }, [client, generation, canManageUsers, data, enabled, key, settled]);
  return { data, error: current?.error, loading: !settled, retry };
}
