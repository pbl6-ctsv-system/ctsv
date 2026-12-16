import assert from 'node:assert/strict';
import { registerHooks } from 'node:module';
import test, { after } from 'node:test';

const resolver = registerHooks({
  resolve(specifier, context, next) {
    const modules = ['../../../shared/api/http', './rounds', '../rounds/roundTime'];
    return next(modules.includes(specifier) ? specifier + '.ts' : specifier, context);
  },
});
after(() => resolver.deregister());

const load = () => import('../src/features/drl/api/roster.ts');
const roundId = '9007199254740993';
const path = '/api/ctsv/drl/quan-ly/dot/' + roundId + '/danh-sach-xet';
const signal = new AbortController().signal;
const meta = { moduleCode: 'DRL', scope: 'QUAN_LY', roundId };
const page = { number: 0, size: 20, totalElements: 1, totalPages: 1 };

function respond(data, headers = {}) {
  const calls = [];
  return {
    calls,
    async request(url, options) {
      calls.push({ url, ...options });
      return Response.json(data, { headers });
    },
  };
}

test('saved ballots keep bigint IDs and nullable historical labels, and reject other rounds and pages', async () => {
  const { listRoster } = await load();
  const ballot = {
    ballotId: '9223372036854775807', studentId: '5', studentCode: null, studentName: null,
    classRoundId: '1', evaluationClassId: '42', evaluationClassName: null,
    facultyId: '9', facultyName: null, allowedActions: [],
  };
  const saved = { items: [ballot], page, meta, allowedActions: [] };
  const client = respond(saved);
  assert.deepEqual(await listRoster(client, roundId, 0, signal), saved);
  assert.equal(client.calls[0].url, path + '?page=0&size=20');
  assert.equal(client.calls[0].signal, signal);
  await assert.rejects(listRoster(client, '9223372036854775808', 0, signal));
  assert.equal(client.calls.length, 1);
  for (const change of [
    { meta: { ...meta, roundId: '7' } }, { meta: { ...meta, scope: 'SINH_VIEN' } },
    { page: { ...page, number: 1 } }, { items: [{ ...ballot, studentId: 5 }] }, { allowedActions: ['create'] },
  ]) {
    await assert.rejects(listRoster(respond({ ...saved, ...change }), roundId, 0, signal));
  }
});

const filter = { facultyId: '9', evaluationClassId: '42', cohortId: '12', curriculumType: 'CN' };

test('saved roster filters by attached class and faculty and rejects out-of-scope ballots', async () => {
  const { listRoster } = await load();
  const ballot = {
    ballotId: '15', studentId: '5', studentCode: 'SV5', studentName: 'Hà Minh Tâm',
    classRoundId: '1', evaluationClassId: '42', evaluationClassName: '23T',
    facultyId: '9', facultyName: null, allowedActions: [],
  };
  const saved = { items: [ballot], page, meta, allowedActions: [] };
  const client = respond(saved);
  const scoped = { facultyId: '9', evaluationClassId: '42', keyword: '  Hà & Tâm  ' };
  assert.deepEqual(await listRoster(client, roundId, 0, signal, scoped), saved);
  const url = new URL(client.calls[0].url, 'https://example.test');
  assert.equal(url.pathname, path);
  assert.deepEqual(Object.fromEntries(url.searchParams), { ...scoped, keyword: 'Hà & Tâm', page: '0', size: '20' });
  for (const change of [{ facultyId: '8' }, { evaluationClassId: '41' }]) {
    await assert.rejects(listRoster(client, roundId, 0, signal, { ...scoped, ...change }));
  }
  for (const invalid of [{ facultyId: '0' }, { evaluationClassId: 'x' }, { keyword: 'a'.repeat(201) }]) {
    await assert.rejects(listRoster(client, roundId, 0, signal, invalid));
  }
  assert.equal(client.calls.length, 3);
});

