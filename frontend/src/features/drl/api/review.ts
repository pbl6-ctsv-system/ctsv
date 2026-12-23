import { apiJson, downloadBlob, saveBlobAsFile } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, pagination, type DrlCollection } from './codec';

export interface ReviewClassItem {
  roundId: string; classRoundId: string; classCode: string; className: string;
  facultySignedAt: string; confirmedAt: string | null; confirmerId: number | null; allowedActions: string[];
}
export interface ReviewDetail extends ReviewClassItem {
  signedCount: number; expectedSignedCount: number;
  minutes: { documentId: string; fileId: string; sha256: string; size: number; pageCount: number | null; allowedActions: string[] } | null;
  summary: { documentId: string; fileId: string; sha256: string; size: number; pageCount: number | null; allowedActions: string[] } | null;
}
export interface ReviewConfirmation { classRoundId: string; confirmedAt: string; confirmerId: number; replayed: boolean; }

const reviewPath = (roundId: string) => `/api/ctsv/drl/quan-ly/dot/${checkedId(roundId)}/lop`;

export async function listReviewClasses(client: AuthClient, roundId: string, page: number, size: number, signal: AbortSignal) {
  const { data } = await apiJson<DrlCollection<ReviewClassItem>>(client, reviewPath(roundId) + '?' + pagination(page, size), { signal });
  return data;
}

export async function getReviewDetail(client: AuthClient, roundId: string, classRoundId: string, signal: AbortSignal) {
  const { data } = await apiJson<ReviewDetail>(client, `${reviewPath(roundId)}/${checkedId(classRoundId)}/ho-so`, { signal });
  return data;
}

export async function confirmReview(client: AuthClient, roundId: string, classRoundId: string) {
  const { data } = await apiJson<ReviewConfirmation>(client, `${reviewPath(roundId)}/${checkedId(classRoundId)}/xac-nhan`, { method: 'POST' });
  return data;
}

export async function downloadReviewPdf(client: AuthClient, roundId: string, classRoundId: string, type: 'minutes' | 'summary') {
  const result = await downloadBlob(client, `${reviewPath(roundId)}/${checkedId(classRoundId)}/pdf/${type}`);
  saveBlobAsFile(result.blob, result.filename || `drl-${type}.pdf`);
}
