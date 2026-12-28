import type { AuthClient } from '../../../shared/types/api';
import type {
  Faculty,
  SchoolClass,
  Lecturer,
  Page,
  VersionPage,
  Draft,
  CreateRequest,
  SaveRequest,
} from '../types/assignments';
const base = '/api/shcn/khoa';
export function assignmentsApi(client: AuthClient) {
  const get = async <T>(
    path: string,
    params: Record<string, string | number | undefined> = {},
    signal?: AbortSignal
  ): Promise<T> => {
    const q = new URLSearchParams();
    Object.entries(params).forEach(([k, v]) => {
      if (v !== undefined && v !== '') q.set(k, String(v));
    });
    return (await client.request(base + path + (q.size ? '?' + q : ''), { signal })).json();
  };
  const send = async <T>(method: string, path: string, body: unknown): Promise<T> => {
    const text = JSON.stringify(body);
    if (new TextEncoder().encode(text).length > 1048576)
      throw new Error('Nội dung vượt giới hạn 1 MiB. Hãy giảm ghi chú.');
    return (
      await client.request(base + path, {
        method,
        headers: { 'Content-Type': 'application/json' },
        body: text,
      })
    ).json();
  };
  return {
    scope: (signal?: AbortSignal) => get<{ khoa: Faculty[] }>('/pham-vi', {}, signal),
    years: (signal?: AbortSignal) => get<{ items: string[] }>('/nam-hoc', {}, signal),
    versions: (maKhoa: string, namHoc?: string, page = 0, phienBan?: number, signal?: AbortSignal) =>
      get<VersionPage>('/phan-cong', { maKhoa, namHoc, page, phienBan }, signal),
    detail: (id: string, signal?: AbortSignal) =>
      get<Draft>('/phan-cong/' + encodeURIComponent(id), {}, signal),
    classes: (maKhoa: string, q: string, page: number, signal?: AbortSignal, size = 25, namHoc?: string) =>
      get<Page<SchoolClass>>('/lop', { maKhoa, namHoc, q, page, size }, signal),
    lecturers: (maKhoa: string, q: string, page: number, signal?: AbortSignal) =>
      get<Page<Lecturer>>('/giang-vien', { maKhoa, q, page }, signal),
    remove: async (id: string, expectedVersion: string): Promise<void> => {
      await client.request(base + '/phan-cong/' + encodeURIComponent(id), {
        method: 'DELETE',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify({ expectedVersion }),
      });
    },
    create: (body: CreateRequest) => send<Draft>('POST', '/phan-cong', body),
    save: (id: string, body: SaveRequest) => send<Draft>('PUT', '/phan-cong/' + encodeURIComponent(id), body),
    submitSpecialist: (id: string, expectedVersion: string) =>
      send<Draft>('POST', '/phan-cong/' + encodeURIComponent(id) + '/gui-chuyen-vien', { expectedVersion }),
  };
}

export type AssignmentsApi = ReturnType<typeof assignmentsApi>;
