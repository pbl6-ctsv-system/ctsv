import assert from 'node:assert/strict';
import test from 'node:test';
import { ApiError } from '../src/shared/auth/auth-client.mjs';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();
const rosterApi = await import('../src/features/drl/api/roster.ts');
const selection = await import('../src/features/drl/roster/selection.ts');
const errors = await import('../src/features/drl/roster/rosterErrors.ts');
resolver.deregister();

const ROUND_ID = '9007199254740993';
const BASE = `/api/ctsv/drl/quan-ly/dot/${ROUND_ID}/danh-sach-xet`;
const KEY = '337b8e85-3915-4a48-8d2c-a2d885f6f744';

const SAMPLE_CLASSES = [
  {
    evaluationClassId: '101',
    evaluationClassName: '22T_DT1',
    facultyId: '10',
    facultyName: 'Khoa CNTT',
    eligibleStudentIds: ['1001', '1002', '1003'],
    alreadyCount: 1,
  },
  {
    evaluationClassId: '102',
    evaluationClassName: '22C_DT1',
    facultyId: '20',
    facultyName: 'Khoa Cơ khí',
    eligibleStudentIds: ['2001', '2002'],
    alreadyCount: 0,
  },
];

test('choosing a class and then one student from a second faculty keeps the first selection', () => {
  const first = selection.pickStudents(new Set(), ['1001', '1002', '1003'], true);
  const second = selection.pickStudents(first, ['2002'], true);
  assert.deepEqual(selection.selectionDelta(new Map(), second), {
    addStudentIds: ['1001', '1002', '1003', '2002'], removeBallotIds: [],
  });
  assert.deepEqual([...first], ['1001', '1002', '1003']);
});

test('the wire API rejects an empty choice and keeps student / class ID limits', async () => {
  const client = { request() { assert.fail('invalid selection sent to server'); } };
  const ids = n => Array.from({ length: n }, (_, i) => String(i + 1));
  await assert.rejects(rosterApi.checkSelection(client, ROUND_ID, {
    mode: 'STUDENTS', studentIds: ids(20_001),
  }), error => error.code !== 'ERR_ASSERTION' && /20[. ]?000/.test(error.message));
  await assert.rejects(rosterApi.checkSelection(client, ROUND_ID, {
    mode: 'CLASSES_IN_FILTER', filter: {}, evaluationClassIds: ids(10_001),
  }), error => error.code !== 'ERR_ASSERTION' && /10[. ]?000/.test(error.message));
  await assert.rejects(rosterApi.checkSelection(client, ROUND_ID, {
    mode: 'STUDENTS', studentIds: [],
  }), error => error.code !== 'ERR_ASSERTION');
});