test('preview applies all filters and reconciles counts over all pages, including missing references', async () => {
  const { listRosterCandidates } = await load();
  const candidate = {
    ...filter, studentId: '5', studentCode: 'SV5', studentName: null, trainingClassId: null, trainingClassName: null,
    evaluationClassName: 'Lớp ghép', facultyName: null, reason: 'ACADEMIC_DATA_MISSING', allowedActions: [],
  };
  const preview = {
    items: [candidate], page: { number: 1, size: 50, totalElements: 51, totalPages: 2 }, allowedActions: ['create'],
    meta: { ...meta, countsByReason: { ELIGIBLE: 50, ACADEMIC_DATA_MISSING: 1 } },
  };
  const client = respond(preview);
  assert.deepEqual(await listRosterCandidates(client, roundId, filter, 1, signal), preview);
  const request = client.calls[0];
  assert.equal(request.signal, signal);
  const [url, query] = request.url.split('?');
  assert.equal(url, path + '/ung-vien');
  assert.deepEqual(Object.fromEntries(new URLSearchParams(query)), { ...filter, page: '1', size: '50' });
  for (const change of [
    { meta }, { meta: { ...meta, countsByReason: { ELIGIBLE: 1 } } },
    { items: [{ ...candidate, reason: 'UNAVAILABLE_FOR_ROUND' }] },
    { items: [{ ...candidate, facultyId: '8' }] }, { items: [{ ...candidate, cohortId: null }] },
    { items: [{ ...candidate, evaluationClassId: '1' }] }, { items: [{ ...candidate, curriculumType: 'KS' }] },
  ]) {
    await assert.rejects(listRosterCandidates(respond({ ...preview, ...change }), roundId, filter, 1, signal));
  }
});

test('candidate search keeps filters, trims keywords and rejects overlong terms before HTTP', async () => {
  const { listRosterCandidates } = await load();
  const client = respond({
    items: [], page: { number: 0, size: 50, totalElements: 0, totalPages: 0 },
    meta: { ...meta, countsByReason: {} }, allowedActions: [],
  });
  await listRosterCandidates(client, roundId, filter, 0, signal, '  Thảo + Dũng  ');
  const url = new URL(client.calls[0].url, 'https://example.test');
  assert.deepEqual(Object.fromEntries(url.searchParams), { ...filter, page: '0', size: '50', keyword: 'Thảo + Dũng' });
  await listRosterCandidates(client, roundId, filter, 0, signal, '   ');
  assert.equal(new URL(client.calls[1].url, 'https://example.test').searchParams.has('keyword'), false);
  await assert.rejects(listRosterCandidates(client, roundId, filter, 0, signal, 'a'.repeat(201)));
  assert.equal(client.calls.length, 2);
});

test('class overview retains all faculties, counts unresolved students and rejects overlapping selections', async () => {
  const { getRosterOverview } = await load();
  const row = {
    evaluationClassId: '42', evaluationClassName: null, facultyId: '9', facultyName: null,
    eligibleStudentIds: ['9007199254740992', '9007199254740993'], alreadyCount: 1, reviewCount: 0,
  };
  const missing = { ...row, evaluationClassId: '43', eligibleStudentIds: [], facultyId: null, alreadyCount: 0, reviewCount: 1 };
  const countsByReason = { ELIGIBLE: 2, ALREADY_IN_ROUND: 2, MANAGING_FACULTY_MISSING: 1, EVALUATION_CLASS_MISSING: 1 };
  const summary = { roundId, allowedActions: ['create'], countsByReason, classes: [row, missing] };
  const client = respond(summary);
  assert.deepEqual(await getRosterOverview(client, roundId, filter, signal), summary);
  const call = client.calls[0];
  const url = new URL(call.url, 'https://example.test');
  assert.equal(call.signal, signal);
  assert.equal(call.method, 'GET');
  assert.equal(url.pathname, path + '/tong-hop-lop');
  assert.deepEqual(Object.fromEntries(url.searchParams), { cohortId: '12', curriculumType: 'CN' });
  const empty = { roundId, allowedActions: [], classes: [], countsByReason: {} };
  assert.deepEqual(await getRosterOverview(respond(empty), roundId, {}, signal), empty);
  await assert.rejects(getRosterOverview(client, roundId, { cohortId: '0' }, signal));
  assert.equal(client.calls.length, 1);
  for (const change of [
    { roundId: '7' }, { allowedActions: ['update'] }, { allowedActions: ['create', 'create'] },
    { classes: [row, { ...missing, evaluationClassId: '42' }] },
    { classes: [{ ...row, eligibleStudentIds: ['1', '1'] }] },
    { classes: [{ ...row, eligibleStudentIds: ['1'] }, { ...row, evaluationClassId: '43', eligibleStudentIds: ['1'] }] },
    { classes: [{ ...row, evaluationClassId: null }] }, { classes: [{ ...row, facultyId: null }] },
    { classes: [{ ...row, eligibleStudentIds: ['1', 2] }] },
    { classes: [{ ...row, reviewCount: 3 }] }, { classes: [{ ...row, alreadyCount: 3 }] },
    { countsByReason: { ...countsByReason, ELIGIBLE: 3 } }, { countsByReason: { ...countsByReason, UNKNOWN: 0 } },
    { countsByReason: { ...countsByReason, ALREADY_IN_ROUND: -1 } },
  ]) {
    await assert.rejects(getRosterOverview(respond({ ...summary, ...change }), roundId, {}, signal));
  }
});

