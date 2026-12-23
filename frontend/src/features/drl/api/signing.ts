import { apiJson } from '../../../shared/api/http';
import type { AuthClient } from '../../../shared/types/api';
import { checkedId, isActions, isCount, isId, isLabel } from './codec';

export type SigningState = 'PREPARED' | 'IN_PROGRESS' | 'PENDING_RECONCILIATION' | 'PENDING_SAVE' | 'SIGNED';
export interface SigningDocument {
  classRoundId: string; documentId: string; documentVersionId: string; documentType: 'BIEN_BAN' | 'BANG_TONG_HOP';
  title: string; layoutVersion: string; provider: 'STUB' | 'REAL';
  file: { fileId: string; fileName: string; contentType: 'application/pdf'; size: string; sha256: string; pageCount: number | null; allowedActions: string[] };
  signingSlots: { slotId: string; signerRole: 'lop_truong' | 'gvcn' | 'khoa'; page: number; x: number; y: number; width: number; height: number; state: SigningState | null; allowedActions: string[]; assignedName: string | null; signedBy: string | null; signedAt: string | null }[];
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

function valid(data: SigningDocument, id: string): boolean {
  return !!data && isId(data.classRoundId) && data.documentId === id && isId(data.documentVersionId)
    && ['BIEN_BAN', 'BANG_TONG_HOP'].includes(data.documentType) && isLabel(data.title) && isLabel(data.layoutVersion)
    && ['STUB', 'REAL'].includes(data.provider) && isId(data.file?.fileId) && data.file.contentType === 'application/pdf'
    && /^[1-9][0-9]*$/.test(data.file.size) && hash(data.file.sha256) && (data.file.pageCount === null || isCount(data.file.pageCount))
    && isActions(data.file.allowedActions) && isActions(data.allowedActions) && Array.isArray(data.signingSlots)
    && data.signingSlots.every(slot => isId(slot.slotId) && ['lop_truong', 'gvcn', 'khoa'].includes(slot.signerRole)
      && isCount(slot.page) && [slot.x, slot.y, slot.width, slot.height].every(value => typeof value === 'number' && Number.isFinite(value))
      && slot.width > 0 && slot.height > 0 && (slot.state === null || ['PREPARED', 'IN_PROGRESS', 'PENDING_RECONCILIATION', 'PENDING_SAVE', 'SIGNED'].includes(slot.state))
      && isActions(slot.allowedActions) && (slot.assignedName === null || isLabel(slot.assignedName))
      && (slot.signedBy === null || isLabel(slot.signedBy)) && time(slot.signedAt))
    && activeAttempt(data.activeAttempt);
}

export async function getSigningDocument(client: AuthClient, documentId: string, signal: AbortSignal) {
  const id = checkedId(documentId);
  const { data, etag } = await apiJson<SigningDocument>(client, endpoint(id), { signal });
  if (!etag || !valid(data, id)) throw new Error('Văn bản ký chưa đầy đủ hoặc sai phiên bản.');
  return { data, etag };
}

export async function signSlot(client: AuthClient, documentId: string, slotId: string, etag: string, key: string) {
  const id = checkedId(documentId); const slot = checkedId(slotId);
  if (!/^"[^"\r\n]+"$/.test(etag)) throw new Error('Thiếu ETag của văn bản đang xem.');
  const { data, status, idempotencyReplayed } = await apiJson<SignResult>(client,
    endpoint(id) + `/vi-tri/${slot}/ky`, { method: 'POST', body: {}, ifMatch: etag, idempotencyKey: key });
  if ((status !== 200 && status !== 202) || !data || data.documentId !== id || data.slotId !== slot
    || !isId(data.attemptId) || !['SIGNED', 'PENDING_RECONCILIATION', 'PENDING_SAVE'].includes(data.state)) {
    throw new Error('Chưa xác minh được kết quả ký. Hãy đọc lại văn bản.');
  }
  return { data, status, replayed: idempotencyReplayed === true };
}