test('roster API serializes UNSPECIFIED, omits forbidden summary params, attaches advisorScope only for ADVISOR, and validates all 8 endpoints', async () => {
  const signal = new AbortController().signal;
  const seen = [];
  const client = {
    async request(path, init = {}) {
      seen.push({ path, method: init.method ?? 'GET', headers: init.headers ?? {}, body: init.body ? JSON.parse(init.body) : null });
      const url = new URL(path, 'https://ctsv.local');
      if (url.pathname === BASE && (init.method ?? 'GET') === 'GET') {
        return Response.json({
          items: [{
            ballotId: '501', studentId: '1001', studentCode: '102220001', studentName: 'Nguyễn An',
            classRoundId: '701', evaluationClassId: '101', evaluationClassName: '22T_DT1',
            facultyId: '10', facultyName: 'Khoa CNTT', allowedActions: [],
          }],
          page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
          allowedActions: [],
          meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID },
        });
      }
      if (url.pathname === `${BASE}/ung-vien`) {
        return Response.json({
          items: [{
            studentId: '1001', studentCode: '102220001', studentName: 'Nguyễn An',
            trainingClassId: '101', trainingClassName: '22T_DT1', evaluationClassId: '101', evaluationClassName: '22T_DT1',
            facultyId: '10', facultyName: 'Khoa CNTT', cohortId: '22', curriculumType: null,
            reason: 'ELIGIBLE', allowedActions: [],
          }],
          page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
          allowedActions: ['create'],
          meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID, countsByReason: { ELIGIBLE: 1 } },
        });
      }
      if (url.pathname === `${BASE}/tong-hop-lop`) {
        return Response.json({
          roundId: ROUND_ID,
          allowedActions: ['create'],
          countsByReason: { ELIGIBLE: 5 },
          classes: SAMPLE_CLASSES,
        });
      }
      if (url.pathname === `${BASE}/bo-loc`) {
        return Response.json({
          items: [{ id: '10', code: 'CNTT', name: 'Khoa CNTT', allowedActions: [] }],
          page: { number: 0, size: 100, totalElements: 1, totalPages: 1 },
          allowedActions: [],
          meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID },
        });
      }
      if (url.pathname === `${BASE}/kiem-tra`) {
        return Response.json({
          consideredCount: 2, eligibleCount: 2, skippedCount: 0, skippedByReason: {},
          facultyScopes: [{ facultyId: '10', name: 'Khoa CNTT', facultyRoundId: null, representativeStaffId: null }],
          classScopes: [{ evaluationClassId: '101', name: '22T_DT1', facultyId: '10', classRoundId: null, leaderStudentId: null, advisorStaffId: null }],
        });
      }
      if (url.pathname === `${BASE}/lua-chon-phan-cong`) {
        return Response.json({
          items: [{ id: '801', code: 'CB801', name: 'Thầy Nam', allowedActions: [], sourceAssigned: true }],
          page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
          allowedActions: [],
          meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID },
        });
      }
      if (url.pathname === BASE && init.method === 'POST') {
        return Response.json({
          roundId: ROUND_ID, committedAt: '2026-12-19T03:00:00Z',
          consideredCount: 2, addedCount: 2, skippedCount: 0, skippedByReason: {},
        }, { headers: { 'Idempotency-Replayed': 'false' } });
      }
      if (url.pathname === `${BASE}/bien-nhan`) {
        if (init.headers['Idempotency-Key'] === KEY) {
          return Response.json({
            roundId: ROUND_ID, committedAt: '2026-12-19T03:00:00Z',
            consideredCount: 2, addedCount: 2, skippedCount: 0, skippedByReason: {},
          });
        }
        throw new ApiError(404, 'RESOURCE_NOT_FOUND', [], { detail: 'Không tìm thấy' });
      }
      throw new Error(`Unexpected request: ${path}`);
    },
  };

  const saved = await rosterApi.listSavedRoster(client, ROUND_ID, { page: 0, size: 20, keyword: 'an' }, signal);
  assert.equal(saved.items.length, 1);

  const preview = await rosterApi.previewCandidates(
    client,
    ROUND_ID,
    { page: 0, size: 20, filter: { classType: 'COMBINED', curriculumType: 'UNSPECIFIED' } },
    signal,
  );
  assert.equal(preview.meta.countsByReason.ELIGIBLE, 1);
  assert.ok(seen.at(-1).path.includes('curriculumType=UNSPECIFIED'));
  assert.ok(seen.at(-1).path.includes('classType=COMBINED'));

  const summary = await rosterApi.getClassSummary(
    client,
    ROUND_ID,
    { classType: 'REGULAR', curriculumType: 'UNSPECIFIED' },
    signal,
  );
  assert.equal(summary.classes.length, 2);
  assert.ok(!seen.at(-1).path.includes('facultyId'));
  assert.ok(!seen.at(-1).path.includes('evaluationClassId'));

  await rosterApi.listFilterOptions(client, ROUND_ID, 'FACULTY', { page: 0, size: 100, filter: { curriculumType: 'UNSPECIFIED' } }, signal);
  assert.ok(seen.at(-1).path.includes('kind=FACULTY'));

  const check = await rosterApi.checkSelection(client, ROUND_ID, {
    mode: 'ALL_FILTERED',
    filter: { classType: null, curriculumType: 'UNSPECIFIED' },
  }, signal);
  assert.equal(check.eligibleCount, 2);
  assert.deepEqual(seen.at(-1).body, {
    selection: { mode: 'ALL_FILTERED', filter: { classType: null, curriculumType: 'UNSPECIFIED' } },
  });

  const advisorChoices = await rosterApi.listAssignmentChoices(client, ROUND_ID, {
    role: 'ADVISOR', scopeId: '101', advisorScope: 'ALL_FACULTIES', keyword: 'nam', page: 0, size: 20,
  }, signal);
  assert.equal(advisorChoices.items[0].sourceAssigned, true);
  assert.ok(seen.at(-1).path.includes('advisorScope=ALL_FACULTIES'));

  await rosterApi.listAssignmentChoices(client, ROUND_ID, {
    role: 'LEADER', scopeId: '101', advisorScope: 'ALL_FACULTIES', page: 0, size: 20,
  }, signal);
  assert.ok(!seen.at(-1).path.includes('advisorScope'));

  const committed = await rosterApi.commitRoster(client, ROUND_ID, KEY, {
    selection: { mode: 'STUDENTS', studentIds: ['1001'] },
    classAssignments: { '101': { leaderStudentId: '1001', advisorStaffId: '801' } },
  });
  assert.equal(committed.replayed, false);
  assert.equal(committed.receipt.addedCount, 2);
  assert.equal(seen.at(-1).headers['Idempotency-Key'], KEY);

  const foundReceipt = await rosterApi.getRosterReceipt(client, ROUND_ID, KEY, signal);
  assert.equal(foundReceipt.addedCount, 2);
  const missingReceipt = await rosterApi.getRosterReceipt(client, ROUND_ID, '00000000-0000-4000-8000-000000000000', signal);
  assert.equal(missingReceipt, null);

  // Non-404 errors from GET /bien-nhan must propagate (not return null)
  const failingReceiptClient = {
    request: async () => { throw new ApiError(500, 'INTERNAL_ERROR', []); },
  };
  await assert.rejects(
    rosterApi.getRosterReceipt(failingReceiptClient, ROUND_ID, KEY, signal),
    err => err instanceof ApiError && err.status === 500,
  );
});

