import { useCallback, useLayoutEffect, useMemo, useRef } from 'react';
import { ROLES_PATH } from '../../../shared/authz/adminPaths.mjs';
import { parseAuthzAdminUrl, type GrantView } from './authzAdminModel';
import type { AuthzAdminTabId } from './authzAdminTypes';

export type QueryChanges = Record<string, string | number | null | undefined>;
export interface AdminLocation {
  params: URLSearchParams;
  update: (changes: QueryChanges, push?: boolean) => void;
}

type Slot = AuthzAdminTabId | 'people';
function amend(params: URLSearchParams, changes: QueryChanges) {
  for (const [name, value] of Object.entries(changes)) {
    if (value == null || value === '') params.delete(name);
    else params.set(name, String(value));
  }
}

export function pageNumber(value: string | null) {
  const number = Number(value);
  return Number.isSafeInteger(number) && number > 0 && number <= 21474836 ? number : 0;
}

export function pageSize(value: string | null) {
  return value === '50' || value === '100' ? Number(value) : 20;
}

/** Each mounted tab keeps its last query. Only the visible view owns the address bar. */
export function useAdminLocations(url: string, navigate: (href: string, replace?: boolean) => void) {
  const parsed = useMemo(() => parseAuthzAdminUrl(url), [url]);
  const { tab, view, targetUserId, returnTo } = parsed;
  const activeSlot: Slot = tab === 'grants' && view !== 'grants' ? 'people' : tab;
  const remembered = useRef<Partial<Record<Slot, AdminLocation>>>({});
  const params = useMemo(() => new URL(url, window.location.origin).searchParams, [url]);
  const write = useCallback((next: URLSearchParams, push: boolean) => {
    navigate(ROLES_PATH + '?' + next.toString(), !push);
  }, [navigate]);
  const current = useMemo<AdminLocation>(() => ({
    params,
    update(changes, push = false) {
      const next = new URLSearchParams(params);
      amend(next, changes);
      if (next.toString() !== params.toString()) write(next, push);
    },
  }), [params, write]);
  useLayoutEffect(() => {
    remembered.current[activeSlot] = current;
  }, [activeSlot, current]);

  const openTab = useCallback((nextTab: AuthzAdminTabId, nextView?: GrantView, changes?: QueryChanges) => {
    const grantView = nextView ?? view ?? 'people';
    const slot = nextTab === 'grants' ? grantView : nextTab;
    const next = new URLSearchParams(remembered.current[slot]?.params);
    if (slot === 'grants' && !next.has('status')) next.set('status', 'ACTIVE');
    amend(next, { tab: nextTab, view: grantView === 'grants' ? 'grants' : null, userId: targetUserId, returnTo });
    if (changes) amend(next, changes);
    write(next, true);
  }, [targetUserId, returnTo, view, write]);
  return {
    parsed,
    activeSlot,
    openTab,
    locations: { ...remembered.current, [activeSlot]: current } as Partial<Record<Slot, AdminLocation>>,
  };
}
