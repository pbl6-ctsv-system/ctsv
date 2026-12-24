import { apiJson, downloadBlob, saveBlobAsFile } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, isActions, isId, pagination, parseCollection, roundPath, type DrlCollection } from './codec';

export interface ReviewClassItem {
  roundId: string;
  classRoundId: string;
  classCode: string;
  className: string;
  facultySignedAt: string;
  confirmedAt: string | null;
  confirmerId: string | null;
  allowedActions: string[];
}

interface ReviewPdf {
  documentId: string;
  fileId: string;
  fileName: string;
  contentType: string;
  sha256: string;
  size: string;
  pageCount: number | null;
  allowedActions: string[];
}

export interface ReviewDetail extends ReviewClassItem {
  signedCount: number;
  expectedSignedCount: number;
  minutes: ReviewPdf;
  summary: ReviewPdf;
}

export interface ReviewConfirmation {
  classRoundId: string;
  confirmedAt: string;
  confirmerId: string;
  replayed: boolean;
}

const reviewPath = (roundId: string) => roundPath(roundId) + '/lop';
const timestamp = (value: unknown) => typeof value === 'string' && Number.isFinite(Date.parse(value));

function validRow(row: ReviewClassItem, roundId: string) {
  return row?.roundId === roundId && isId(row.classRoundId) && typeof row.classCode === 'string'
    && typeof row.className === 'string' && timestamp(row.facultySignedAt) && isActions(row.allowedActions)
    && ((row.confirmedAt === null && row.confirmerId === null) || (timestamp(row.confirmedAt) && isId(row.confirmerId)));
}

function validPdf(pdf: ReviewPdf) {
  return isId(pdf?.documentId) && isId(pdf.fileId) && isId(pdf.size) && pdf.contentType === 'application/pdf'
    && typeof pdf.fileName === 'string' && /^[a-f0-9]{64}$/i.test(pdf.sha256)
    && (pdf.pageCount === null || (Number.isSafeInteger(pdf.pageCount) && pdf.pageCount > 0))
    && isActions(pdf.allowedActions) && pdf.allowedActions.every(action => ['viewAttachment', 'downloadPdf'].includes(action));
}

export async function listReviewClasses(client: AuthClient, roundId: string, page: number, size: number, signal: AbortSignal,
  confirmedOnly = false) {
  const path = confirmedOnly ? roundPath(roundId) + '/cong-bo/lop' : reviewPath(roundId);
  const { data } = await apiJson<DrlCollection<ReviewClassItem>>(client, path + '?' + pagination(page, size), { signal });
  const result = parseCollection(data, page, size, row => validRow(row, roundId)
    && (!confirmedOnly || row.confirmedAt !== null) && row.allowedActions.length === 0);
  if (result.allowedActions.length) {
    throw new Error('Thao tác danh sách không hợp lệ.');
  }
  return result;
}

export async function getReviewDetail(client: AuthClient, roundId: string, classRoundId: string, signal: AbortSignal) {
  const path = reviewPath(roundId) + '/' + checkedId(classRoundId) + '/ho-so';
  const { data } = await apiJson<ReviewDetail>(client, path, { signal });
  if (!validRow(data, roundId) || data.classRoundId !== classRoundId || data.signedCount !== 5
      || data.expectedSignedCount !== 5 || !validPdf(data.minutes) || !validPdf(data.summary)
      || data.minutes.documentId === data.summary.documentId || data.minutes.fileId === data.summary.fileId
      || data.allowedActions.some(action => action !== 'review' || data.confirmedAt !== null)) {
    throw new Error('Hồ sơ lớp chưa đủ điều kiện rà soát.');
  }
  return data;
}

export async function confirmReview(client: AuthClient, roundId: string, classRoundId: string, signal?: AbortSignal) {
  const path = reviewPath(roundId) + '/' + checkedId(classRoundId) + '/xac-nhan';
  const { data } = await apiJson<ReviewConfirmation>(client, path, { method: 'POST', signal });
  if (data?.classRoundId !== classRoundId || !isId(data.confirmerId) || !timestamp(data.confirmedAt)
      || typeof data.replayed !== 'boolean') {
    throw new Error('Chưa xác minh được kết quả. Hãy đọc lại hồ sơ.');
  }
  return data;
}

export async function downloadReviewPdf(client: AuthClient, roundId: string, classRoundId: string,
  type: 'minutes' | 'summary', signal: AbortSignal) {
  const path = reviewPath(roundId) + '/' + checkedId(classRoundId) + '/pdf/' + type;
  const result = await downloadBlob(client, path, { signal });
  if (!signal.aborted) {
    saveBlobAsFile(result.blob, result.filename || 'drl-' + type + '.pdf');
  }
}
