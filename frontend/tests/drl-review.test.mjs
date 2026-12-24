import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const hook = registerTsExtensionHook();
const api = await import('../src/features/drl/api/review.ts');
hook.deregister();

const signal = new AbortController().signal;
const client = value => ({ request: async () => Response.json(value) });
const row = {
  roundId: '8', classRoundId: '9', classCode: '23A', className: 'Lớp 23A',
  facultySignedAt: '2026-12-20T18:30:00Z', confirmedAt: null, confirmerId: null, allowedActions: [],
};
const page = {
  items: [row], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
  allowedActions: [], meta: { moduleCode: 'DRL', scope: 'QUAN_LY' },
};
const pdf = {
  documentId: '101', fileId: '9007199254740993', fileName: 'signed.pdf', contentType: 'application/pdf',
  size: '200', pageCount: 1, sha256: 'a'.repeat(64), allowedActions: ['viewAttachment', 'downloadPdf'],
};
const detail = {
  ...row, signedCount: 5, expectedSignedCount: 5, allowedActions: ['review'],
  minutes: pdf, summary: { ...pdf, documentId: '102', fileId: '203' },
};

test('review list validates round, meta and read-only actions', async () => {
  const list = value => api.listReviewClasses(client(value), '8', 0, 20, signal);
  assert.deepEqual(await list(page), page);
  await assert.rejects(list({ ...page, meta: {} }));
  await assert.rejects(list({ ...page, items: [{ ...row, roundId: '7' }] }));
  await assert.rejects(list({ ...page, items: [{ ...row, allowedActions: ['confirm'] }] }));
});

test('review detail preserves bigint strings and refuses unsafe confirmation', async () => {
  const get = value => api.getReviewDetail(client(value), '8', '9', signal);
  assert.deepEqual(await get(detail), detail);
  for (const change of [
    { classRoundId: '10' }, { allowedActions: ['confirm'] }, { signedCount: 4 },
    { minutes: { ...pdf, fileId: 123 } }, { summary: null },
    { confirmedAt: row.facultySignedAt, confirmerId: '99' },
  ]) {
    await assert.rejects(get({ ...detail, ...change }));
  }
});

test('confirmation validates the receipt against the selected class', async () => {
  const receipt = { classRoundId: '9', confirmerId: '9007199254740993', confirmedAt: row.facultySignedAt, replayed: true };
  const post = value => api.confirmReview(client(value), '8', '9');
  assert.deepEqual(await post(receipt), receipt);
  await assert.rejects(post({ ...receipt, classRoundId: '10' }));
  await assert.rejects(post({ ...receipt, confirmerId: 3 }));
});