test('filter and assignment lookups keep distinct query scopes and encode the trimmed keyword', async () => {
  const { listRosterFilters, listAssignmentChoices } = await load();
  const option = { id: '42', code: null, name: 'Lớp 42', allowedActions: [] };
  const options = { items: [option], page, meta, allowedActions: [] };
  const client = respond(options);
  assert.deepEqual(await listRosterFilters(client, roundId, 'EVALUATION_CLASS', filter, 0, signal), options);
  assert.deepEqual(await listAssignmentChoices(client, roundId, 'ADVISOR', '42', '  Tâm & Hà  ', 0, signal), options);
  const [filters, choices] = client.calls.map(call => {
    assert.equal(call.signal, signal);
    assert.equal(call.method, 'GET');
    return new URL(call.url, 'https://example.test');
  });
  assert.equal(filters.pathname, path + '/bo-loc');
  assert.deepEqual(Object.fromEntries(filters.searchParams), { page: '0', size: '20', kind: 'EVALUATION_CLASS', ...filter });
  assert.equal(choices.pathname, path + '/lua-chon-phan-cong');
  assert.deepEqual(Object.fromEntries(choices.searchParams), {
    role: 'ADVISOR', scopeId: '42', keyword: 'Tâm & Hà', page: '0', size: '20',
  });
  await assert.rejects(listAssignmentChoices(client, roundId, 'LEADER', '0', '', 0, signal));
  await assert.rejects(listAssignmentChoices(client, roundId, 'LEADER', '42', 'a'.repeat(201), 0, signal));
  assert.equal(client.calls.length, 2);
  const malformed = respond({ ...options, items: [{ ...option, id: 42 }] });
  await assert.rejects(listRosterFilters(malformed, roundId, 'FACULTY', {}, 0, signal));
});

const faculty = { facultyId: '9', name: null, facultyRoundId: '27', representativeStaffId: '8' };
const group = {
  evaluationClassId: '42', name: null, facultyId: '9', classRoundId: null, leaderStudentId: null, advisorStaffId: null,
};
const selection = { mode: 'STUDENTS', studentIds: ['5', '6'] };
const check = {
  consideredCount: 2, eligibleCount: 1, skippedCount: 1, skippedByReason: { UNAVAILABLE_FOR_ROUND: 1 },
  facultyScopes: [faculty], classScopes: [group],
};

test('scope check is read-only and sends exactly the selected population in each of the three modes', async () => {
  const { checkRoster } = await load();
  for (const population of [
    selection, { mode: 'ALL_FILTERED', filter: {} },
    { mode: 'CLASSES_IN_FILTER', filter, evaluationClassIds: ['42'] },
  ]) {
    const reply = population === selection ? check : { ...check, skippedByReason: { ALREADY_IN_ROUND: 1 } };
    const client = respond(reply);
    assert.deepEqual(await checkRoster(client, roundId, population, signal), reply);
    const [call] = client.calls;
    assert.equal(call.url, path + '/kiem-tra');
    assert.equal(call.method, 'POST');
    assert.deepEqual(JSON.parse(call.body), { selection: population });
    assert.equal(call.headers['Idempotency-Key'], undefined);
    assert.equal(call.signal, signal);
  }
});

test('scope check rejects detached or duplicate scopes, inconsistent counts and invalid selection IDs', async () => {
  const { checkRoster } = await load();
  for (const change of [
    { facultyScopes: [] }, { classScopes: [group, group] }, { facultyScopes: [faculty, faculty] },
    { classScopes: [{ ...group, facultyId: '99' }] }, { classScopes: [{ ...group, advisorStaffId: 0 }] },
    { consideredCount: 3 }, { skippedByReason: { ELIGIBLE: 1 } }, { skippedByReason: {} },
  ]) {
    await assert.rejects(checkRoster(respond({ ...check, ...change }), roundId, selection, signal));
  }
  const client = respond(check);
  for (const studentIds of [[], ['0'], Array(10001).fill('1')]) {
    await assert.rejects(checkRoster(client, roundId, { mode: 'STUDENTS', studentIds }, signal));
  }
  assert.equal(client.calls.length, 0);
});

