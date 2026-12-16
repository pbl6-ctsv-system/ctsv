import { useCallback, useEffect, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { getUserEffectivePermissions, listGrants } from './authzAdminApi';
import type { GrantStatus, GrantSummaryResponse, PageResponse, UserEffectivePermissionsResponse } from './authzAdminTypes';

type ReadResult<T> = { client: AuthClient; key: string; data?: T; error?: unknown };
type GrantPage = PageResponse<GrantSummaryResponse>;

type GrantRead = { status: GrantStatus; page: number; size: number; data?: GrantPage; error?: unknown };
type GrantCache = {
  client: AuthClient;
  userId: string;
  version: number;
  first: Partial<Record<GrantStatus, GrantRead>>;
  latest?: GrantRead;
};

function useGrantPages(
  client: AuthClient, userId: string, version: number, status: GrantStatus, page: number, size: number, enabled: boolean,
) {
  const [cache, setCache] = useState<GrantCache>();
  const matchingUser = cache?.client === client && cache.userId === userId ? cache : undefined;
  const pages = matchingUser?.version === version ? matchingUser : undefined;
  const selected = page === 0 ? pages?.first[status] : pages?.latest;
  const current = selected?.status === status && selected.page === page && selected.size === size ? selected : undefined;
  const previous = matchingUser?.latest?.status === status ? matchingUser.latest.data : matchingUser?.first[status]?.data;
  const retry = useCallback(() => {
    setCache((old) => old && {
      ...old, latest: undefined, first: page === 0 ? { ...old.first, [status]: undefined } : old.first,
    });
  }, [page, status]);

  useEffect(() => {
    if (!userId) {
      setCache(undefined);
      return;
    }
    if (!enabled || current) return;
    const controller = new AbortController();
    const { signal } = controller;
    function settle(result: Pick<GrantRead, 'data' | 'error'>) {
      if (signal.aborted) return;
      const latest = { status, page, size, ...result };
      // Only the first page of each visited tab and the most recent page are retained.
      setCache((old) => {
        const first = old?.client === client && old.userId === userId && old.version === version ? old.first : {};
        return { client, userId, version, latest, first: page === 0 ? { ...first, [status]: latest } : first };
      });
    }
    queueMicrotask(() => {
      if (signal.aborted) return;
      void listGrants(client, { userId, status, page, size }, signal)
        .then((data) => {
          if (data.items.some((grant) => grant.userId !== userId || grant.grantStatus !== status)) {
            throw new Error('Lượt cấp trả về không khớp người dùng hoặc trạng thái đã chọn.');
          }
          settle({ data });
        })
        .catch((error: unknown) => settle({ error }));
    });
    return () => controller.abort();
  }, [client, userId, version, status, page, size, enabled, current]);
  return { current, first: pages?.first, previous: current ? undefined : previous, retry };
}

export function useUserInspection(
  client: AuthClient, userId: string, page: number, version: number, status: GrantStatus, isActive: boolean, size = 20,
) {
  const [identity, setIdentity] = useState<ReadResult<UserEffectivePermissionsResponse>>();
  const [identityRetry, setIdentityRetry] = useState(0);
  const identityKey = [userId, version, identityRetry].join('/');
  const currentIdentity = identity?.client === client && identity.key === identityKey ? identity : undefined;
  const hasIdentity = currentIdentity != null;
  // Keep the same person's heading stable while a mutation refreshes the current inspector.
  const displayIdentity = hasIdentity ? currentIdentity.data
    : identity?.client === client && identity.data?.userId === userId ? identity.data : undefined;

  useEffect(() => {
    if (!userId) {
      setIdentity(undefined);
      return;
    }
    if (!isActive || hasIdentity) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void getUserEffectivePermissions(client, userId, signal)
        .then((data) => {
          if (signal.aborted) return;
          if (data.userId !== userId) {
            throw new Error('Thông tin trả về không khớp người dùng đã chọn.');
          }
          setIdentity({ client, key: identityKey, data });
        })
        .catch((error: unknown) => {
          if (!signal.aborted) setIdentity({ client, key: identityKey, error });
        });
    });
    return () => controller.abort();
  }, [client, userId, identityKey, isActive, hasIdentity]);

  const { current: currentGrants, first, previous, retry: retryGrants } =
    useGrantPages(client, userId, version, status, page, size, isActive);
  const counts = displayIdentity?.grantCounts;
  const activeTotal = first?.ACTIVE?.data?.page.totalElements ?? counts?.ACTIVE;
  const scheduledTotal = first?.SCHEDULED?.data?.page.totalElements ?? counts?.SCHEDULED;
  const endedTotal = first?.ENDED?.data?.page.totalElements ?? counts?.ENDED;

  return useMemo(() => {
    if (!userId) return null;
    const tabTotals = { ACTIVE: activeTotal, SCHEDULED: scheduledTotal, ENDED: endedTotal };
    if (currentGrants?.data) tabTotals[status] = currentGrants.data.page.totalElements;
    return {
      data: displayIdentity,
      identityLoading: !currentIdentity,
      identityError: currentIdentity?.error,
      grants: currentGrants?.data ?? previous,
      tabTotals,
      grantsError: currentGrants?.error,
      grantsLoading: !currentGrants,
      page,
      status,
      retryIdentity: () => setIdentityRetry((tick) => tick + 1),
      retryGrants,
    };
  }, [userId, currentIdentity, displayIdentity, currentGrants, previous, activeTotal, scheduledTotal, endedTotal, page, status, retryGrants]);
}
