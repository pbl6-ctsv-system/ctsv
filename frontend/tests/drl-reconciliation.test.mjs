import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();
const api = await import('../src/features/drl/api/reconciliation.ts');
resolver.deregister();

const row = { attemptId: '501', phase: 'SAVE', state: 'PENDING_SAVE', startedAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:01:00Z', anomaly: false, allowedActions: [] };
const queue = { items: [row], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, allowedActions: [], meta: {} };
const detail = { ...row, fence: 'AAAAAAAAAAc', allowedActions: ['retrySave'] };
const key = '9bd51007-3997-4e6a-8d68-775aa373436e';
const signed = { attemptId: '501', action: 'retrySave', state: 'SIGNED', decidedAt: '2026-01-01T00:02:00Z' };
const client = (data, capture = {}, headers = {}, status = 200) => ({
  request: async (path, options) => {
    capture.path = path;
    capture.options = options;
    return new Response(JSON.stringify(data), { status, headers });
  },
});
const save = (connection, reason = 'Đã kiểm tra tệp', evidence) =>
  api.decideReconciliation(connection, '501', 'retrySave', detail.fence, '"etag"', reason, evidence, key);

test('reconciliation queue accepts contract metadata without an ETag', async () => {
  const capture = {};
  const result = await api.listReconciliation(client(queue, capture));
  assert.equal(capture.path, '/api/ctsv/drl/quan-ly/doi-soat?page=0&size=20');
  assert.equal(result.data.items[0].attemptId, '501');
});

test('queue rejects open or mismatched states, leaked details, actions and non-UTC dates', async () => {
  for (const invalid of [
    { state: 'IN_PROGRESS' }, { phase: 'UPLOAD' }, { allowedActions: ['retrySave'] },
    { updatedAt: '2026-01-01' }, { startedAt: '2026-02-30T00:00:00Z' }, { fence: detail.fence },
  ]) {
    await assert.rejects(api.listReconciliation(client({ ...queue, items: [{ ...row, ...invalid }] })), /hàng đợi/);
  }
  for (const invalid of [{ meta: [] }, { meta: { fileId: '1' } }, { allowedActions: ['retrySave'] }]) {
    await assert.rejects(api.listReconciliation(client({ ...queue, ...invalid })), /hàng đợi/);
  }
  await assert.rejects(api.listReconciliation(client(queue), 0, 20, 'SIGN'), /hàng đợi/);
});

test('detail requires matching ID, canonical eight-byte fence, strong tag and actions for its phase', async () => {
  const read = (data, ETag = '"v1"') => api.getReconciliation(client(data, {}, { ETag }), '501');
  assert.equal((await read(detail)).data.fence, detail.fence);
  for (const invalid of [
    { attemptId: '502' }, { fence: 'AAAAAAAAAAd' }, { allowedActions: ['acceptSigningReceipt'] },
    { allowedActions: ['retrySave', 'retrySave'] }, { allowedActions: ['sign'] }, { file: {} },
  ]) await assert.rejects(read({ ...detail, ...invalid }), /Chi tiết/);
  await assert.rejects(read(detail, 'W/"v1"'));
});

test('retry save sends fence and reason without evidenceRef', async () => {
  const capture = {};
  const result = await save(client(signed, capture, { 'Idempotency-Replayed': 'false' }));
  assert.equal(capture.path, '/api/ctsv/drl/quan-ly/doi-soat/501/thu-luu-lai');
  assert.deepEqual(JSON.parse(capture.options.body), { reason: 'Đã kiểm tra tệp', fence: detail.fence });
  assert.equal(capture.options.headers['Idempotency-Key'], key);
  assert.equal(capture.options.headers['If-Match'], '"etag"');
  assert.equal(result.data.state, 'SIGNED');
});

test('reconciliation checks the action, result state, HTTP status and replay header together', async () => {
  const headers = { 'Idempotency-Replayed': 'true' };
  const pending = { ...signed, state: 'PENDING_SAVE' };
  assert.equal((await save(client(pending, {}, headers, 202))).replayed, true);
  for (const [response, status] of [[signed, 202], [pending, 200], [{ ...signed, action: 'confirmNotExecuted' }, 200],
    [{ ...signed, state: 'INVALID' }, 200], [{ ...signed, attemptId: '502' }, 200], [{ ...signed, file: {} }, 200]]) {
    await assert.rejects(save(client(response, {}, headers, status)), /kết quả/);
  }
  await assert.rejects(save(client(signed)), /kết quả/);
});

test('only send valid decisions and count the trimmed reason in UTF-16 code units', async () => {
  const capture = {};
  const connection = client(signed, capture, { 'Idempotency-Replayed': 'false' });
  for (const reason of [' 1234 ', 'x'.repeat(501)]) await assert.rejects(save(connection, reason));
  await assert.rejects(save(connection, '12345', 'unwanted'));
  for (const ref of [undefined, 'a/b', '']) {
    await assert.rejects(api.decideReconciliation(connection, '501', 'acceptSigningReceipt', detail.fence, '"etag"', '12345', ref, key));
  }
  assert.equal(capture.path, undefined);
  for (const reason of ['12 45', 'x'.repeat(500)]) {
    await save(connection, ' ' + reason + ' ');
    assert.equal(JSON.parse(capture.options.body).reason, reason);
  }
});
