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

const load = () => import('../src/features/drl/api/assignments.ts');
const roundId = '9007199254740993';
const path = '/api/ctsv/drl/quan-ly/dot/' + roundId;
const signal = new AbortController().signal;
const person = { id: '23', code: null, name: 'Nguyễn An', allowedActions: [] };
const position = { assigned: person, suggested: null, issue: null, blockedBy: null, allowedActions: ['update'] };
const faculty = {
  roundId, status: 'DRAFT', facultyRoundId: '2', facultyId: '70', name: null,
  representative: position, allowedActions: ['update'],
};
const group = {
  roundId, status: 'DRAFT', classRoundId: '10', facultyRoundId: '2', evaluationClassId: '62',
  name: '22T1', ballotCount: 12, advisorConfirmed: false, advisorConfirmedAt: null,
  leader: { ...position, assigned: null, suggested: person, issue: 'MISSING' },
  advisor: position, allowedActions: ['update'],
};
const overview = { roundId, status: 'DRAFT', ballotCount: 12, facultyScopes: [faculty], classScopes: [group], allowedActions: [] };

function respond(data, etag, status = 200) {
  const calls = [];
  return {
    calls,
    async request(url, options) {
      calls.push({ url, ...options });
      return Response.json(data, { headers: etag ? { ETag: etag } : {}, status });
    },
  };
}

test('overview keeps unsaved suggestions distinct and rejects detached, unordered or inconsistent scopes', async () => {
  const { getAssignments } = await load();
  const client = respond(overview, '"overview"');
  assert.deepEqual(await getAssignments(client, roundId, signal), { data: overview, etag: '"overview"' });
  assert.equal(client.calls[0].url, path + '/phan-cong');
  assert.equal(client.calls[0].signal, signal);
  assert.equal(client.calls[0].method, 'GET');
  for (const change of [
    { roundId: '1' }, { ballotCount: 0 }, { facultyScopes: [] }, { facultyScopes: [faculty, faculty] },
    { classScopes: [group, { ...group, classRoundId: '9' }], ballotCount: 24 },
    { classScopes: [{ ...group, roundId: '2' }] }, { classScopes: [{ ...group, status: 'OPEN' }] },
    { allowedActions: ['open'] },
  ]) {
    await assert.rejects(getAssignments(respond({ ...overview, ...change }, '"overview"'), roundId, signal));
  }
  await assert.rejects(getAssignments(respond(overview, 'W/"weak"'), roundId, signal));
  const ready = { ...overview, classScopes: [{ ...group, leader: position }], allowedActions: ['open'] };
  assert.deepEqual((await getAssignments(respond(ready, '"ok"'), roundId, signal)).data, ready);
});

test('detail uses the round scope ID, preserves signed positions and accepts read-only historical identities', async () => {
  const { getAssignment } = await load();
  const ref = { kind: 'class', id: '10' };
  const blocked = { ...position, blockedBy: 'SIGNED', issue: 'INVALID', allowedActions: [] };
  const active = { ...group, status: 'OPEN', leader: blocked, advisor: { ...position, allowedActions: ['reassign'] },
    allowedActions: ['reassign'] };
  const client = respond(active, '"class"');
  assert.deepEqual(await getAssignment(client, roundId, ref, signal), { data: active, etag: '"class"' });
  assert.equal(client.calls[0].url, path + '/phan-cong/lop/10');
  assert.equal(client.calls[0].signal, signal);
  await assert.rejects(getAssignment(respond(active), roundId, ref, signal));
  for (const change of [
    { classRoundId: '62' }, { roundId: '3' }, { leader: { ...blocked, allowedActions: ['reassign'] } },
    { leader: { ...blocked, blockedBy: 'PENDING_SAVE' } }, { leader: { ...blocked, suggested: person } },
  ]) {
    await assert.rejects(getAssignment(respond({ ...active, ...change }, '"tag"'), roundId, ref, signal));
  }
  const published = { ...faculty, status: 'PUBLISHED', allowedActions: [],
    representative: { ...position, allowedActions: [], assigned: { ...person, name: null } } };
  const history = respond(published);
  const facultyRef = { kind: 'faculty', id: '2' };
  assert.deepEqual(await getAssignment(history, roundId, facultyRef, signal), { data: published, etag: null });
  assert.equal(history.calls[0].url, path + '/phan-cong/khoa/2');
  await assert.rejects(getAssignment(respond({ ...published, representative: position }), roundId, facultyRef, signal));
  await assert.rejects(getAssignment(respond(faculty, '"tag"'), roundId, ref, signal));
});

