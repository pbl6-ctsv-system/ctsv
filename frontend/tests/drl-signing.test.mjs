import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();
const api = await import('../src/features/drl/api/signing.ts');
resolver.deregister();

const document = {
  classRoundId: '81', documentId: '42', documentVersionId: '91', documentType: 'BIEN_BAN',
  title: 'Biên bản', layoutVersion: 'drl-dossier-1', provider: 'STUB',
  file: { fileId: '71', fileName: 'bien-ban.pdf', contentType: 'application/pdf', size: '1200', sha256: 'a'.repeat(64), pageCount: 1, allowedActions: ['viewAttachment'] },
  signingSlots: [{ slotId: '101', signerRole: 'lop_truong', page: 1, x: 10, y: 10, width: 100, height: 40, state: 'PREPARED', allowedActions: ['sign'], assignedName: 'Nguyễn Văn A', signedBy: null, signedAt: null }],
  allowedActions: ['viewAttachment'], activeAttempt: null
};

test('signing GET keeps the strong ETag and validates the prepared document', async () => {
  let call;
  const result = await api.getSigningDocument({ request: async (path, options) => {
    call = { path, options };
    return new Response(JSON.stringify(document), { status: 200, headers: { ETag: '"drl-etag"' } });
  } }, '42', new AbortController().signal);
  assert.equal(call.path, '/api/ctsv/drl/van-ban/42');
  assert.equal(result.etag, '"drl-etag"');
  assert.equal(result.data.signingSlots[0].assignedName, 'Nguyễn Văn A');
});

test('signing POST sends an empty JSON object with ETag and idempotency key', async () => {
  let call;
  const result = await api.signSlot({ request: async (path, options) => {
    call = { path, options };
    return new Response(JSON.stringify({ attemptId: '501', documentId: '42', slotId: '101', state: 'SIGNED' }), {
      status: 200, headers: { 'Content-Type': 'application/json', 'Idempotency-Replayed': 'true' }
    });
  } }, '42', '101', '"drl-etag"', '9bd51007-3997-4e6a-8d68-775aa373436e');
  assert.equal(call.path, '/api/ctsv/drl/van-ban/42/vi-tri/101/ky');
  assert.equal(call.options.method, 'POST');
  assert.deepEqual(JSON.parse(call.options.body), {});
  assert.equal(call.options.headers['If-Match'], '"drl-etag"');
  assert.equal(call.options.headers['Idempotency-Key'], '9bd51007-3997-4e6a-8d68-775aa373436e');
  assert.equal(result.replayed, true);
});

test('signing GET rejects an active attempt with an invalid phase or state', async () => {
  const invalid = structuredClone(document);
  invalid.activeAttempt = { attemptId: '501', slotId: '101', phase: 'UNKNOWN', state: 'IN_PROGRESS' };
  await assert.rejects(api.getSigningDocument({ request: async () => new Response(JSON.stringify(invalid), {
    status: 200, headers: { ETag: '"drl-etag"' }
  }) }, '42', new AbortController().signal));
});

function readSlot(overrides) {
  const signingSlots = [{ ...document.signingSlots[0], ...overrides }];
  const request = async () => new Response(JSON.stringify({ ...document, signingSlots }), { headers: { ETag: '"original"' } });
  return api.getSigningDocument({ request }, '42', new AbortController().signal);
}

test('historical slots without a complete box remain readable and cannot authorize signing', async () => {
  for (const field of ['page', 'x', 'y', 'width', 'height']) {
    const { data } = await readSlot({ [field]: null, state: null, allowedActions: [] });
    assert.equal(data.signingSlots[0][field], null);
    await assert.rejects(readSlot({ [field]: null }));
  }
});

test('invalid geometry, leaked receipts and impossible status pairs fail closed', async () => {
  for (const bad of [{ page: 0 }, { page: 2 }, { x: -1 }, { height: 0 }, { x: '1' },
    { state: 'PENDING_SAVE', signedBy: 'B', signedAt: '2026-12-24T00:00:00Z', allowedActions: [] }]) {
    await assert.rejects(readSlot(bad));
  }
  for (const [status, state] of [[200, 'PENDING_SAVE'], [202, 'SIGNED']]) {
    const request = async () => new Response(JSON.stringify({ attemptId: '501', documentId: '42', slotId: '101', state }), { status });
    await assert.rejects(api.signSlot({ request }, '42', '101', '"original"', '9bd51007-3997-4e6a-8d68-775aa373436e'));
  }
});
