import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';
const scoring = await importTs('../src/features/drl/scoring/scoreModel.ts');
const model = await importTs('../src/features/drl/personal/personalModel.ts');
const api = await importTs('../src/features/drl/api/personal.ts');

const form = {
  formVersionId: '9007199254740993', formCode: 'TEST', formVersion: 1, title: 'Phiếu thử', maxScore: '10.0',
  generalInstructions: null, baseFormVersionId: null, baseFormVersion: null, ratingThresholds: [{ minScore: '0.0', label: 'Đạt' }],
  groups: [{ groupId: '11', name: 'Nhóm I', displayOrder: 1, maxScore: '5.0', criteria: [
    { criterionId: '101', kind: 'SCORING', content: 'A', outlineLabel: null, maxScore: '5.0', parentCriterionId: null, displayOrder: 1 },
    { criterionId: '102', kind: 'SCORING', content: 'B', outlineLabel: null, maxScore: '5.0', parentCriterionId: null, displayOrder: 2 },
    { criterionId: '103', kind: 'GUIDANCE', content: 'Hướng dẫn', outlineLabel: null, maxScore: null, parentCriterionId: '101', displayOrder: 3 },
  ] }, { groupId: '12', name: 'Nhóm II', displayOrder: 2, maxScore: '5.0', criteria: [
    { criterionId: '104', kind: 'SCORING', content: 'C', outlineLabel: null, maxScore: '5.0', parentCriterionId: null, displayOrder: 1 },
  ] }],
};
const item = {
  ballotId: '9007199254740995', roundId: '21', semesterId: '2510', roundCode: 'DRL', roundName: 'Đợt thử', semesterName: null,
  officeTotal: null, finalScore: null, classRating: null, finalRating: null, published: false, adjustmentReason: null, adjustedAt: null,
  extendedDeadline: false, selfTotal: null, classTotal: null, lockedClassTotal: null, lockedClassScoreSource: null, roundStatus: 'OPEN', selfStartAt: '2026-12-01T00:00:00Z', effectiveSelfDeadline: '2026-12-31T00:00:00Z',
  selfConfirmed: false, selfConfirmedAt: null, classLockedAt: null, draftState: 'NOT_SAVED', allowedActions: ['update', 'submit'],
};
const detail = { ...item, form, scores: [{ criterionId: '101', selfScore: null }, { criterionId: '102', selfScore: null }, { criterionId: '104', selfScore: null }],
  draftTotal: null, studentName: null, studentCode: '000123', className: null, serverTime: '2026-12-21T00:00:00Z' };

