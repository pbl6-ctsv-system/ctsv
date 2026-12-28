import { readSignal } from './read-signal';
import type { AuthClient } from '../../../shared/types/api';
import type {
  SchedulePage,
  ScheduleQuery,
  ScheduleMode,
  ScheduleAccepted,
  RetrySchedule,
  ManualSchedule,
  Meeting,
  RoomAvailability,
} from '../types/schedules';

export function schedulesApi(client: AuthClient) {
  const base = (id: string) => '/api/shcn/dot-sinh-hoat/' + encodeURIComponent(id);
  async function get<T>(
    path: string,
    params: Record<string, string | number | boolean | undefined>,
    signal?: AbortSignal
  ): Promise<T> {
    const query = new URLSearchParams();
    for (const [key, value] of Object.entries(params))
      if (value !== undefined && value !== '') query.set(key, String(value));
    const requestSignal = readSignal(signal);
    const response = await client.request(path + (query.size ? '?' + query : ''), {
      signal: requestSignal,
    });
    return response.json();
  }
  async function write<T>(method: string, path: string, body: unknown): Promise<T> {
    const response = await client.request(path, {
      method,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(body),
    });
    return response.json();
  }
  const list = (id: string, query: ScheduleQuery = {}, signal?: AbortSignal) =>
    get<SchedulePage>(base(id) + '/lich-hop', { page: 0, size: 50, sort: 'maLop,asc', ...query }, signal);
  return {
    list,
    start: (id: string, cheDo: ScheduleMode) =>
      write<ScheduleAccepted>('POST', base(id) + '/xep-lich', { cheDo }),
    retry: (id: string, input: RetrySchedule) =>
      write<ScheduleAccepted>('POST', base(id) + '/xep-lich/chay-lai-loi', {
        ...(input.tuNgayNoiRong ? { tuNgayNoiRong: input.tuNgayNoiRong } : {}),
        ...(input.denNgayNoiRong ? { denNgayNoiRong: input.denNgayNoiRong } : {}),
      }),
    manual: (id: string, meetingId: string, input: ManualSchedule) =>
      write<Meeting>('PUT', base(id) + '/lich-hop/' + encodeURIComponent(meetingId), {
        expectedVersion: input.expectedVersion,
        ngayHop: input.ngayHop,
        tietDau: input.tietDau,
        tietCuoi: input.tietCuoi,
        maPhong: input.maPhong,
      }),
    available: (
      id: string,
      meetingId: string,
      input: Pick<ManualSchedule, 'ngayHop' | 'tietDau' | 'tietCuoi'>,
      signal?: AbortSignal
    ) =>
      get<RoomAvailability>(
        base(id) + '/phong-trong',
        { ngayHop: input.ngayHop, tietDau: input.tietDau, tietCuoi: input.tietCuoi, lichHopId: meetingId },
        signal
      ),
    // CV-06 has no single-meeting GET. Follow server pages and match the exact ID when reconciling CAS.
    findMeeting: async (id: string, meeting: Meeting, signal?: AbortSignal) => {
      for (let page = 0; page * 100 <= 100000; page++) {
        const result = await list(id, { q: meeting.maLop, page, size: 100, sort: 'id,asc' }, signal),
          found = result.items.find(row => row.id === meeting.id);
        if (found) return found;
        if ((page + 1) * 100 >= result.totalElements) break;
      }
      throw Object.assign(new Error('Không tìm thấy lịch họp trong đợt.'), {
        status: 404,
        code: 'NOT_FOUND',
      });
    },
  };
}

export type SchedulesApi = ReturnType<typeof schedulesApi>;
