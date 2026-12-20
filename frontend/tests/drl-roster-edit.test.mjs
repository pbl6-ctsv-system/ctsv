import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();
const api = await import('../src/features/drl/api/roster.ts');
const errors = await import('../src/features/drl/roster/rosterErrors.ts');
resolver.deregister();

const base = '/api/ctsv/drl/quan-ly/dot/19/danh-sach-xet';
const signal = new AbortController().signal;
const changeToken = '0123456789abcdef'.repeat(4);
const group = {
  evaluationClassId: '105', evaluationClassName: '22T2',
  facultyId: '10', facultyName: 'Khoa CNTT', classType: 'COMBINED',
  cohortId: '6', cohortCode: '22', curriculumType: 'CN',
  studentIds: ['9007199254740993'], ballotIds: ['701'],
};

test('roster reads saved IDs and corresponding ballots independently from eligible candidates', async () => {
  const client = {
    async request(path) {
      if (path === `${base}/tong-hop`) {
        return Response.json({ roundId: '19', groups: [group] });
      }
      assert.equal(path, `${base}/tong-hop-lop?compact=true`);
      return Response.json({
        roundId: '19', groups: [{ ...group, studentIds: ['4001'], ballotIds: [] }],
      });
    },
  };
  const saved = await api.getSavedRosterSummary(client, '19', signal);
  assert.deepEqual(saved, { roundId: '19', groups: [group] });
  assert.equal(saved.groups[0].studentIds[0], '9007199254740993');
  assert.deepEqual(saved.groups[0].ballotIds, ['701']);
  const candidates = await api.getCandidateRosterSummary(client, '19', signal);
  assert.deepEqual(candidates.groups[0].studentIds, ['4001']);
  assert.deepEqual(candidates.groups[0].ballotIds, []);
  for (const invalid of [
    { roundId: '21', groups: [group] },
    { roundId: '19', groups: [{ ...group, ballotIds: [] }] },
    { roundId: '19', groups: [{ ...group, studentIds: [4001] }] },
    { roundId: '19', groups: [group, { ...group, ballotIds: ['702'] }] },
  ]) {
    await assert.rejects(api.getSavedRosterSummary({ request: async () => Response.json(invalid) }, '19', signal));
  }
});

test('saved row can show confirmation, original class and cohort, without accepting malformed status', async () => {
  const response = confirmed => ({
    request: async () => Response.json({
      items: [{
        studentId: '1', studentCode: '022001', studentName: 'Lê An', ballotId: '701',
        classRoundId: '41', evaluationClassId: '105', evaluationClassName: '22T2',
        facultyId: '10', facultyName: 'Khoa CNTT', allowedActions: [],
        classType: 'COMBINED', trainingClassName: '22T3', cohortCode: '22', curriculumType: 'CN', confirmed,
      }],
      page: { number: 0, size: 15, totalElements: 1, totalPages: 1 },
      meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: '19' }, allowedActions: [],
    }),
  });
  const page = { page: 0, size: 15 };
  const saved = await api.listSavedRoster(response(false), '19', page, signal);
  assert.equal(saved.items[0].confirmed, false);
  assert.equal(saved.items[0].trainingClassName, '22T3');
  await assert.rejects(api.listSavedRoster(response('false'), '19', page, signal));
  let url;
  await api.listSavedRoster({
    request: async path => { url = new URL(path, 'https://ctsv.local'); return response(true).request(); },
  }, '19', { ...page, keyword: 'An', studentOnly: true }, signal);
  assert.equal(url.searchParams.get('studentOnly'), 'true');
});