const key = '1af87f0d-a04b-49a2-acc6-ac74b9db6952';
const input = {
  selection,
  classAssignments: { 42: { leaderStudentId: '5', advisorStaffId: null } },
  facultyAssignments: { 9: { representativeStaffId: '8' } },
};
const receipt = {
  roundId, committedAt: '2026-12-16T11:00:00.123456700Z', consideredCount: 2, addedCount: 0,
  skippedCount: 2, skippedByReason: { ALREADY_IN_ROUND: 2 },
};

test('append preserves assignments, the original key and zero-add receipts on first commit and replay', async () => {
  const { addRoster } = await load();
  for (const replayed of [false, true]) {
    const client = respond(receipt, { 'Idempotency-Replayed': String(replayed) });
    assert.deepEqual(await addRoster(client, roundId, key, input, signal), { receipt, replayed });
    assert.equal(client.calls.length, 1);
    const [call] = client.calls;
    assert.equal(call.url, path);
    assert.equal(call.method, 'POST');
    assert.equal(call.signal, signal);
    assert.equal(call.headers['Idempotency-Key'], key);
    assert.deepEqual(JSON.parse(call.body), input);
  }
});

test('receipt lookup uses GET with the key only in the header and never retries a failed write', async () => {
  const { addRoster, getRosterReceipt } = await load();
  const client = respond(receipt);
  assert.deepEqual(await getRosterReceipt(client, roundId, key, signal), receipt);
  const [call] = client.calls;
  assert.equal(call.url, path + '/bien-nhan');
  assert.equal(call.method, 'GET');
  assert.equal(call.headers['Idempotency-Key'], key);
  assert.equal(call.signal, signal);
  assert.equal(call.body, undefined);
  const failure = new Error('Không nhận được phản hồi');
  let attempts = 0;
  const offline = { async request() {
    attempts++;
    throw failure;
  } };
  await assert.rejects(addRoster(offline, roundId, key, input), error => error === failure);
  assert.equal(attempts, 1);
});

test('unverified receipts, missing replay headers and malformed keys cannot signal a successful append', async () => {
  const { addRoster, getRosterReceipt } = await load();
  const client = respond(receipt);
  await assert.rejects(addRoster(client, roundId, key, input));
  await assert.rejects(getRosterReceipt(client, roundId, '', signal));
  await assert.rejects(addRoster(client, roundId, key.toUpperCase(), input));
  assert.equal(client.calls.length, 1);
  for (const change of [
    { roundId: '7' }, { committedAt: '2026-02-30T00:00:00Z' }, { addedCount: 2 },
    { skippedByReason: { ALREADY_IN_ROUND: -1 } }, { skippedByReason: { UNKNOWN: 2 } },
  ]) {
    const malformed = respond({ ...receipt, ...change }, { 'Idempotency-Replayed': 'false' });
    await assert.rejects(addRoster(malformed, roundId, key, input));
    await assert.rejects(getRosterReceipt(malformed, roundId, key, signal));
  }
});

test('a scope check must match the requested students, classes and faculty even when totals are plausible', async () => {
  const { checkRoster } = await load();
  const reply = { ...check, skippedByReason: { ALREADY_IN_ROUND: 1 } };
  for (const population of [
    { mode: 'STUDENTS', studentIds: ['5', '5'] },
    { mode: 'CLASSES_IN_FILTER', filter: {}, evaluationClassIds: ['41'] },
    { mode: 'ALL_FILTERED', filter: { facultyId: '10' } },
    { mode: 'ALL_FILTERED', filter: { evaluationClassId: '41' } },
  ]) {
    await assert.rejects(checkRoster(respond(reply), roundId, population, signal));
  }
  const all = { mode: 'ALL_FILTERED', filter: {} };
  await assert.rejects(checkRoster(respond(check), roundId, all, signal));
  const empty = { consideredCount: 0, eligibleCount: 0, skippedCount: 0, skippedByReason: {}, classScopes: [], facultyScopes: [] };
  assert.deepEqual(await checkRoster(respond(empty), roundId, all, signal), empty);
});