test('roster API rejects malformed payloads and unknown preview reasons', async () => {
  const signal = new AbortController().signal;
  for (const badReason of ['EVALUATION_CLASS_MISSING', 'NO_REGISTERED_COURSES']) {
    const badReasonClient = {
      request: async () => Response.json({
        items: [{
          studentId: '1001', studentCode: '102220001', studentName: 'Nguyễn An',
          trainingClassId: null, trainingClassName: null, evaluationClassId: null, evaluationClassName: null,
          facultyId: null, facultyName: null, cohortId: null, curriculumType: null,
          reason: badReason, allowedActions: [],
        }],
        page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
        allowedActions: ['create'],
        meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID },
      }),
    };
    await assert.rejects(
      rosterApi.previewCandidates(badReasonClient, ROUND_ID, { page: 0, size: 20 }, signal),
    );
  }

  // Missing Idempotency-Replayed header on 200 commit must fail closed
  const missingHeaderClient = {
    request: async () => Response.json({
      roundId: ROUND_ID, committedAt: '2026-12-19T03:00:00Z',
      consideredCount: 1, addedCount: 1, skippedCount: 0, skippedByReason: {},
    }),
  };
  await assert.rejects(
    rosterApi.commitRoster(missingHeaderClient, ROUND_ID, KEY, { selection: { mode: 'STUDENTS', studentIds: ['1001'] } }),
  );

  // Invalid classType or curriculumType in checkSelection payload must reject client-side
  await assert.rejects(
    rosterApi.checkSelection(missingHeaderClient, ROUND_ID, {
      mode: 'ALL_FILTERED',
      filter: { classType: 'INVALID', curriculumType: null },
    }, signal),
  );
  await assert.rejects(
    rosterApi.checkSelection(missingHeaderClient, ROUND_ID, {
      mode: 'ALL_FILTERED',
      filter: { classType: null, curriculumType: 'BAD' },
    }, signal),
  );
});

