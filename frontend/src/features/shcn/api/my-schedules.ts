import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type { MySchedulePermissions, MySchedulePage, MyScheduleFilters } from '../types/my-schedules';
export function mySchedulesApi(client: AuthClient) {
  async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
    const requestSignal = readSignal(signal);
    const r = await client.request(path, { signal: requestSignal });
    return r.json();
  }
  return {
    permissions: (signal?: AbortSignal) => get<MySchedulePermissions>('/api/shcn/lich-cua-toi/quyen', signal),
    list: (filters: MyScheduleFilters = {}, page = 0, signal?: AbortSignal) => {
      const q = new URLSearchParams({ page: String(page), size: '25' });
      for (const key of ['dotId', 'maHocKy', 'cheDo'] as const) {
        if (filters[key]) q.set(key, filters[key]);
      }
      return get<MySchedulePage>('/api/shcn/lich-cua-toi?' + q, signal);
    },
  };
}