test('clear roster sends only IDs to preview and confirms its impact without a reason or If-Match', async () => {
  const calls = [];
  const edit = { addStudentIds: [], removeBallotIds: ['701'] };
  const key = '337b8e85-3915-4a48-8d2c-a2d885f6f744';
  const client = {
    async request(path, init) {
      calls.push({ path, method: init.method, headers: init.headers, body: init.body && JSON.parse(init.body) });
      if (path === `${base}/kiem-tra`) {
        return Response.json({
          addedCount: 0, removedCount: 1, studentCount: 0, facultyCount: 0, classCount: 0,
          removedClasses: [{ id: '105', name: '22T2' }], removedFaculties: [{ id: '10', name: 'CNTT' }],
          changeToken,
        });
      }
      return Response.json({
        roundId: '19', committedAt: '2026-12-19T03:00:00Z', consideredCount: 1,
        addedCount: 0, removedCount: 1, firstSave: false, skippedCount: 0, skippedByReason: {},
      }, { headers: { 'Idempotency-Replayed': 'false' } });
    },
  };
  const checked = await api.checkRosterEdit(client, '19', edit, signal);
  assert.equal(checked.studentCount, 0);
  assert.equal(checked.removedClasses[0].name, '22T2');
  assert.equal(calls[0].headers['If-Match'], undefined);
  assert.deepEqual(calls[0].body, edit);
  const { receipt } = await api.commitRosterEdit(client, '19', key, edit, checked.changeToken);
  assert.equal(calls[1].path, base);
  assert.equal(calls[1].method, 'PATCH');
  assert.equal(calls[1].headers['If-Match'], undefined);
  assert.equal(calls[1].headers['Idempotency-Key'], key);
  assert.deepEqual(calls[1].body, { ...edit, changeToken });
  assert.equal(receipt.removedCount, 1);
  const replay = await api.getRosterReceipt(client, '19', key, signal, 'EDIT_DRAFT');
  assert.equal(calls[2].path, `${base}/bien-nhan?operation=EDIT_DRAFT`);
  assert.equal(calls[2].headers['Idempotency-Key'], key);
  assert.deepEqual(replay, receipt);
  await assert.rejects(api.commitRosterEdit(client, '19', key, edit, 'W/"reviewed"'));
  assert.equal(calls.length, 3);
});

test('a changed impact is a known conflict, never a lost reply to replay', async () => {
  const { ApiError } = await import('../src/shared/auth/auth-client.mjs');
  const error = errors.parseRosterWriteError(new ApiError(409, 'DRL_ROSTER_SCOPE_CHANGED', []));
  assert.equal(error.uncertain, false);
  assert.equal(error.scopeChanged, true);
  assert.match(error.message, /kiểm tra lại/i);
  const detail = 'Không thể gỡ Khoa vì có lớp đã phát sinh nghiệp vụ.';
  const failure = new ApiError(409, 'DRL_CLASS_RESULT_LOCKED', [], { detail });
  assert.equal(errors.rosterErrorMessage(failure), detail);
});

test('legacy receipt accepts only seven-digit SQL precision padded to nine UTC digits by Instant', async () => {
  const fetch = committedAt => api.getRosterReceipt({
    request: async () => Response.json({
      roundId: '19', committedAt, consideredCount: 1, addedCount: 1, skippedCount: 0, skippedByReason: {},
    }),
  }, '19', '337b8e85-3915-4a48-8d2c-a2d885f6f744', signal);
  for (const date of ['2026-12-19T03:00:00.123456700Z', '2026-12-19T03:00:00.1234567Z']) {
    assert.equal((await fetch(date)).committedAt, date);
  }
  for (const date of [
    '2026-12-19T03:00:00.123456701Z', '2026-12-19T03:00:00.12345670Z',
    '2026-02-30T03:00:00.123456700Z', '2026-12-19T25:00:00.123456700Z',
    '2026-12-19T03:00:00.1234567000Z', 123456700,
  ]) await assert.rejects(fetch(date), /Biên nhận/);
});

test('an edit rejected after the round opened asks the operator to refresh the round', async () => {
  const { ApiError } = await import('../src/shared/auth/auth-client.mjs');
  const conflict = errors.parseRosterWriteError(new ApiError(409, 'DRL_ROUND_CHANGE_FORBIDDEN', []));
  assert.equal(conflict.uncertain, false);
  assert.match(conflict.message, /tải lại thông tin đợt/i);
  assert.match(conflict.message, /bỏ.*chưa lưu/i);
});