test('parseRosterWriteError distinguishes uncertain outcomes from SYNC gate and scope change errors', () => {
  assert.equal(errors.parseRosterWriteError(new ApiError(500, 'INTERNAL_ERROR', [])).uncertain, true);
  assert.equal(errors.parseRosterWriteError(new ApiError(408, 'REQUEST_TIMEOUT', [])).uncertain, true);
  assert.equal(errors.parseRosterWriteError(new ApiError(409, 'DRL_ROSTER_BUSY', [])).uncertain, true);
  assert.equal(errors.parseRosterWriteError(new ApiError(409, 'IDEMPOTENCY_IN_PROGRESS', [])).uncertain, true);
  assert.equal(errors.parseRosterWriteError(new ApiError(409, 'REQUEST_FAILED', [])).uncertain, true);
  assert.equal(errors.parseRosterWriteError(new TypeError('Failed to fetch')).uncertain, true);
  // allowUncertain = false (used by /kiem-tra) never locks as uncertain
  assert.equal(errors.parseRosterWriteError(new ApiError(500, 'INTERNAL_ERROR', []), false).uncertain, false);
  assert.equal(errors.parseRosterWriteError(new TypeError('Failed to fetch'), false).uncertain, false);
  // VALIDATION_ERROR with scope REQUEST surfaces the request-level message
  const reqVal = errors.parseRosterWriteError(new ApiError(400, 'VALIDATION_ERROR', [], {
    fieldErrors: [{ scope: 'REQUEST', field: 'selection', message: 'Danh sách chọn vượt giới hạn.' }],
  }), false);
  assert.equal(reqVal.message, 'Danh sách chọn vượt giới hạn.');
  assert.equal(errors.parseRosterWriteError(new ApiError(503, 'SYNC_IN_PROGRESS', [])).uncertain, false);
  assert.equal(errors.parseRosterWriteError(new ApiError(409, 'DRL_ROSTER_SCOPE_CHANGED', [])).scopeChanged, true);
  assert.equal(errors.parseRosterWriteError(new ApiError(409, 'DRL_ROSTER_WINDOW_CLOSED', [])).windowClosed, true);
  assert.equal(errors.isRosterWindowClosedError(new ApiError(409, 'DRL_ROSTER_WINDOW_CLOSED', [])), true);
  assert.equal(errors.isRosterWindowClosedError(new ApiError(409, 'DRL_PUBLISHED_ROSTER_LOCKED', [])), true);
  assert.equal(errors.isRosterWindowClosedError(new ApiError(500, 'INTERNAL_ERROR', [])), false);
});

test('OPEN bulk uncheck only drops new picks, and DRAFT removals use the saved ballot ID', () => {
  const saved = new Map([['1003', '9007199254740995'], ['1004', '503']]);
  const picked = new Set(['1003', '1004', '1005']);
  const open = selection.pickStudents(picked, ['1003', '1005'], false, saved);
  assert.deepEqual([...open], ['1003', '1004']);
  assert.deepEqual(selection.selectionDelta(saved, open), { addStudentIds: [], removeBallotIds: [] });
  const draft = selection.pickStudents(picked, ['1003'], false);
  assert.deepEqual(selection.selectionDelta(saved, draft), {
    addStudentIds: ['1005'], removeBallotIds: ['9007199254740995'],
  });
  const none = selection.pickStudents(draft, draft, false);
  assert.deepEqual(selection.selectionDelta(saved, none), {
    addStudentIds: [], removeBallotIds: ['9007199254740995', '503'],
  });
});

const combined = {
  evaluationClassId: '9', evaluationClassName: '22GH', facultyId: '8', facultyName: 'Khoa Điện',
  cohortId: '4', cohortCode: '22', curriculumType: 'KS', classType: 'COMBINED',
  studentIds: ['13', '20'], ballotIds: [],
};
const regular = {
  ...combined, evaluationClassId: '10', evaluationClassName: '23T', facultyId: '7', facultyName: 'Khoa CNTT',
  cohortId: '5', cohortCode: '23', curriculumType: 'CN', classType: 'REGULAR', studentIds: ['30'],
};

