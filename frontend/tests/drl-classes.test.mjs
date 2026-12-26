import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';
const api = await importTs('../src/features/drl/api/classes.ts');
const display = await importTs('../src/features/drl/shared/display.ts');
const model = await importTs('../src/features/drl/classes/classModel.ts');
const { work } = await importTs('../src/features/drl/classes/advisorModel.ts');
const context = {
  classRoundId: '81', roundId: '61', semesterId: '2510', classId: '21', facultyId: '9', classCode: '25T1', className: '25T1', facultyName: null, semesterName: null,
  roundCode: 'DRL', roundName: 'Đợt thử nghiệm', roundStatus: 'OPEN', classLeaderName: null, advisorName: null,
  selfStartAt: '2026-12-01T00:00:00Z', commonSelfDeadline: '2026-12-20T00:00:00Z', classStartAt: '2026-12-21T00:00:00Z', classDeadline: '2026-12-28T00:00:00Z', classLockedAt: null,
  advisorConfirmed: false, advisorConfirmedAt: null,
  studentCount: 2, selfConfirmedCount: 1, classScoredCount: 0, expiredUnconfirmedCount: 1, completedCount: 0, blockerCount: 1, scoreVisible: true, lockOverviewAvailable: true, serverTime: '2026-12-21T00:00:00Z', allowedActions: [],
};
const ballot = { ballotId: '71', classRoundId: '81', studentId: '51', studentName: 'Sinh viên thử nghiệm', studentCode: '00123', selfConfirmed: true,
  selfConfirmedAt: '2026-12-20T00:00:00Z', effectiveSelfDeadline: context.commonSelfDeadline, extendedDeadline: false,
  officeTotal: null, finalScore: null, classRating: null, finalRating: null, published: false,
  selfTotal: '4.0', classScored: false, classScoredAt: null, classTotal: null, lockedClassTotal: null, lockedClassScoreSource: null, blockingReasons: ['CLASS_SCORE_MISSING'], allowedActions: ['update'] };
const form = { formVersionId: '91', formCode: 'TEST', formVersion: 1, title: 'Mẫu kiểm thử', maxScore: '5.0', generalInstructions: null, baseFormVersionId: null, baseFormVersion: null,
  groups: [{ groupId: '11', name: 'Nhóm I', maxScore: '5.0', displayOrder: 1, criteria: [
    { criterionId: '101', criterionCode: 'A', kind: 'SCORING', content: 'Tiêu chí A', outlineLabel: '1', displayOrder: 1, maxScore: '5.0', parentCriterionId: null },
    { criterionId: '102', criterionCode: 'B', kind: 'SCORING', content: 'Tiêu chí B', outlineLabel: '2', displayOrder: 2, maxScore: '5.0', parentCriterionId: null },
  ] }], ratingThresholds: [{ minScore: '0.0', label: 'Đạt' }] };
const detail = { ...ballot, classContext: context, form, scores: [{ criterionId: '101', selfScore: '2.0', classScore: null }, { criterionId: '102', selfScore: '2.0', classScore: null }], serverTime: context.serverTime };
const client = data => ({ request: async () => new Response(JSON.stringify(data), { headers: { 'Content-Type': 'application/json' } }) });
const signal = () => new AbortController().signal;
const collection = items => ({ items, page: { number: 0, size: 20, totalElements: items.length, totalPages: items.length ? 1 : 0 }, allowedActions: [], meta: { moduleCode: 'DRL', scope: 'LOP' } });
test('class dates use Vietnam time across midnight and do not retain a previously formatted value', () => {
  assert.equal(model.classDate('2026-12-31T16:59:00Z'), '23:59 31/12/26');
  assert.equal(model.classDate('2026-12-31T17:00:00Z'), '00:00 1/1/27');
  assert.equal(model.classDate('2026-12-31T16:59:00Z'), '23:59 31/12/26');
});

