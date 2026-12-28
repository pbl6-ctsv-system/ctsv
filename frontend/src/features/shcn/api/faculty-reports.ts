import type { ShcnRouteData } from '../initialAccess';
import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type { AuthzBootstrapSnapshot } from '../../../shared/authz/authzTypes';
import { mySchedulesApi } from './my-schedules';
import type {
  FacultyProgress,
  ReportAccess,
  ReportContext,
  ReportContent,
  ReportDetail,
  ReportDossier,
  ReportOriginals,
  ReportSignBody,
} from '../types/faculty-reports';

const WRITE_TIMEOUT_MS = 70_000;
const MAX_BODY_BYTES = 1_048_576;

export function facultyReportsApi(client: AuthClient) {
  const base = '/api/shcn/bao-cao-khoa',
    round = (id: string) => `/api/shcn/dot-sinh-hoat/${encodeURIComponent(id)}/bao-cao-khoa`;
  async function get<T>(path: string, signal?: AbortSignal): Promise<T> {
    const requestSignal = readSignal(signal);
    return (
      await client.request(path, { signal: requestSignal })
    ).json();
  }
  async function write<T>(path: string, body: unknown, method = 'POST'): Promise<T> {
    const text = JSON.stringify(body);
    if (new TextEncoder().encode(text).length > MAX_BODY_BYTES)
      throw Object.assign(new Error('Nội dung vượt giới hạn 1 MiB. Rút gọn báo cáo trước khi lưu.'), {
        status: 400,
      });
    return (
      await client.request(path, {
        method,
        headers: { 'Content-Type': 'application/json', 'X-CSRF-Protection': '1' },
        body: text,
        signal: AbortSignal.timeout(WRITE_TIMEOUT_MS),
      })
    ).json();
  }
  const progress = (dotId: string, faculty: string, signal?: AbortSignal) =>
    get<FacultyProgress>(`${round(dotId)}/tien-do?${new URLSearchParams({ maKhoa: faculty })}`, signal);
  const detail = (dotId: string, faculty: string, signal?: AbortSignal) =>
    get<ReportDetail>(`${round(dotId)}?${new URLSearchParams({ maKhoa: faculty })}`, signal);
  return {
    access: async (signal?: AbortSignal, initial?: ShcnRouteData['reports']): Promise<ReportAccess> => {
      const [scope, bootstrap] = await Promise.all([
        initial ?? mySchedulesApi(client).permissions(signal),
        get<AuthzBootstrapSnapshot>('/api/ctsv/nen-tang/toi/quyen-han', signal),
      ]);
      const area = bootstrap.contextualAreas?.SHCN?.DON_VI;
      // KHOA permissions are shared by faculty duties; the workspace still verifies its specific report scope.
      const manage =
        scope.baoCaoKhoa === true &&
        scope.vaiTroDongSanSang !== false &&
        !bootstrap.degradedModules?.includes('SHCN') &&
        area?.mode === 'ACTIVE' &&
        area.navPermissions?.includes('shcn.baoCaoKhoa.manage') === true;
      return {
        read: scope.baoCaoKhoa === true,
        canPrepare: manage,
        canSignThuKy: manage,
        canSignTruongKhoa: scope.kyBaoCaoKhoa === true,
      };
    },
    contexts: async (signal?: AbortSignal): Promise<ReportContext[]> => {
      const data = await get<{ items: ReportContext[] }>(`${base}/ngu-canh`, signal),
        seen = new Set<string>();
      if (!Array.isArray(data.items)) throw new Error('Chưa đọc được danh sách đợt báo cáo Khoa.');
      for (const row of data.items) {
        const key = JSON.stringify([row.dotId, row.maKhoa]);
        if (!/^[1-9][0-9]*$/.test(row.dotId) || !row.tenDot || !row.maKhoa || !row.tenKhoa || seen.has(key))
          throw new Error('Danh sách đợt báo cáo chưa hợp lệ. Tải lại danh sách.');
        seen.add(key);
      }
      return [...data.items].sort((a, b) =>
        BigInt(a.dotId) > BigInt(b.dotId)
          ? -1
          : BigInt(a.dotId) < BigInt(b.dotId)
            ? 1
            : a.maKhoa.localeCompare(b.maKhoa, 'vi')
      );
    },
    findContext: async (id: string, contexts: ReportContext[], signal?: AbortSignal) => {
      await get<ReportDossier>(`${base}/${encodeURIComponent(id)}/ho-so-ky`, signal);
      for (const context of contexts)
        try {
          if ((await detail(context.dotId, context.maKhoa, signal)).id === id) return context;
        } catch (error) {
          if ((error as { status?: number }).status !== 404) throw error;
        }
      throw Object.assign(new Error('Không tìm thấy báo cáo trong phạm vi được xem.'), {
        status: 404,
        code: 'NOT_FOUND',
      });
    },
    progress,
    detail,
    create: (dotId: string, maKhoa: string) => write<ReportDetail>(round(dotId), { maKhoa }),
    save: (id: string, version: string, mucIiNoiDung: ReportContent) =>
      write<ReportDetail>(`${base}/${encodeURIComponent(id)}`, { version, mucIiNoiDung }, 'PUT'),
    originals: (id: string, signal?: AbortSignal) =>
      get<ReportOriginals>(`${base}/${encodeURIComponent(id)}/kien-nghi-goc`, signal),
    dossier: (id: string, signal?: AbortSignal) =>
      get<ReportDossier>(`${base}/${encodeURIComponent(id)}/ho-so-ky`, signal),
    preview: (id: string, version: string) =>
      write<ReportDossier>(`${base}/${encodeURIComponent(id)}/xem-truoc-pdf`, { version }),
    sign: (id: string, step: number, body: ReportSignBody) =>
      write<ReportDossier>(
        `${base}/${encodeURIComponent(id)}/${step === 1 ? 'thu-ky-ky' : 'truong-khoa-ky'}`,
        body
      ),
    reconcile: (id: string, version: string) =>
      write<ReportDossier>(`${base}/${encodeURIComponent(id)}/doi-soat-ky`, { version }),
  };
}

export type FacultyReportsApi = ReturnType<typeof facultyReportsApi>;
export async function probeFacultyReportAccess(client: AuthClient, signal?: AbortSignal, initial?: ShcnRouteData) {
  try {
    const result = await mySchedulesApi(client).permissions(signal);
    if (initial && result.baoCaoKhoa === true) initial.reports = result;
    return {
      read: result.baoCaoKhoa === true,
      error: result.vaiTroDongSanSang === false && result.baoCaoKhoa !== true,
      sessionEnded: false,
    };
  } catch (error) {
    const status = (error as { status?: number }).status;
    return { read: false, error: status !== 401 && status !== 403, sessionEnded: status === 401 };
  }
}
