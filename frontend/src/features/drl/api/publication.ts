import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { isActions, isCount, roundPath } from './codec';

export interface Progress {
  roundId: string;
  published: boolean;
  classCount: number;
  sentCount: number;
  signedCount: number;
  confirmedCount: number;
  facultyCount: number;
  completedFacultyCount: number;
  ballotCount: number;
  validResultCount: number;
  allowedActions: string[];
}

export function publicationConditions(data: Progress) {
  return [
    ['Lớp đã gửi Khoa', data.sentCount, data.classCount],
    ['Lớp đã được Khoa ký', data.signedCount, data.classCount],
    ['Lớp đã được CTSV xác nhận', data.confirmedCount, data.classCount],
    ['Khoa hoàn tất', data.completedFacultyCount, data.facultyCount],
    ['Phiếu có kết quả hợp lệ', data.validResultCount, data.ballotCount],
  ] as const;
}

export function readyForPublication(data: Progress) {
  return data.classCount > 0 && data.facultyCount > 0 && data.ballotCount > 0
    && data.sentCount === data.classCount && data.signedCount === data.classCount
    && data.confirmedCount === data.classCount && data.completedFacultyCount === data.facultyCount
    && data.validResultCount === data.ballotCount;
}

const path = (roundId: string) => roundPath(roundId) + '/cong-bo';

export async function progress(client: AuthClient, roundId: string, signal: AbortSignal) {
  const { data } = await apiJson<Progress>(client, path(roundId), { signal });
  if (data?.roundId !== roundId || typeof data.published !== 'boolean' || !isActions(data.allowedActions)
      || ![data.classCount, data.sentCount, data.signedCount, data.confirmedCount, data.facultyCount,
        data.completedFacultyCount, data.ballotCount, data.validResultCount].every(isCount)
      || data.allowedActions.some(action => action !== 'publish' || data.published || !readyForPublication(data))) {
    throw new Error('Tiến độ công bố không hợp lệ.');
  }
  return data;
}

interface Receipt { roundId: string; published: boolean; resultRevision: string; allowedActions: string[] }

export async function publish(client: AuthClient, roundId: string, signal: AbortSignal) {
  const { data } = await apiJson<Receipt>(client, path(roundId), { method: 'POST', signal });
  if (data?.roundId !== roundId || data.published !== true || typeof data.resultRevision !== 'string'
      || !/^(0|[1-9][0-9]*)$/.test(data.resultRevision) || !isActions(data.allowedActions) || data.allowedActions.length) {
    throw new Error('Cần đọc lại trạng thái công bố.');
  }
  return data;
}