test('search binds results to the role and exactly one scope, paginates and trims before checking UTF-16 length', async () => {
  const { listPeople } = await load();
  const page = { number: 1, size: 20, totalElements: 21, totalPages: 2 };
  const meta = { moduleCode: 'DRL', scope: 'QUAN_LY', roundId, role: 'LEADER', classRoundId: '10' };
  const options = { items: [person], page, meta, allowedActions: [] };
  const client = respond(options);
  assert.deepEqual(await listPeople(client, roundId, 'LEADER', '10', '  Hà & An ', 1, signal), options);
  const [call] = client.calls;
  assert.equal(call.signal, signal);
  const url = new URL(call.url, 'https://example.test');
  assert.equal(url.pathname, path + '/phan-cong/lua-chon');
  assert.deepEqual(Object.fromEntries(url.searchParams), {
    role: 'LEADER', classRoundId: '10', keyword: 'Hà & An', page: '1', size: '20',
  });
  await assert.rejects(listPeople(client, roundId, 'LEADER', '10', '😀'.repeat(101), 1, signal));
  assert.equal(client.calls.length, 1);
  for (const change of [
    { meta: { ...meta, role: 'ADVISOR' } }, { meta: { ...meta, classRoundId: '62' } },
    { meta: { ...meta, facultyRoundId: '2' } }, { page: { ...page, number: 0 } },
    { allowedActions: ['update'] }, { items: [{ ...person, allowedActions: ['update'] }] },
  ]) {
    await assert.rejects(listPeople(respond({ ...options, ...change }), roundId, 'LEADER', '10', '', 1, signal));
  }
  const representative = respond({ ...options, meta: {
    moduleCode: 'DRL', scope: 'QUAN_LY', roundId, role: 'REPRESENTATIVE', facultyRoundId: '2',
  } });
  await listPeople(representative, roundId, 'REPRESENTATIVE', '2', '', 1, signal);
  assert.deepEqual(Object.fromEntries(new URLSearchParams(representative.calls[0].url.split('?')[1])), {
    role: 'REPRESENTATIVE', facultyRoundId: '2', page: '1', size: '20',
  });
});

test('both PUTs bind the original detail tag to explicit IDs, preserve nulls and verify the saved scope and person', async () => {
  const { saveClassAssignment, saveFacultyAssignment } = await load();
  const input = { leaderStudentId: null, advisorStaffId: '23' };
  const client = respond(group, '"new"');
  assert.deepEqual(await saveClassAssignment(client, roundId, '10', '"class"', input), { data: group, etag: '"new"' });
  const [call] = client.calls;
  assert.equal(call.url, path + '/phan-cong/lop/10');
  assert.equal(call.method, 'PUT');
  assert.equal(call.headers['If-Match'], '"class"');
  assert.equal(call.headers['Idempotency-Key'], undefined);
  assert.deepEqual(JSON.parse(call.body), input);
  await assert.rejects(saveClassAssignment(client, roundId, '10', 'W/"bad"', input));
  await assert.rejects(saveClassAssignment(client, roundId, '10', '"class"', { advisorStaffId: '23' }));
  assert.equal(client.calls.length, 1);
  for (const reply of [
    respond(group), respond(group, '"class"'), respond(group, '"new"', 201),
    respond({ ...group, classRoundId: '11' }, '"new"'), respond({ ...group, leader: position }, '"new"'),
  ]) {
    await assert.rejects(saveClassAssignment(reply, roundId, '10', '"class"', input));
    assert.equal(reply.calls.length, 1);
  }
  const saved = { ...faculty, status: 'OPEN', allowedActions: ['reassign'],
    representative: { ...position, allowedActions: ['reassign'] } };
  const change = { representativeStaffId: '23', reason: 'Nhận nhiệm vụ mới' };
  const other = respond(saved, '"after"');
  assert.deepEqual(await saveFacultyAssignment(other, roundId, '2', '"faculty"', change), { data: saved, etag: '"after"' });
  assert.equal(other.calls[0].url, path + '/phan-cong/khoa/2');
  assert.equal(other.calls[0].method, 'PUT');
  assert.equal(other.calls[0].headers['If-Match'], '"faculty"');
  assert.deepEqual(JSON.parse(other.calls[0].body), change);
  await assert.rejects(saveFacultyAssignment(other, roundId, '2', '"faculty"', { ...change, representativeStaffId: '7' }));
});

test('open sends no body or idempotency key and accepts only a tagged OPEN detail for the same round', async () => {
  const { openRound } = await load();
  const detail = {
    roundId, roundCode: 'A', title: 'Đợt A', semesterId: '8', formVersionId: '3', status: 'OPEN',
    schedule: { selfStartAt: '2026-11-01T00:00:00Z', commonSelfDeadline: '2026-11-02T00:00:00Z',
      classStartAt: '2026-11-03T00:00:00Z', classDeadline: '2026-11-04T00:00:00Z' },
    allowedActions: ['update'],
  };
  const client = respond(detail, '"detail"');
  assert.deepEqual(await openRound(client, roundId, '"overview"'), { data: detail, etag: '"detail"' });
  assert.equal(client.calls.length, 1);
  const [call] = client.calls;
  assert.equal(call.method, 'POST');
  assert.equal(call.url, path + '/mo');
  assert.equal(call.body, undefined);
  assert.deepEqual(call.headers, { 'If-Match': '"overview"' });
  for (const reply of [
    respond(detail), respond({ ...detail, roundId: '1' }, '"tag"'), respond({ ...detail, status: 'DRAFT' }, '"tag"'),
    respond({ ...detail, schedule: {} }, '"tag"'), respond(detail, '"tag"', 201),
  ]) {
    await assert.rejects(openRound(reply, roundId, '"overview"'));
    assert.equal(reply.calls.length, 1);
  }
  let attempts = 0;
  const error = new Error('Mất phản hồi');
  const offline = { async request() { attempts++; throw error; } };
  await assert.rejects(openRound(offline, roundId, '"overview"'), failure => failure === error);
  assert.equal(attempts, 1);
});
