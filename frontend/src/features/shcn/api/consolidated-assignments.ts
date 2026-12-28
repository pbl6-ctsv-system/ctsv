import type { ShcnRouteData } from '../initialAccess';
import type { AuthClient } from '../../../shared/types/api';
import type { Page } from '../types/assignments';
import type { Semester } from '../types/rounds';
import type {
  ConsolidatedClass,
  ConsolidatedCoverage,
  ConsolidatedCreate,
  ConsolidatedDetail,
  ConsolidatedFilters,
  ConsolidatedPage,
  ConsolidatedSave,
} from '../types/consolidated-assignments';
import type { BghSigningDossier, BghSignBody, BghReconcileBody } from '../types/bgh-signing';
const base = '/api/shcn/phan-cong-tong-hop';
export function consolidatedAssignmentsApi(client: AuthClient) {
  async function get<T>(
    path: string,
    params: Record<string, string | number | undefined> = {},
    signal?: AbortSignal
  ): Promise<T> {
    const query = new URLSearchParams();
    Object.entries(params).forEach(([key, value]) => {
      if (value !== undefined && value !== '') query.set(key, String(value));
    });
    return (await client.request(path + (query.size ? '?' + query : ''), { signal })).json();
  }
  async function send(method: string, path: string, body: unknown) {
    const text = JSON.stringify(body);
    if (new TextEncoder().encode(text).length > 1048576)
      throw new Error('Nội dung vượt giới hạn 1 MiB. Hãy giảm ghi chú.');
    return client.request(base + path, {
      method,
      headers: { 'Content-Type': 'application/json' },
      body: text,
    });
  }
  async function write<T>(method: string, path: string, body: unknown): Promise<T> {
    return (await send(method, path, body)).json();
  }
  async function acceptSigning(
    path: string,
    body: BghSignBody | BghReconcileBody
  ): Promise<BghSigningDossier> {
    const response = await send('POST', path, body);
    if (response.status !== 202) throw new Error('Chưa xác nhận được kết quả tiếp nhận yêu cầu ký số.');
    return response.json();
  }
  return {
    years: (signal?: AbortSignal) => get<{ items: string[] }>(base + '/nam-hoc', {}, signal),
    list: (filters: ConsolidatedFilters = {}, signal?: AbortSignal) =>
      get<ConsolidatedPage>(base, { ...filters, page: filters.page ?? 0, size: filters.size ?? 25 }, signal),
    coverage: (namHoc: string, signal?: AbortSignal, maHocKy?: string | null) =>
      get<ConsolidatedCoverage>(base + '/tinh-hinh-khoa', { namHoc, maHocKy: maHocKy || undefined }, signal),
    detail: (id: string, signal?: AbortSignal) =>
      get<ConsolidatedDetail>(base + '/' + encodeURIComponent(id), {}, signal),
    signingDossier: (id: string, signal?: AbortSignal) =>
      get<BghSigningDossier>(base + '/' + encodeURIComponent(id) + '/ho-so-ky', {}, signal),
    signPdf: (id: string, body: BghSignBody) => acceptSigning('/' + encodeURIComponent(id) + '/ky-so', body),
    reconcileSigning: (id: string, body: BghReconcileBody) =>
      acceptSigning('/' + encodeURIComponent(id) + '/ky-so/doi-soat', body),
    classes: (
      id: string,
      filters: { maKhoa?: string; q?: string; page?: number; size?: number } = {},
      signal?: AbortSignal
    ) =>
      get<Page<ConsolidatedClass>>(
        base + '/' + encodeURIComponent(id) + '/chi-tiet-lop',
        { ...filters, page: filters.page ?? 0, size: filters.size ?? 25 },
        signal
      ),
    // Owner authorized reuse of the existing SHCN lookup; no new backend route or permission is invented.
    semesters: (q = '', page = 0, signal?: AbortSignal) =>
      get<Page<Semester>>('/api/shcn/tra-cuu/hoc-ky', { q, page, size: 100, sort: 'id:desc' }, signal),
    create: (body: ConsolidatedCreate) => write<ConsolidatedDetail>('POST', '', body),
    save: (id: string, body: ConsolidatedSave) =>
      write<ConsolidatedDetail>('PUT', '/' + encodeURIComponent(id), body),
    sync: (id: string, expectedVersion: string) =>
      write<ConsolidatedDetail>('POST', '/' + encodeURIComponent(id) + '/dong-bo-khoa', { expectedVersion }),
    preview: (id: string, expectedVersion: string) =>
      write<ConsolidatedDetail>('POST', '/' + encodeURIComponent(id) + '/xem-truoc-pdf', { expectedVersion }),
    submit: (id: string, expectedVersion: string) =>
      write<ConsolidatedDetail>('POST', '/' + encodeURIComponent(id) + '/trinh-pho-phong', {
        expectedVersion,
      }),
    confirm: (id: string, expectedVersion: string, ghiChu: string | null = null) =>
      write<ConsolidatedDetail>('POST', '/' + encodeURIComponent(id) + '/xac-nhan', {
        expectedVersion,
        ghiChu,
      }),
    returnToSpecialist: (id: string, expectedVersion: string, lyDoTraLai: string) =>
      write<ConsolidatedDetail>('POST', '/' + encodeURIComponent(id) + '/tra-lai', {
        expectedVersion,
        lyDoTraLai,
      }),
    remove: async (id: string, expectedVersion: string): Promise<void> => {
      await send('DELETE', '/' + encodeURIComponent(id), { expectedVersion });
    },
  };
}

export type ConsolidatedAssignmentsApi = ReturnType<typeof consolidatedAssignmentsApi>;
export async function probeConsolidatedAccess(client: AuthClient, signal: AbortSignal, initial?: ShcnRouteData) {
  try {
    const page = await consolidatedAssignmentsApi(client).list({ page: 0, size: 1 }, signal);
    const valid = Array.isArray(page.items) && page.capabilities?.canRead === true;
    if (valid && initial) initial.consolidated = { capabilities: page.capabilities };
    return { read: valid, error: !valid, sessionEnded: false };
  } catch (error) {
    const e = error as { status?: number };
    return { read: false, error: e.status !== 403, sessionEnded: e.status === 401 };
  }
}