test('saved students stay in their attached class even if they disappear from or move in the current source', () => {
  const saved = { ...regular, studentIds: ['13', '9007199254740996'], ballotIds: ['34', '35'] };
  const roster = selection.buildRoster([saved], [combined, regular]);
  assert.equal(roster.students.size, 4);
  assert.equal(roster.students.get('13').evaluationClassName, '23T');
  assert.equal(roster.students.get('9007199254740996').evaluationClassName, '23T');
  assert.deepEqual([...roster.saved], [['13', '34'], ['9007199254740996', '35']]);
  assert.deepEqual(roster.groups.flatMap(g => g.studentIds).sort(), ['13', '20', '30', '9007199254740996']);
});

test('five filters intersect at student granularity in a mixed class, and changing a parent clears only descendants', () => {
  const otherCohort = { ...combined, cohortId: '5', cohortCode: '23', curriculumType: 'CN', studentIds: ['16'] };
  const groups = [regular, combined, otherCohort];
  const initial = [new Set(), new Set(['8']), new Set(['5']), new Set(['CN']), new Set(['9'])];
  const visible = selection.filterRoster(groups, initial);
  assert.deepEqual(visible.options[2], [['5', '23'], ['4', '22']]);
  assert.deepEqual(visible.options[3], [['CN', 'Cử nhân']]);
  assert.deepEqual(visible.rows.map(row => row.ids), [['16']]);
  const multi = selection.changeFilter(initial, 2, '4');
  assert.deepEqual(multi.map(set => [...set]), [[], ['8'], ['5', '4'], [], []]);
  assert.deepEqual(selection.filterRoster(groups, multi).rows.map(row => row.ids), [['13', '20', '16']]);
  const one = selection.changeFilter(multi, 0, 'REGULAR');
  assert.deepEqual(selection.filterRoster(groups, one).rows.map(row => row.ids), [['30']]);
  assert.deepEqual(selection.changeFilter(one, 0, 'COMBINED').map(set => [...set]), [['COMBINED'], [], [], [], []]);
});

test('partially selected classes remain scoped to the faculty and row counts exclude OPEN locks', () => {
  const saved = new Map([['13', '34']]);
  const picked = new Set(['13', '30']);
  const { rows } = selection.filterRoster([combined, regular], selection.emptyFilters());
  const view = selection.groupRoster(rows, picked, 'partial', saved);
  assert.equal(view.faculties.length, 1);
  assert.equal(view.faculties[0].id, '8');
  assert.equal(view.faculties[0].count, 2);
  assert.equal(view.selected, 1);
  assert.equal(view.locked, 1);
  assert.equal(view.classCount, 1);
  const added = selection.pickStudents(picked, selection.visibleIds(view.faculties), true);
  assert.deepEqual(selection.selectionDelta(saved, added), { addStudentIds: ['30', '20'], removeBallotIds: [] });
  const all = selection.groupRoster(rows, added, 'complete', saved);
  assert.equal(all.classCount, 2);
  assert.equal(all.count, 3);
  assert.equal(all.selected, 3);
  assert.equal(selection.groupRoster(rows, added, 'none', saved).count, 0);
});

test('reloading a stale preview preserves explicit picks without removing concurrent additions or replacement ballots', () => {
  const latest = selection.buildRoster([
    { ...regular, studentIds: ['30', '40', '50'], ballotIds: ['80', '90', '91'] },
  ], [combined]);
  const edit = { addStudentIds: ['20', '41'], removeBallotIds: ['80', '89'] };
  const result = selection.reapplyEdit(latest, edit);
  assert.deepEqual([...result], ['40', '50', '20']);
});

test('whole-school totals count each filtered class once and omit frozen students from additions', () => {
  const saved = [{ ...combined, studentIds: ['23'], ballotIds: ['124'] }];
  const roster = selection.buildRoster(saved, [combined, regular]);
  assert.deepEqual(roster.savedScope, { studentCount: 1, classCount: 1, facultyCount: 1 });
  const picked = new Set(['23', '13', '20', '30']);
  assert.deepEqual(selection.selectedScope(roster, picked, false), { count: 4, classes: 2, faculties: 2 });
  picked.delete('30');
  assert.deepEqual(selection.selectedScope(roster, picked, true), { count: 2, classes: 1, faculties: 1 });
  assert.deepEqual(selection.selectedScope(roster, new Set(['23']), true), { count: 0, classes: 0, faculties: 0 });
});
