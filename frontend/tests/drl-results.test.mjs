import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';
const hook = registerTsExtensionHook();
const api = await import('../src/features/drl/api/results.ts');
hook.deregister();

const signal = new AbortController().signal;
const client = data => ({ request: async () => Response.json(data) });
const page = { number: 0, size: 50, totalElements: 0, totalPages: 0 };
const distribution = ['Kém', 'Yếu', 'Trung bình', 'Khá', 'Tốt', 'Xuất sắc'].map(label => ({
  label, count: 0, denominator: 0, percentage: null, roundingNote: 'HALF_UP',
}));
const meta = { moduleCode: 'DRL', scope: 'QUAN_LY', semesterId: '7', distribution };
const empty = { items: [], page, allowedActions: [], meta };

test('DRL-117 zero denominator is null and scope is checked', async () => {
  const read = value => api.published(client(value), '7', 0, signal);
  assert.deepEqual(await read(empty), empty);
  await assert.rejects(read({ ...empty, meta: { ...meta, semesterId: '8' } }));
  await assert.rejects(read({ ...empty, meta: { ...meta,
    distribution: distribution.map(row => ({ ...row, percentage: '0.0' })) } }));
  await assert.rejects(api.facultyScores(client(empty), '2', 0, signal));
});

test('DRL-117 semester results accept a published zero and reject ballot or adjustment data', async () => {
  const row = { roundId: '1', classRoundId: '2', classCode: '23A', studentId: '3', studentCode: 'SV01',
    studentName: 'Demo', published: true, finalScore: '0.0', finalRating: 'Kém', allowedActions: [] };
  const data = { ...empty, items: [row], page: { ...page, totalElements: 1, totalPages: 1 },
    meta: { ...meta, distribution: distribution.map((b, i) => ({ ...b, denominator: 1, count: i ? 0 : 1, percentage: i ? '0.0' : '100.0' })) } };
  assert.deepEqual(await api.published(client(data), '7', 0, signal), data);
  for (const change of [{ published: false }, { finalScore: null }, { finalScore: '75,0' }, { studentId: 3 },
    { ballotId: '4' }, { selfTotal: '75.0' }, { classTotal: '75.0' }, { lockedClassTotal: null },
    { classRating: 'Khá' }, { lockedClassScoreSource: 'LT_CHAM' }, { officeTotal: '0.0' }, { adjustmentReason: 'A' }]) {
    await assert.rejects(api.published(client({ ...data, items: [{ ...row, ...change }] }), '7', 0, signal));
  }
});

test('DRL-117 historical results preserve classTotal independently of a missing snapshot', async () => {
  const result = { roundId: '1', classRoundId: '2', ballotId: '4', studentId: '3', studentName: 'Demo',
    studentCode: 'S1', classCode: 'L1', selfTotal: null, classTotal: '71.5', lockedClassTotal: null,
    lockedClassScoreSource: null, classRating: 'Khá', finalScore: '71.5', finalRating: 'Khá', officeTotal: null,
    published: true, allowedActions: [] };
  const read = change => api.ballot(client({ result: { ...result, ...change }, scores: [], allowedActions: [] }),
    '2', '4', signal);
  assert.deepEqual((await read({})).result, result);
  const adjusted = { officeTotal: '0.0', finalScore: '0.0', finalRating: 'Kém' };
  assert.equal((await read({ ...adjusted, classTotal: null, classRating: null })).result.finalScore, '0.0');
  for (const change of [{ classTotal: undefined }, { classTotal: '71,5' }, { lockedClassScoreSource: 'LT_CHAM' },
    { lockedClassTotal: '71.5' }, { lockedClassScoreSource: 'UNKNOWN' }, { finalScore: '0.0' }]) {
    await assert.rejects(read(change));
  }
});
