import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, checkedTag, isActions, isCount, isId, isLabel } from './codec';

export type SigningState = 'PREPARED' | 'IN_PROGRESS' | 'PENDING_RECONCILIATION' | 'PENDING_SAVE' | 'SIGNED';
export interface SigningDocument {
  classRoundId: string; documentId: string; documentVersionId: string; documentType: 'BIEN_BAN' | 'BANG_TONG_HOP';
  title: string; layoutVersion: string | null; provider: 'STUB' | 'REAL';
  signingEmail: string | null;
  file: { fileId: string; fileName: string; contentType: 'application/pdf'; size: string; sha256: string; pageCount: number | null; allowedActions: string[] };
  signingSlots: { slotId: string; signerRole: 'lop_truong' | 'gvcn' | 'khoa'; page: number | null; x: number | null; y: number | null; width: number | null; height: number | null; state: SigningState | null; allowedActions: string[]; assignedName: string | null; signedBy: string | null; signedAt: string | null }[];
  allowedActions: string[];
  activeAttempt: { attemptId: string; slotId: string; phase: 'CHECK' | 'UPLOAD' | 'SIGN' | 'SAVE'; state: string } | null;
}
export interface SignResult { attemptId: string; documentId: string; slotId: string; state: SigningState }

const endpoint = (documentId: string) => `/api/ctsv/drl/van-ban/${checkedId(documentId)}`;
const time = (value: unknown) => value === null || typeof value === 'string' && Number.isFinite(Date.parse(value));
const hash = (value: unknown) => typeof value === 'string' && /^[a-f0-9]{64}$/.test(value);
const activeAttempt = (value: SigningDocument['activeAttempt']) => value === null || (
  !!value && isId(value.attemptId) && isId(value.slotId)
  && ['CHECK', 'UPLOAD', 'SIGN', 'SAVE'].includes(value.phase)
  && ['IN_PROGRESS', 'PENDING_RECONCILIATION', 'PENDING_SAVE'].includes(value.state)
);

function validBox(slot: SigningDocument['signingSlots'][number], pageCount: number | null) {
  const { page, x, y, width, height } = slot;
  return (page === null || isCount(page) && page > 0 && (pageCount === null || page <= pageCount))
    && [x, y, width, height].every(value => value === null || Number.isFinite(value) && value >= 0)
    && (width === null || width > 0) && (height === null || height > 0)
    && (!slot.allowedActions.includes('sign') || slot.state === 'PREPARED' && ![page, x, y, width, height].includes(null));
}

function validActions(slot: SigningDocument['signingSlots'][number], attempt: SigningDocument['activeAttempt']) {
  if (!slot.allowedActions.length) return true;
  if (slot.allowedActions.length !== 1) return false;
  if (slot.allowedActions[0] === 'sign') return attempt === null;
  return slot.allowedActions[0] === 'retrySave' && slot.state === 'PENDING_SAVE'
    && attempt?.slotId === slot.slotId && attempt.phase === 'SAVE' && attempt.state === 'PENDING_SAVE';
}

function valid(data: SigningDocument, id: string): boolean {
  return !!data && isId(data.classRoundId) && data.documentId === id && isId(data.documentVersionId)
    && ['BIEN_BAN', 'BANG_TONG_HOP'].includes(data.documentType) && typeof data.title === 'string' && isLabel(data.layoutVersion)
    && ['STUB', 'REAL'].includes(data.provider) && isId(data.file?.fileId) && typeof data.file.fileName === 'string' && data.file.contentType === 'application/pdf'
    && /^[1-9][0-9]*$/.test(data.file.size) && hash(data.file.sha256) && (data.file.pageCount === null || isCount(data.file.pageCount) && data.file.pageCount > 0)
    && isActions(data.file.allowedActions) && isActions(data.allowedActions) && Array.isArray(data.signingSlots)
    && data.signingSlots.every(slot => isId(slot?.slotId) && ['lop_truong', 'gvcn', 'khoa'].includes(slot.signerRole)
      && (slot.state === null || ['PREPARED', 'IN_PROGRESS', 'PENDING_RECONCILIATION', 'PENDING_SAVE', 'SIGNED'].includes(slot.state))
      && isActions(slot.allowedActions) && validBox(slot, data.file.pageCount) && validActions(slot, data.activeAttempt)
      && isLabel(slot.assignedName) && isLabel(slot.signedBy) && time(slot.signedAt)
      && (slot.state === 'SIGNED' || slot.signedBy === null && slot.signedAt === null))
    && activeAttempt(data.activeAttempt)
    && (data.provider === 'REAL' || data.signingSlots.every(slot => !slot.allowedActions.length))
    && (data.signingEmail === null || typeof data.signingEmail === 'string' && !!data.signingEmail.trim()
      && data.signingSlots.some(slot => slot.allowedActions.includes('sign')));
}

export async function getSigningDocument(client: AuthClient, documentId: string, signal: AbortSignal) {
  const id = checkedId(documentId);
  const { data, etag } = await apiJson<SigningDocument>(client, endpoint(id), { signal });
  if (!etag || !valid(data, id)) throw new Error('Văn bản ký chưa đầy đủ hoặc sai phiên bản.');
  return { data, etag: checkedTag(etag) };
}

export async function signSlot(client: AuthClient, documentId: string, slotId: string, etag: string, key: string) {
  return submitSigning(client, documentId, slotId, etag, key);
}

export async function retrySigningSave(client: AuthClient, documentId: string, slotId: string, attemptId: string, etag: string, key: string) {
  return submitSigning(client, documentId, slotId, etag, key, checkedId(attemptId));
}

async function submitSigning(client: AuthClient, documentId: string, slotId: string, etag: string, key: string, attemptId?: string) {
  const id = checkedId(documentId); const slot = checkedId(slotId);
  const path = attemptId ? `/luot-ky/${attemptId}/thu-luu-lai` : `/vi-tri/${slot}/ky`;
  const { data, status, idempotencyReplayed } = await apiJson<SignResult>(client, endpoint(id) + path,
    { method: 'POST', body: {}, ifMatch: checkedTag(etag), idempotencyKey: key });
  if ((status !== 200 && status !== 202) || !data || data.documentId !== id || data.slotId !== slot
    || !isId(data.attemptId) || (attemptId && data.attemptId !== attemptId)
    || (status === 200 ? data.state !== 'SIGNED' : data.state !== 'PENDING_SAVE' && (attemptId || data.state !== 'PENDING_RECONCILIATION'))) {
    throw new Error('Chưa xác minh được kết quả ký. Hãy đọc lại văn bản.');
  }
  return { data, status, replayed: idempotencyReplayed === true };
}
