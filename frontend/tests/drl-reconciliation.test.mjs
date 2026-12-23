import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();
const api = await import('../src/features/drl/api/reconciliation.ts');
resolver.deregister();

const row = { attemptId: '501', phase: 'SAVE', state: 'PENDING_SAVE', startedAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:01:00Z', anomaly: false, allowedActions: ['retrySave'] };
const client = (response, capture) => ({ request: async (path, options) => { capture.path = path; capture.options = options; return response; } });

test('reconciliation queue accepts contract metadata without an ETag', async () => {
  const capture = {};
  const result = await api.listReconciliation(client(new Response(JSON.stringify({ items: [row], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, allowedActions: [], meta: {} }), { status: 200 }), capture));
  assert.equal(capture.path, '/api/ctsv/drl/quan-ly/doi-soat?page=0&size=20');
  assert.equal(result.data.items[0].attemptId, '501');
});

test('retry save sends fence and reason without evidenceRef', async () => {
  const capture = {};
  const result = await api.decideReconciliation(client(new Response(JSON.stringify({ attemptId: '501', action: 'retrySave', state: 'SIGNED', decidedAt: '2026-01-01T00:02:00Z' }), { status: 200 }), capture), '501', 'retrySave', 'abcdefghijk', '"etag"', 'Đã kiểm tra tệp', undefined, '9bd51007-3997-4e6a-8d68-775aa373436e');
  assert.equal(capture.path, '/api/ctsv/drl/quan-ly/doi-soat/501/thu-luu-lai');
  assert.equal(JSON.parse(capture.options.body).evidenceRef, undefined);
  assert.equal(result.data.state, 'SIGNED');
});