test('only an editable untouched class ballot gets suggestions from confirmed personal scores', () => {
  assert.deepEqual(model.initialClassScores(detail), { 101: '2,0', 102: '2,0' });
  assert.deepEqual(model.initialClassScores({ ...detail, allowedActions: [] }), { 101: '', 102: '' });
  assert.deepEqual(model.initialClassScores({ ...detail, selfConfirmed: false }), { 101: '', 102: '' });
  assert.deepEqual(model.initialClassScores({ ...detail, classScored: true, scores: detail.scores.map(row => ({ ...row, classScore: '0.0' })) }), { 101: '0,0', 102: '0,0' });
});
test('class payload preserves original decimals, sends null blanks, and never sends personal scores', () => {
  assert.deepEqual(model.prepareClassScores(form, { 101: '2,35', 102: '' }), { errors: [], body: { scores: [{ criterionId: '101', classScore: '2.35' }, { criterionId: '102', classScore: null }] } });
  assert.equal(model.prepareClassScores(form, { 101: '2.300' }).body, undefined);
  assert.equal(model.prepareClassScores(form, { 101: '3', 102: '3' }).errors[0].groupId, '11');
});
test('class write includes start, excludes exact deadline, confirmed owner and allowed action are required', () => {
  assert.equal(model.classWritable(detail, Date.parse(context.classStartAt)), true);
  assert.equal(model.classWritable(detail, Date.parse(context.classDeadline)), false);
  assert.equal(model.classWritable({ ...detail, selfConfirmed: false }, Date.parse(context.classStartAt)), false);
  assert.equal(model.classWritable({ ...detail, allowedActions: [] }, Date.parse(context.classStartAt)), false);
  assert.equal(model.classWritable({ ...detail, classContext: { ...context, classLockedAt: context.classStartAt } }, Date.parse(context.classStartAt)), false);
});
test('class lists use lifecycle and proper class namespace without per-ballot reads', async () => {
  const calls = [];
  const result = await api.listClasses({ request: async path => { calls.push(path); return new Response(JSON.stringify(collection([context]))); } }, 'ACTIVE', 0, 20, signal());
  assert.equal(result.items[0].classRoundId, '81');
  assert.equal(calls.length, 1);
  assert.match(calls[0], /^\/api\/ctsv\/drl\/lop\/lop-dot\?/);
  assert.match(calls[0], /roundLifecycle=ACTIVE/);
  await assert.rejects(api.listClasses(client(collection([context])), 'HISTORY', 0, 20, signal()));
});
test('list and detail adapters reject a different class or ballot and invalid decimal trees', async () => {
  assert.equal((await api.getClass(client(context), '81', signal())).classRoundId, '81');
  assert.equal((await api.getClassBallot(client(detail), '81', '71', signal())).studentCode, '00123');
  for (const changed of [{ ...detail, ballotId: '72' }, { ...detail, classRoundId: '82' }, { ...detail, form: { ...form, maxScore: 'bad' } },
    { ...detail, scores: [...detail.scores, detail.scores[0]] }, { ...detail, scores: [{ ...detail.scores[0], classScore: '2.35' }, detail.scores[1]] }]) {
    await assert.rejects(api.getClassBallot(client(changed), '81', '71', signal()));
  }
});
test('unconfirmed personal cells and prewindow class counters cannot cross the read adapter', async () => {
  await assert.rejects(api.getClassBallot(client({ ...detail, selfConfirmed: false }), '81', '71', signal()));
  await assert.rejects(api.getClass(client({ ...context, scoreVisible: false }), '81', signal()));
  const hidden = { ...context, scoreVisible: false, classScoredCount: null, expiredUnconfirmedCount: null, completedCount: null, blockerCount: null, lockOverviewAvailable: false };
  assert.equal((await api.getClass(client(hidden), '81', signal())).scoreVisible, false);
});
test('blocker list preserves full page counts and explicit status without score sorting', async () => {
  let requested;
  const result = await api.listClassBallots({ request: async path => { requested = path; return new Response(JSON.stringify(collection([ballot]))); } }, '81', 'BLOCKING', '00123', 0, 20, signal());
  assert.equal(result.page.totalElements, 1);
  assert.match(requested, /status=BLOCKING/);
  assert.match(requested, /keyword=00123/);
  assert.ok(!requested.includes('sort='));
  await assert.rejects(api.listClassBallots(client(collection([{ ...ballot, classRoundId: '82' }])), '81', 'ALL', '', 0, 20, signal()));
});
test('class score and close writes use empty 204 and no version or idempotency header', async () => {
  const calls = [];
  const writer = { request: async (path, options) => { calls.push({ path, options }); return new Response(null, { status: 204 }); } };
  const payload = { scores: [{ criterionId: '101', classScore: null }, { criterionId: '102', classScore: '2.35' }] };
  await api.saveClassBallot(writer, '81', '71', payload); await api.closeClass(writer, '81');
  assert.equal(calls[0].options.method, 'PUT'); assert.equal(calls[1].options.method, 'POST');
  assert.deepEqual(JSON.parse(calls[0].options.body), payload); assert.equal(calls[1].options.body, undefined);
  for (const call of calls) { assert.equal(call.options.headers['If-Match'], undefined); assert.equal(call.options.headers['Idempotency-Key'], undefined); }
});
test('a normalized saved zero remains distinguishable from no class score and from no self assessment', () => {
  assert.equal(display.scoreText('0.0'), '0,0'); assert.equal(display.scoreText(null), '—');
  assert.equal(display.classSourceLabel('LT_CHAM'), 'LT chấm'); assert.equal(display.classSourceLabel('KHONG_TU_DANH_GIA'), 'Không tự đánh giá');
});

