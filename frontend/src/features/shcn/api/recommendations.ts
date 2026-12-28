import type { ShcnRouteData } from '../initialAccess';
import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type {
  ProcessingUnit,
  Recommendation,
  RecommendationAccess,
  RecommendationFilters,
  RecommendationPage,
  RecommendationRound,
  ReceiptProgress,
} from '../types/recommendations';
import { exportQuery } from '../model/recommendations.mjs';

const WRITE_TIMEOUT_MS = 70_000;
const MAX_BODY_BYTES = 1_048_576;

export function recommendationsApi(client: AuthClient) {
  const round = (id: string) => `/api/shcn/dot-sinh-hoat/${encodeURIComponent(id)}`,
    base = (id: string) => round(id) + '/kien-nghi';
  async function get<T>(url: string, signal?: AbortSignal): Promise<T> {
    return (await client.request(url, { signal: readSignal(signal) })).json();
  }
  async function write<T>(url: string, body: unknown, method = 'POST'): Promise<T> {
    const text = JSON.stringify(body);
    if (new TextEncoder().encode(text).length > MAX_BODY_BYTES)
      throw Object.assign(new Error('Nội dung vượt giới hạn.'), { status: 413 });
    return (
      await client.request(url, {
        method,
        headers: { 'Content-Type': 'application/json', 'X-CSRF-Protection': '1' },
        body: text,
        signal: AbortSignal.timeout(WRITE_TIMEOUT_MS),
      })
    ).json();
  }
  return {
    access: async (signal?: AbortSignal, units?: ShcnRouteData['units']): Promise<RecommendationAccess & { units: ProcessingUnit[] }> => {
      // The unit lookup, edits and export all require the same live SHCN management permission.
      const catalog = units ? await units() : await get<{ items: ProcessingUnit[] }>('/api/shcn/tra-cuu/don-vi-xu-ly', signal);
      return { read: true, canManage: true, canExport: true, units: catalog.items };
    },
    rounds: async (signal?: AbortSignal): Promise<RecommendationRound[]> => {
      const result = await get<{ items: RecommendationRound[] }>(
        '/api/shcn/tra-cuu/dot-da-phat-hanh',
        signal
      );
      return result.items;
    },
    progress: (dot: string, signal?: AbortSignal) =>
      get<ReceiptProgress>(round(dot) + '/tiep-nhan-bao-cao-khoa', signal),
    list: (dot: string, filters: RecommendationFilters, page = 0, signal?: AbortSignal) => {
      const query = new URLSearchParams({ page: String(page), size: '25' });
      for (const key of ['trangThaiPhanLoai', 'maKhoa', 'maDonVi', 'loaiBanGhi', 'q'] as const)
        if (filters[key]) query.set(key, filters[key]);
      return get<RecommendationPage>(base(dot) + '?' + query, signal);
    },
    assign: (dot: string, ids: string[], units: string[]) =>
      write<{ items: Recommendation[] }>(
        base(dot) + '/gan-don-vi',
        { kienNghiIds: ids, dsMaDonVi: units },
        'PUT'
      ),
    merge: (dot: string, ids: string[], text: string, units: string[]) =>
      write<Recommendation>(base(dot) + '/gop', {
        kienNghiGocIds: ids,
        noiDungTongHop: text,
        dsMaDonVi: units,
      }),
    edit: (dot: string, id: string, text: string) =>
      write<Recommendation>(base(dot) + '/' + encodeURIComponent(id), { noiDungTongHop: text }, 'PATCH'),
    unmerge: (dot: string, id: string) =>
      write<{ items: Recommendation[] }>(base(dot) + '/' + encodeURIComponent(id) + '/tach-gop', {}),
    export: async (dot: string, filters: RecommendationFilters, signal?: AbortSignal) => {
      const response = await client.request(base(dot) + '/xuat-excel' + exportQuery(filters), {
        signal: readSignal(signal),
      });
      if (
        !response.headers
          .get('Content-Type')
          ?.includes('application/vnd.openxmlformats-officedocument.spreadsheetml.sheet')
      )
        throw new Error('Invalid workbook response');
      return response.blob();
    },
  };
}
export type RecommendationsApi = ReturnType<typeof recommendationsApi>;
export async function probeRecommendationsAccess(client: AuthClient, signal?: AbortSignal, initial?: ShcnRouteData) {
  try {
    const response = await client.request('/api/shcn/tra-cuu/don-vi-xu-ly', { signal });
    if (initial) {
      let catalog: Promise<{ items: ProcessingUnit[] }> | undefined;
      initial.units = () => catalog ??= response.json();
    }
    return { read: true, error: false, sessionEnded: false };
  } catch (error) {
    const status = (error as { status?: number }).status;
    return { read: false, error: status !== 401 && status !== 403, sessionEnded: status === 401 };
  }
}
