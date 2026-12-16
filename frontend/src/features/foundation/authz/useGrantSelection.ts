import { useCallback, useEffect, useMemo, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { getGrant, getUserEffectivePermissions, type EntityWithEtag } from './authzAdminApi';
import type { GrantDetailResponse, GrantSummaryResponse, IdentitySummaryResponse } from './authzAdminTypes';

interface Read<T> {
  client: AuthClient;
  key: string;
  data?: T;
  error?: unknown;
}

export function useGrantSelection(
  client: AuthClient, grantId: string, version: number, enabled: boolean, expectedUserId: string,
) {
  const [preview, setPreview] = useState<GrantSummaryResponse>();
  const [result, setResult] = useState<Read<EntityWithEtag<GrantDetailResponse>>>();
  const [tick, setTick] = useState(0);
  const key = [grantId, expectedUserId, tick, version].join('/');
  const current = result?.client === client && result.key === key ? result : undefined;
  const retry = useCallback(() => setTick((n) => n + 1), []);
  useEffect(() => {
    if (!grantId) {
      setPreview(undefined);
      setResult(undefined);
      return;
    }
    if (!enabled || current) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void getGrant(client, grantId, signal).then((response) => {
        if (signal.aborted) return;
        if (response.data.grantId !== grantId) {
          throw new Error('Lượt cấp trả về không khớp với lượt đã chọn.');
        }
        if (expectedUserId && response.data.userId !== expectedUserId) {
          throw new Error('Lượt cấp không thuộc người dùng đã chọn.');
        }
        setResult({ client, key, data: response });
      }).catch((error: unknown) => {
        if (!signal.aborted) setResult({ client, key, error });
      });
    });
    return () => controller.abort();
  }, [client, enabled, grantId, expectedUserId, key, current]);
  const detail = current?.data;
  const grant = useMemo<GrantSummaryResponse | null>(() => {
    if (!grantId) return null;
    if (detail) {
      const data = detail.data;
      return { ...data, grantStatus: data.effectiveBreakdown.grantStatus,
        deniedCount: data.effectiveBreakdown.deniedPermissions.length };
    }
    return preview?.grantId === grantId && (!expectedUserId || preview.userId === expectedUserId)
      ? preview : null;
  }, [grantId, expectedUserId, detail, preview]);
  return { grant, setPreview, detail, error: current?.error, loading: !!grantId && !current, retry };
}

export function useGrantTarget(client: AuthClient, id: string, enabled: boolean, version: number) {
  const [tick, setTick] = useState(0);
  const [result, setResult] = useState<Read<IdentitySummaryResponse>>();
  const key = [id, tick, version].join('/');
  const current = result?.client === client && result.key === key ? result : undefined;
  useEffect(() => {
    if (!enabled || !id || current) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void getUserEffectivePermissions(client, id, signal).then((user) => {
        if (signal.aborted) return;
        if (user.userId !== id) throw new Error('Thông tin trả về không khớp người dùng đã chọn.');
        setResult({ client, key, data: user });
      }).catch((error: unknown) => {
        if (!signal.aborted) setResult({ client, key, error });
      });
    });
    return () => controller.abort();
  }, [client, current, enabled, id, key]);
  function select(user: IdentitySummaryResponse | null) {
    if (user) setResult({ client, key: [user.userId, tick, version].join('/'), data: user });
  }
  return { user: current?.data ?? null, select, error: current?.error, retry: () => setTick((n) => n + 1) };
}
