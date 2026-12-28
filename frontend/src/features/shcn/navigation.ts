import { useCallback, useEffect, useRef, useState } from 'react';
import type { AuthClient } from '../../shared/types/api';
import type { AuthSelfFunction } from '../../shared/authz/authzTypes';
import { probeRoundAccess } from './api/rounds';
import { probeFacultyScope } from './api/faculty-access.mjs';
import { probeConsolidatedAccess } from './api/consolidated-assignments';
import { mySchedulesApi } from './api/my-schedules';
import { probeClassMinutesAccess } from './api/class-minutes';
import { probeFacultyReportAccess } from './api/faculty-reports';
import { probeRecommendationsAccess } from './api/recommendations';
import { loadShcnNavigation, shouldLoadShcnNavigation } from './model/navigation.mjs';

/** Public, small navigation entry while SHCN still uses its existing business authorization APIs. */
export interface ShcnNavigationItem {
  readonly id: string;
  readonly label: string;
  readonly path: string;
}
interface NavigationState {
  key: string;
  items: readonly ShcnNavigationItem[];
  error: boolean;
}

export function useShcnNavigation(
  client: AuthClient,
  accountId: string,
  functions: readonly AuthSelfFunction[],
  available: boolean,
  revision: string,
  studentId: string | null,
  canonicalAccess = false
) {
  const enabled = available && shouldLoadShcnNavigation(functions, studentId, canonicalAccess);
  const [state, setState] = useState<NavigationState>({ key: '', items: [], error: false });
  const [attempt, setAttempt] = useState(0);
  const lastFocus = useRef(0);
  const refresh = useCallback(() => setAttempt(value => value + 1), []);
  const signature = functions
    .filter(f => f.active && f.code.startsWith('shcn.'))
    .map(f => f.code)
    .sort()
    .join('|');
  const key = JSON.stringify([accountId, signature, studentId, enabled, revision, attempt]);
  useEffect(() => {
    if (!enabled) return;
    const abort = new AbortController();
    let cancelled = false;
    const signal = AbortSignal.any([abort.signal, AbortSignal.timeout(20000)]);
    void loadShcnNavigation(
      functions,
      {
        rounds: () => probeRoundAccess(client, [...functions], signal),
        faculty: () => probeFacultyScope(client, [...functions], signal),
        consolidated: () => probeConsolidatedAccess(client, signal),
        mySchedules: () => mySchedulesApi(client).permissions(signal),
        classMinutes: () => probeClassMinutesAccess(client, signal),
        facultyReports: () => probeFacultyReportAccess(client, signal),
        recommendations: () => probeRecommendationsAccess(client, signal),
      },
      signal
    ).then(
      result => {
        if (!cancelled && !abort.signal.aborted) setState({ key, items: result.items, error: result.error });
      },
      () => {
        if (!cancelled && !abort.signal.aborted) setState({ key, items: [], error: true });
      }
    );
    return () => {
      cancelled = true;
      abort.abort();
    };
  }, [client, functions, enabled, key]);
  useEffect(() => {
    if (!enabled) return;
    lastFocus.current = Date.now();
    const focused = () => {
      if (document.visibilityState === 'hidden' || Date.now() - lastFocus.current < 30000) return;
      lastFocus.current = Date.now();
      refresh();
    };
    window.addEventListener('focus', focused);
    document.addEventListener('visibilitychange', focused);
    return () => {
      window.removeEventListener('focus', focused);
      document.removeEventListener('visibilitychange', focused);
    };
  }, [enabled, refresh]);
  const current = enabled && state.key === key;
  return {
    items: current ? state.items : [],
    error: current && state.error,
    loading: enabled && !current,
    refresh,
  };
}
