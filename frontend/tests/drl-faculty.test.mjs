import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';
const resolver = registerTsExtensionHook();
const api = await import('../src/features/drl/api/faculty.ts');
resolver.deregister();
const signal = new AbortController().signal;
const row = { roundId: '9', roundCode: '2026', classRoundId: '81', classCode: '23A', className: 'Lớp 23A',
  submittedToFacultyAt: '2026-12-20T18:30:00Z', facultySignedAt: null, minutesDocumentId: '101', summaryDocumentId: '102', allowedActions: [] };
const page = { items: [row], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, allowedActions: [], meta: {} };
test('faculty adapter requests the assigned page and preserves the two document IDs', async () => {
  let path;
  const result = await api.listFacultyDossiers({ request: async value => { path = value; return new Response(JSON.stringify(page)); } }, 0, 20, signal);
  assert.match(path, /\/api\/ctsv\/drl\/don-vi\/lop-dot\?page=0&size=20/);
  assert.equal(result.items[0].summaryDocumentId, '102');
  assert.equal(result.items[0].minutesDocumentId, '101');
});
test('faculty adapter rejects writable rows, bad paging and extra metadata', async () => {
  await assert.rejects(api.listFacultyDossiers({ request: async () => new Response(JSON.stringify({ ...page, items: [{ ...row, allowedActions: ['sign'] }] })) }, 0, 20, signal));
  await assert.rejects(api.listFacultyDossiers({ request: async () => new Response(JSON.stringify({ ...page, page: { ...page.page, number: 1 } })) }, 0, 20, signal));
  await assert.rejects(api.listFacultyDossiers({ request: async () => new Response(JSON.stringify({ ...page, meta: { roundId: '9' } })) }, 0, 20, signal));
});
