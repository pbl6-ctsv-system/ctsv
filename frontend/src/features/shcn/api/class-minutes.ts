import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type {
  MinutesDetail,
  MinutesDraft,
  MinutesDossier,
  MinutesFilters,
  MinutesPage,
  MinutesSignBody,
} from '../types/class-minutes';

export function classMinutesApi(client: AuthClient) {
  const base = '/api/shcn/bien-ban-lop';
  async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
    const requestSignal = readSignal(signal);
    return (
      await client.request(path, { signal: requestSignal })
    ).json();
  }
  async function write<T>(path: string, body: unknown, method = 'POST'): Promise<T> {
    return (
      await client.request(path, {
        method,
        headers: { 'Content-Type': 'application/json', 'X-CSRF-Protection': '1' },
        body: JSON.stringify(body),
      })
    ).json();
  }
  return {
    list: (filters: MinutesFilters = {}, page = 0, signal?: AbortSignal, size = 25) => {
      const query = new URLSearchParams({ page: String(page), size: String(size) });
      for (const key of ['dotId', 'trangThai', 'cheDo'] as const)
        if (filters[key]) query.set(key, filters[key]);
      return get<MinutesPage>(base + '?' + query, signal);
    },
    detail: (lichHopId: string, signal?: AbortSignal) =>
      get<MinutesDetail>(base + '/theo-lich/' + encodeURIComponent(lichHopId), signal),
    save: (lichHopId: string, body: MinutesDraft) =>
      write<MinutesDetail>(base + '/theo-lich/' + encodeURIComponent(lichHopId), body, 'PUT'),
    dossier: (id: string, signal?: AbortSignal) =>
      get<MinutesDossier>(`${base}/${encodeURIComponent(id)}/ho-so-ky`, signal),
    preview: (id: string, version: string) =>
      write<MinutesDossier>(`${base}/${encodeURIComponent(id)}/xem-truoc-pdf`, { version }),
    sign: (id: string, step: number, body: MinutesSignBody) =>
      write<MinutesDossier>(
        `${base}/${encodeURIComponent(id)}/${step === 1 ? 'lop-truong-ky' : 'gvcn-ky'}`,
        body
      ),
    reconcile: (id: string, version: string) =>
      write<MinutesDossier>(`${base}/${encodeURIComponent(id)}/doi-soat-ky`, { version }),
  };
}

export type ClassMinutesApi = ReturnType<typeof classMinutesApi>;
export async function probeClassMinutesAccess(client: AuthClient, signal?: AbortSignal) {
  try {
    await classMinutesApi(client).list({}, 0, signal, 1);
    return { read: true, error: false, sessionEnded: false };
  } catch (error) {
    const status = (error as { status?: number }).status;
    return { read: false, error: status !== 401 && status !== 403, sessionEnded: status === 401 };
  }
}