test('class results distinguish a zero adjustment from null and reject invalid or missing projections', async () => {
  const adjusted = { ...detail, classTotal: '4.0', officeTotal: '0.0', finalScore: '0.0', classRating: 'Khá', finalRating: null };
  assert.equal((await api.getClassBallot(client(adjusted), '81', '71', signal())).officeTotal, '0.0');
  for (const [field, invalid] of Object.entries({ officeTotal: 0, finalScore: '2.35', classRating: 3, finalRating: {}, published: 'false' })) {
    for (const value of [invalid, undefined]) {
      const changed = { ...adjusted, [field]: value };
      await assert.rejects(api.getClassBallot(client(changed), '81', '71', signal()), /Dữ liệu phiếu lớp/, field);
      await assert.rejects(api.listClassBallots(client(collection([changed])), '81', 'ALL', '', 0, 20, signal()), /Dữ liệu lớp/, field);
    }
  }
  for (const changed of [{ advisorConfirmed: 'true' }, { advisorConfirmedAt: 'not-a-date' }, { advisorConfirmedAt: '2026-02-30T12:00:00Z' }, { advisorConfirmedAt: '2026-12-22' }]) {
    await assert.rejects(api.getClass(client({ ...context, ...changed }), '81', signal()), /Dữ liệu/, JSON.stringify(changed));
  }
});

test('Lớp trưởng theo dõi đúng vị trí ký kể cả khi GVCN đã ký trước', () => {
  const handover = { dossierCreatedAt: context.serverTime, advisorMinutes:'SIGNED', advisorSummary:'SIGNED',
    leaderMinutes:'SIGNED', leaderSummary:'PREPARED' };
  const row = { ...context, readRoles:['lop_truong'], classLockedAt:context.serverTime, advisorConfirmed:true, handover };
  assert.equal(work(row).label,'Còn Bảng tổng hợp cần ký');
  handover.leaderSummary='PENDING_SAVE';
  assert.equal(work(row).label,'Chờ lưu bản ký');
  handover.leaderSummary='SIGNED';
  row.advisorConfirmed=false;
  assert.equal(work(row).label,'Chờ GVCN ký');
  handover.submittedAt=context.serverTime;
  assert.equal(work(row).label,'Đã chuyển Khoa');
});

test('class labels prefer names and fall back to the code', () => {
  assert.equal(display.classLabel({ className: ' 21T1 ', classCode: '1022' }), '21T1');
  assert.equal(display.classLabel({ className: 'Lớp 1022', classCode: '1022' }), 'Lớp 1022');
  assert.equal(display.progressClassLabel({ className: 'Lớp 1022', classCode: '1022' }), '1022');
  assert.equal(display.classLabel({ className: null, classCode: null }), 'Lớp đánh giá');
});