test('edit skips students already attached and counts them alongside actual additions and removals', async () => {
  const edit = { addStudentIds: ['81', '82'], removeBallotIds: ['701'], reason: '  Sai lớp  ' };
  const key = '337b8e85-3915-4a48-8d2c-a2d885f6f744';
  const receipt = {
    roundId: '19', committedAt: '2026-12-19T03:00:00Z', consideredCount: 3,
    addedCount: 1, removedCount: 1, skippedCount: 1, skippedByReason: { ALREADY_IN_ROUND: 1 }, firstSave: false,
  };
  const client = { request: async (path, init) => {
    const body = JSON.parse(init.body);
    if (path === base + '/kiem-tra') {
      assert.deepEqual(body, { addStudentIds: ['81', '82'], removeBallotIds: ['701'] });
      return Response.json({ addedCount: 1, removedCount: 1, studentCount: 4, classCount: 2, facultyCount: 1,
        removedClasses: [], removedFaculties: [], changeToken });
    }
    assert.deepEqual(body, { ...edit, reason: 'Sai lớp', changeToken });
    return Response.json(receipt, { headers: { 'Idempotency-Replayed': 'false' } });
  } };
  const preview = await api.checkRosterEdit(client, '19', edit, signal);
  assert.equal(preview.addedCount, 1);
  const saved = await api.commitRosterEdit(client, '19', key, edit, preview.changeToken);
  assert.deepEqual(saved.receipt, receipt);
  for (const invalid of [{ consideredCount: 2 }, { skippedByReason: { UNAVAILABLE_FOR_ROUND: 1 } }]) {
    await assert.rejects(api.getRosterReceipt({ request: async () => Response.json({ ...receipt, ...invalid }) },
      '19', key, signal, 'EDIT_DRAFT'), /Biên nhận/);
  }
});

test('a partial or mismatched edit preview cannot authorize an unreviewed removal', async () => {
  const edit = { addStudentIds: ['81'], removeBallotIds: ['701'] };
  for (const invalid of [{ addedCount: 2 }, { removedCount: 0 }, { changeToken: undefined }, { changeToken: 'a'.repeat(63) }]) {
    const client = { request: async () => Response.json({
      addedCount: 1, removedCount: 1, studentCount: 1, classCount: 1, facultyCount: 1,
      removedClasses: [], removedFaculties: [], changeToken, ...invalid,
    }) };
    await assert.rejects(api.checkRosterEdit(client, '19', edit, signal), /thay đổi|không hợp lệ/);
  }
});

test('empty edits, over-limit selections and too-short reasons never leave the browser', async () => {
  let calls = 0;
  const client = { request: async () => { calls++; return Response.json({}); } };
  for (const edit of [
    { addStudentIds: [], removeBallotIds: [] },
    { addStudentIds: [], removeBallotIds: Array.from({ length: 20_001 }, (_, i) => String(i + 1)) },
    { addStudentIds: [], removeBallotIds: ['701'], reason: ' a  ' },
  ]) {
    await assert.rejects(api.checkRosterEdit(client, '19', edit, signal));
  }
  assert.equal(calls, 0);
});

test('OPEN preview carries explicit per-role source suggestions and rejects malformed options', async () => {
  const option = { id: '71', name: 'Lê An', code: 'CB71', description: 'Khoa Điện', allowedActions: [] };
  const preview = {
    consideredCount: 1, eligibleCount: 1, skippedCount: 0, skippedByReason: {},
    facultyScopes: [{ facultyId: '10', name: 'CNTT', facultyRoundId: null, representativeStaffId: null,
      suggestedRepresentative: option }],
    classScopes: [{ evaluationClassId: '105', name: '22T2', facultyId: '10', classRoundId: null,
      leaderStudentId: null, advisorStaffId: null, suggestedLeader: null, suggestedAdvisor: option }],
  };
  const fetch = () => api.checkSelection({ request: async () => Response.json(preview) },
    '19', { mode: 'STUDENTS', studentIds: ['1'] }, signal);
  const data = await fetch();
  assert.equal(data.classScopes[0].suggestedAdvisor.description, 'Khoa Điện');
  assert.equal(data.facultyScopes[0].suggestedRepresentative.id, '71');
  preview.classScopes[0].suggestedLeader = { ...option, id: 71 };
  await assert.rejects(fetch());
  preview.classScopes[0].suggestedLeader = null;
  preview.facultyScopes[0].suggestedRepresentative = { ...option, description: 1 };
  await assert.rejects(fetch());
});
