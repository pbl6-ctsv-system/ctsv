import { useCallback, useEffect, useLayoutEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../../shared/types/api';
import { directory } from './userAdminApi';
import { directoryUrl, type Directory, type Query, type Tab } from './userAdminModel';

interface Result {
  client: AuthClient;
  session: number;
  key: string;
  data?: Directory;
  error?: unknown;
}

/** Retain one query and one result per directory, never the credentials or dialog drafts. */
export function useUserDirectory(client: AuthClient, query: Query, paused: boolean, typing: boolean) {
  const { tab } = query;
  const [version, setVersion] = useState(0);
  const [results, setResults] = useState<Partial<Record<Tab, Result>>>({});
  const session = client.sessionGeneration();
  const key = directoryUrl(query) + '#' + version;
  const result = results[tab];
  const previous = result?.client === client && result.session === session ? result : undefined;
  const current = previous?.key === key ? previous : undefined;
  const seen = useRef<Partial<Record<Tab, Query>>>({});
  const lastProfile = useRef<'student' | 'staff'>('student');
  const reload = useCallback(() => setVersion((value) => value + 1), []);
  const save = useCallback((data: Directory) => {
    setResults((pages) => ({ ...pages, [tab]: { client, session, key, data } }));
  }, [client, key, session, tab]);
  useLayoutEffect(() => {
    if (paused) {
      return;
    }
    seen.current[tab] = query;
    if (tab !== 'accounts') lastProfile.current = tab;
  }, [tab, query, paused]);

  useEffect(() => {
    if (paused || typing || current) return;
    const controller = new AbortController();
    const { signal } = controller;
    queueMicrotask(() => {
      if (signal.aborted) return;
      void directory(client, query, signal).then((data) => {
        if (!signal.aborted) save(data);
      }).catch((error: unknown) => {
        if (signal.aborted) return;
        const status = (error as { status?: number } | null)?.status;
        setResults((pages) => {
          const last = pages[tab];
          const retain = status !== 401 && status !== 403;
          const data = retain && last?.client === client && last.session === session ? last.data : undefined;
          return { ...(retain ? pages : {}), [tab]: { client, session, key, error, data } };
        });
      });
    });
    return () => controller.abort();
  }, [client, current, key, query, save, session, paused, tab, typing]);

  function remembered(requested: Tab | 'provision'): Query {
    const next = requested === 'provision' ? lastProfile.current : requested;
    return seen.current[next] ?? { tab: next, filters: {}, page: 0, size: query.size };
  }
  return {
    data: previous?.data,
    error: current?.error,
    busy: typing || !current,
    remembered, reload, save,
  };
}
