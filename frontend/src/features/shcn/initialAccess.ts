import { createContext, useContext } from 'react';
import type { AuthClient } from '../../shared/types/api';
import type { Faculty } from './types/assignments';
import type { ConsolidatedCapabilities } from './types/consolidated-assignments';
import type { MySchedulePermissions } from './types/my-schedules';
import type { ProcessingUnit } from './types/recommendations';

export interface ShcnRouteData {
  faculty?: { khoa: Faculty[] };
  consolidated?: { capabilities: ConsolidatedCapabilities };
  schedules?: MySchedulePermissions;
  reports?: MySchedulePermissions;
  units?: () => Promise<{ items: ProcessingUnit[] }>;
}

// One route check hands data to its own mount only. Retries and later effects read live.
export function createShcnInitialAccess(client: AuthClient, signal: AbortSignal) {
  const account = client.accountId();
  const generation = client.sessionGeneration();
  const data: ShcnRouteData = {};
  let pending: ShcnRouteData | undefined = data;
  return {
    data,
    take() {
      if (signal.aborted || !account || account !== client.accountId() || generation !== client.sessionGeneration())
        return undefined;
      // StrictMode replays the mount effect synchronously, before the first await resumes.
      queueMicrotask(() => { pending = undefined; });
      return pending;
    },
  };
}

export const ShcnInitialAccess = createContext<() => ShcnRouteData | undefined>(() => undefined);
export function useShcnInitialAccess() {
  return useContext(ShcnInitialAccess);
}
