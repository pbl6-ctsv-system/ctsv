import { useCallback, useEffect, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { getUserEffectivePermissions, listGrants } from './authzAdminApi';
import type { GrantStatus, GrantSummaryResponse, PageResponse, UserEffectivePermissionsResponse } from './authzAdminTypes';

type ReadResult<T> = { client: AuthClient; key: string; data?: T; error?: unknown };
type GrantPage = PageResponse<GrantSummaryResponse>;

function useGrantPage(
  client: AuthClient, userId: string, version: number, status: GrantStatus, page: number, enabled: boolean,
) {
  const [result, setResult] = useState<ReadResult<GrantPage>>();
  const [attempt, setAttempt] = useState(0);
  const retry = useCallback(() => setAttempt((tick) => tick + 1), []);
  const key = [userId, version, status, page, attempt].join('/');
  const current = result?.client === client && result.key === key ? result : undefined;
  const settled = current != null;

  useEffect(() => {
    if (!userId) {
      setResult(undefined);
      return;
    }
    if (!enabled || settled) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void listGrants(client, { userId, status, page, size: 10 }, signal)
        .then((data) => {
          if (signal.aborted) return;
          if (data.items.some((grant) => grant.userId !== userId)) {
            throw new Error('Lượt cấp trả về không khớp người dùng đã chọn.');
          }
          setResult({ client, key, data });
        })
        .catch((error: unknown) => {
          if (!signal.aborted) setResult({ client, key, error });
        });
    });
    return () => controller.abort();
  }, [client, userId, status, page, key, enabled, settled]);
  return { current, retry };
}

export function useUserInspection(
  client: AuthClient, userId: string, page: number, version: number, status: GrantStatus, isActive: boolean,
) {
  const [identity, setIdentity] = useState<ReadResult<UserEffectivePermissionsResponse>>();
  const [identityRetry, setIdentityRetry] = useState(0);
  const identityKey = [userId, version, identityRetry].join('/');
  const currentIdentity = identity?.client === client && identity.key === identityKey ? identity : undefined;
  const hasIdentity = currentIdentity != null;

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

  // Selecting a tab can reuse its page-one read, regardless of whether it has finished.
  const active = useGrantPage(client, userId, version, 'ACTIVE', 0, isActive);
  const scheduled = useGrantPage(client, userId, version, 'SCHEDULED', 0, isActive);
  const ended = useGrantPage(client, userId, version, 'ENDED', 0, isActive);
  const later = useGrantPage(client, userId, version, status, page, isActive && page > 0);
  const { current: currentGrants, retry: retryGrants } = page > 0
    ? later
    : { ACTIVE: active, SCHEDULED: scheduled, ENDED: ended }[status];
  const activeTotal = active.current?.data?.page.totalElements;
  const scheduledTotal = scheduled.current?.data?.page.totalElements;
  const endedTotal = ended.current?.data?.page.totalElements;

  return useMemo(() => {
    if (!userId) return null;
    const tabTotals = { ACTIVE: activeTotal, SCHEDULED: scheduledTotal, ENDED: endedTotal };
    if (currentGrants?.data) tabTotals[status] = currentGrants.data.page.totalElements;
    return {
      data: currentIdentity?.data,
      identityError: currentIdentity?.error,
      grants: currentGrants?.data,
      tabTotals,
      grantsError: currentGrants?.error,
      grantsLoading: !currentGrants,
      page,
      status,
      retryIdentity: () => setIdentityRetry((tick) => tick + 1),
      retryGrants,
    };
  }, [userId, currentIdentity, currentGrants, activeTotal, scheduledTotal, endedTotal, page, status, retryGrants]);
}
