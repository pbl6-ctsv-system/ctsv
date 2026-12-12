import { createContext, useContext, useEffect, useState } from 'react';
import type { Overview, Group } from './syncAdminTypes';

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
