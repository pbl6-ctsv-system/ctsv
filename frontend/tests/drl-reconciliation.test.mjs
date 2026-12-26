import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';

const api = await importTs('../src/features/drl/api/reconciliation.ts');

const context = { roundId: '3', roundCode:'RL3', roundName:'HK I', classCode:'102', className:'21T', facultyCode:'IT', facultyName:'CNTT', documentType:'BIEN_BAN', signingRole:'gvcn' };
const row = { context, attemptId: '501', phase: 'SAVE', state: 'PENDING_SAVE', startedAt: '2026-01-01T00:00:00Z', updatedAt: '2026-01-01T00:01:00Z', anomaly: false, allowedActions: [] };
const queue = { items: [row], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, allowedActions: [], meta: { rounds:[{id:'3',name:'HK I'}], faculties:[{code:'IT',name:'CNTT'}] } };
const detail = { ...row, fence: 'AAAAAAAAAAc', evidenceRef: null, recoveryStatus: null, allowedActions: ['retrySave'] };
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
  await api.listReconciliation(client(queue,capture),0,20,'SAVE',undefined,{roundId:'3',facultyCode:'IT',keyword:'21T'});
  assert.ok(capture.path.endsWith('&phase=SAVE&roundId=3&facultyCode=IT&keyword=21T'));
});

test('queue rejects open or mismatched states, leaked details, actions and non-UTC dates', async () => {
  for (const invalid of [
    { state: 'IN_PROGRESS' }, { phase: 'UPLOAD' }, { allowedActions: ['retrySave'] },
    { updatedAt: '2026-01-01' }, { startedAt: '2026-02-30T00:00:00Z' }, { fence: detail.fence }, { context: {...context, email:'leak'} }, { context: {...context, signingRole:'admin'} },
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

test('only a server-provided reference can enable an upload or signing decision', async () => {
  const read = data => api.getReconciliation(client(data, {}, { ETag: '"v1"' }), '501');
  const pending = { ...detail, phase: 'SIGN', state: 'PENDING_RECONCILIATION', allowedActions: [] };
  assert.equal((await read(pending)).data.evidenceRef, null);
  for (const recoveryStatus of ['SUMMARY_ONLY', 'UNAVAILABLE']) {
    assert.equal((await read({ ...pending, recoveryStatus })).data.recoveryStatus, recoveryStatus);
    await assert.rejects(read({ ...detail, recoveryStatus }), /Chi tiết/);
  }
  await assert.rejects(read({ ...pending, recoveryStatus: 'VERIFIED' }), /Chi tiết/);
  const ready = { ...pending, evidenceRef: 'checkpoint_501', allowedActions: ['acceptSigningReceipt'] };
  await assert.rejects(read({ ...ready, recoveryStatus: 'SUMMARY_ONLY' }), /Chi tiết/);
  assert.equal((await read(ready)).data.evidenceRef, 'checkpoint_501');
  for (const evidenceRef of [undefined, null, 'https://example.test', '', 501, 'a'.repeat(101)]) {
    await assert.rejects(read({ ...ready, evidenceRef }), /Chi tiết/);
  }
  await assert.rejects(read({ ...detail, evidenceRef: 'unwanted' }), /Chi tiết/);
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