for (const [raw, cap, expected] of [['2,35', '5.0', 24n], ['2.30', '5.0', 23n], ['00000000000000000000000000000002.35', '5.0', 24n], ['0', '5.0', 0n], ['4.95', '5.0', 50n]]) {
  test(`rounds ${raw} once HALF_UP and preserves the original string`, () => {
    assert.deepEqual(scoring.parseScore(raw, cap), { tenths: expected });
  });
}
for (const raw of ['2.300', '2,345', '-1', '1e0', ' 2', '2 ', '2.', ',2', '+2', '1,2.3']) {
  test(`rejects invalid decimal ${JSON.stringify(raw)}`, () => assert.ok(scoring.parseScore(raw, '5.0').error));
}
test('rejects original value above the cap and rounded value above a legacy cap', () => {
  assert.ok(scoring.parseScore('5.01', '5.0').error);
  assert.ok(scoring.parseScore('2.35', '2.35').error);
  assert.ok(scoring.parseScore('9999999999999999999999999', '5.0').error);
});
test('adds normalized cells exactly, excludes guidance, and sends original strings with null blanks', () => {
  const scores = { 101: '2,35', 102: '2.35', 103: '999', 104: '' };
  const result = scoring.evaluateScores(form, scores);
  assert.equal(result.total, 48n);
  assert.equal(result.groups['11'].count, 2);
  assert.equal(result.valid, true);
  assert.deepEqual(model.preparePersonal(form, scores).body, { scores: [
    { criterionId: '101', selfScore: '2.35' }, { criterionId: '102', selfScore: '2.35' }, { criterionId: '104', selfScore: null },
  ] });
  assert.equal(scores[101], '2,35');
});
test('group and ballot caps prevent submission of otherwise valid cells', () => {
  assert.equal(model.preparePersonal(form, { 101: '3', 102: '3' }).body, undefined);
  assert.equal(scoring.evaluateScores(form, { 101: '3', 102: '3' }).errors[0].groupId, '11');
  const low = { ...form, maxScore: '4.0' };
  assert.deepEqual(scoring.evaluateScores(low, { 101: '3', 104: '2' }).errors, [{ message: 'Tổng điểm vượt trần toàn phiếu.' }]);
});
test('empty draft remains all-null and a saved zero remains visible', () => {
  assert.deepEqual(model.preparePersonal(form, {}).body.scores.map(row => row.selfScore), [null, null, null]);
  assert.deepEqual(model.detailScores({ scores: [{ criterionId: '101', selfScore: '0.0' }, { criterionId: '102', selfScore: null }] }), { 101: '0,0', 102: '' });
  assert.equal(model.statusLabel({ ...item, draftState: 'SAVED' }, Date.parse('2026-12-21T00:00:00Z')), 'Đã lưu nháp');
});
test('write window includes the start and excludes the exact deadline or any locked state', () => {
  assert.equal(model.writable(item, Date.parse(item.selfStartAt)), true);
  assert.equal(model.writable(item, Date.parse(item.effectiveSelfDeadline) - 1), true);
  assert.equal(model.writable(item, Date.parse(item.effectiveSelfDeadline)), false);
  assert.equal(model.writable({ ...item, selfConfirmed: true }, Date.parse(item.selfStartAt)), false);
  assert.equal(model.writable({ ...item, classLockedAt: item.selfStartAt }, Date.parse(item.selfStartAt)), false);
  assert.equal(model.writable({ ...item, roundStatus: 'PUBLISHED' }, Date.parse(item.selfStartAt)), false);
  assert.equal(model.writable({ ...item, allowedActions: [] }, Date.parse(item.selfStartAt)), false);
});
test('list status follows the server projection even when the local clock is outside the window', () => {
  const original = Date.now;
  try {
    Date.now = () => Date.parse('2027-01-31T00:00:00Z');
    assert.equal(model.statusLabel({ ...item, draftState: 'SAVED', selfTotal: null }), 'Đã lưu nháp');
    Date.now = () => Date.parse('2026-01-01T00:00:00Z');
    assert.equal(model.statusLabel({ ...item, draftState: 'SAVED', selfTotal: '0.0' }), 'Đã hết hạn tự đánh giá');
    assert.equal(model.statusLabel({ ...item, draftState: 'HIDDEN', selfTotal: null }), 'Chưa đến khung tự đánh giá');
  } finally { Date.now = original; }
});
test('personal list uses owner scope and lifecycle without loading every detail', async () => {
  const calls = [];
  const result = await api.listPersonal({ request: async (path, options) => {
    calls.push({ path, options });
    return Response.json({ items: [item], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, allowedActions: [], meta: { moduleCode: 'DRL', scope: 'CA_NHAN' } });
  } }, 'ACTIVE', 0, 20, new AbortController().signal);
  assert.equal(result.items[0].ballotId, '9007199254740995');
  assert.equal(calls.length, 1);
  assert.match(calls[0].path, /\/ca-nhan\/phieu\?page=0&size=20&roundLifecycle=ACTIVE$/);
});
test('detail requires matching full score IDs and a safe pinned decimal tree', async () => {
  const client = value => ({ request: async () => Response.json(value) });
  assert.equal((await api.getPersonal(client(detail), item.ballotId, new AbortController().signal)).studentCode, '000123');
  for (const changed of [
    { ...detail, ballotId: '9' }, { ...detail, scores: detail.scores.slice(1) },
    { ...detail, scores: [...detail.scores, detail.scores[0]] },
    { ...detail, scores: [{ criterionId: '103', selfScore: '0.0' }, ...detail.scores.slice(1)] },
    { ...detail, form: { ...form, maxScore: 'invalid' } },
    { ...detail, form: { ...form, groups: [{ ...form.groups[0], maxScore: '5.000' }] } },
    { ...detail, scores: [{ criterionId: '101', selfScore: '2.35' }, ...detail.scores.slice(1)] },
  ]) await assert.rejects(api.getPersonal(client(changed), item.ballotId, new AbortController().signal));
});
test('draft and direct confirmation write only scores and accept empty 204 responses', async () => {
  const calls = [];
  const client = { request: async (path, options) => { calls.push({ path, options }); return new Response(null, { status: 204 }); } };
  const body = { scores: [{ criterionId: '101', selfScore: null }] };
  await api.writePersonal(client, item.ballotId, false, body);
  await api.writePersonal(client, item.ballotId, true, body);
  assert.equal(calls[0].options.method, 'PUT');
  assert.equal(calls[1].options.method, 'POST');
  assert.match(calls[1].path, /\/xac-nhan$/);
  assert.deepEqual(JSON.parse(calls[0].options.body), body);
  assert.equal(calls[0].options.headers['If-Match'], undefined);
  assert.equal(calls[0].options.headers['Idempotency-Key'], undefined);
});

test('personal list and detail require all seven result fields and preserve a zero adjustment', async () => {
  const adjusted = { ...detail, classTotal: '4.0', officeTotal: '0.0', finalScore: '0.0', classRating: 'Khá',
    finalRating: 'Kém', adjustmentReason: 'Căn cứ tờ trình', adjustedAt: '2026-12-23T18:05:00Z' };
  const client = value => ({ request: async () => Response.json(value) });
  const signal = new AbortController().signal;
  assert.equal((await api.getPersonal(client(adjusted), item.ballotId, signal)).officeTotal, '0.0');
  for (const [field, invalid] of Object.entries({ officeTotal: 0, finalScore: '2.35', classRating: 3, finalRating: {},
    published: 'false', adjustmentReason: [], adjustedAt: 'not-a-date' })) {
    for (const value of [invalid, undefined]) {
      const changed = { ...adjusted, [field]: value };
      await assert.rejects(api.getPersonal(client(changed), item.ballotId, signal), /Dữ liệu phiếu/, field);
      const page = { items: [changed], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
        allowedActions: [], meta: { moduleCode: 'DRL', scope: 'CA_NHAN' } };
      await assert.rejects(api.listPersonal(client(page), 'ACTIVE', 0, 20, signal), /Dữ liệu danh sách/, field);
    }
  }
});

test('adjustment timestamp is a real UTC instant and publication agrees with the personal round', async () => {
  for (const changed of [{ adjustedAt: '2026-02-30T12:00:00Z' }, { adjustedAt: '2026-12-22' }, { published: true }]) {
    const client = { request: async () => Response.json({ ...detail, ...changed }) };
    await assert.rejects(api.getPersonal(client, item.ballotId, new AbortController().signal), /Dữ liệu/, JSON.stringify(changed));
  }
});
