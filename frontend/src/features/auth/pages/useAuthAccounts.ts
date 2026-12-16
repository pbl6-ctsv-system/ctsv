import { useCallback, useEffect, useLayoutEffect, useMemo, useState } from 'react';
import { apiJson } from '../../../shared/api/http';
import { AUTH_ACCOUNTS_PATH } from '../../../shared/authz/adminPaths.mjs';
import type { AuthClient } from '../../../shared/types/api';
import { AUTH_API } from '../api/auth-api';
import { accountResult, authEtag } from './AuthFormSupport';
import { isValidNumericRoleId, type AuthAccountDetail, type AuthAccountSummary, type AuthRoleItem } from './authAdminModel';

interface AccountPage {
  items: AuthAccountSummary[];
  roleOptions?: AuthRoleItem[];
  page: number;
  size: number;
  totalElements: number;
}

type QueryChanges = Record<string, string | number | null | undefined>;
const uuid = /^[\da-f]{8}-(?:[\da-f]{4}-){3}[\da-f]{12}$/i;

export function useAuthAccounts(
  client: AuthClient, isActive: boolean, currentUrl: string, canReadRoles: boolean,
  onNavigate: (url: string, replace?: boolean) => void,
) {
  const params = useMemo(() => new URL(currentUrl, window.location.origin).searchParams, [currentUrl]);
  const change = useCallback((changes: QueryChanges, push = false) => {
    const next = new URLSearchParams(params);
    for (const [key, value] of Object.entries(changes)) {
      if (value == null || value === '') next.delete(key);
      else next.set(key, String(value));
    }
    const path = AUTH_ACCOUNTS_PATH + (next.size ? '?' + next.toString() : '');
    if (params.toString() !== next.toString()) onNavigate(path, !push);
  }, [params, onNavigate]);
  const q = (params.get('q') ?? '').trim().slice(0, 128);
  const requested = params.get('active');
  const active = requested === 'true' || requested === 'false' ? requested : '';
  const requestedRole = params.get('roleId') ?? '';
  const roleId = canReadRoles && isValidNumericRoleId(requestedRole) ? requestedRole : '';
  const page = Number(params.get('page'));
  const pageNum = Number.isInteger(page) && page > 0 && page <= 2147483647 ? page : 0;
  const limit = Number(params.get('size'));
  const size = limit === 50 || limit === 100 ? limit : 20;
  const accountId = params.getAll('accountId').length === 1 && uuid.test(params.get('accountId') ?? '')
    ? params.get('accountId')! : '';
  const [keyword, setKeyword] = useState(q);
  useLayoutEffect(() => { setKeyword(q); }, [q]);
  const typing = keyword.trim() !== q;
  useEffect(() => {
    if (!isActive || !typing) return;
    const timer = window.setTimeout(() => change({ q: keyword.trim(), page: null }), 300);
    return () => window.clearTimeout(timer);
  }, [isActive, typing, keyword, change]);
  function filter(changes: QueryChanges) {
    const next = { q: keyword.trim(), page: null, ...changes };
    setKeyword(String(next.q ?? ''));
    change(next);
  }

  const [version, setVersion] = useState(0);
  const reloadList = useCallback(() => setVersion((n) => n + 1), []);
  const [result, setResult] = useState<{ key: string; data?: AccountPage; error?: unknown }>();
  const query = new URLSearchParams({ page: String(pageNum), size: String(size) });
  if (q) query.set('q', q);
  if (active) query.set('active', active);
  if (roleId) query.set('roleId', roleId);
  const path = AUTH_API + '/tai-khoan?' + query.toString();
  const key = path + '#' + version;
  const current = result?.key === key ? result : undefined;
  const loading = !current || typing;

  useEffect(() => {
    if (!isActive || current || typing) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void apiJson<AccountPage>(client, path, { signal }).then(({ data }) => {
        if (signal.aborted) return;
        if (!Array.isArray(data?.items) || data.page !== pageNum || data.size !== size) {
          throw new Error('Danh sách trả về không khớp với trang đã chọn.');
        }
        setResult({ key, data });
      }).catch((error: unknown) => {
        if (signal.aborted) return;
        const status = (error as { status?: number } | null)?.status;
        setResult((previous) => ({ key, error, data: status === 401 || status === 403 ? undefined : previous?.data }));
      });
    });
    return () => controller.abort();
  }, [client, current, isActive, key, pageNum, path, size, typing]);

  const data = result?.data;
  const totalPages = data ? Math.max(1, Math.ceil(data.totalElements / data.size)) : 1;
  useEffect(() => {
    if (isActive && current?.data && !typing && pageNum >= totalPages) change({ page: totalPages - 1 || null });
  }, [isActive, current, typing, pageNum, totalPages, change]);
  return {
    q, keyword, setKeyword, active, roleId, filter, change, accountId, loading,
    loadError: current?.error, reloadList, items: data?.items ?? [],
    roleOptions: canReadRoles ? data?.roleOptions ?? [] : [],
    pageInfo: { number: data?.page ?? pageNum, size: data?.size ?? size, totalElements: data?.totalElements ?? 0, totalPages },
  };
}

interface AccountRead {
  id: string;
  detail?: AuthAccountDetail;
  etag?: string;
  error?: unknown;
}

export function useAuthAccountDetail(client: AuthClient, id: string, isActive: boolean) {
  const [read, setRead] = useState<AccountRead>();
  const current = read?.id === id ? read : undefined;
  const retry = useCallback(() => setRead(undefined), []);
  const accept = useCallback((detail: AuthAccountDetail, etag: string) => {
    setRead({ id: detail.accountId, detail, etag: authEtag(etag) });
  }, []);
  useEffect(() => {
    if (!id) {
      setRead(undefined);
      return;
    }
    if (!isActive || current) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void apiJson<Record<string, unknown>>(client, AUTH_API + '/tai-khoan/' + encodeURIComponent(id), { signal })
        .then(({ data, etag }) => {
          if (!signal.aborted) accept(accountResult(data, id), authEtag(etag));
        }).catch((error: unknown) => {
          if (!signal.aborted) setRead({ id, error });
        });
    });
    return () => controller.abort();
  }, [client, id, isActive, current, accept]);
  return { detail: current?.detail, etag: current?.etag ?? '', error: current?.error,
    loading: !!id && !current, retry, accept };
}
