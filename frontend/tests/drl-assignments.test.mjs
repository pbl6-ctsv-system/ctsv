import assert from 'node:assert/strict';
import test from 'node:test';
import { ApiError } from '../src/shared/auth/auth-client.mjs';
import { importTs } from './drl-import.mjs';

const assignmentsApi = await importTs('../src/features/drl/api/assignments.ts');
const { assignmentList } = await importTs('../src/features/drl/assignments/assignmentList.ts');
const view = await importTs('../src/features/drl/assignments/assignmentView.ts');
const errors = await importTs('../src/features/drl/shared/assignmentErrors.ts');
const formErrors = await importTs('../src/features/drl/shared/formErrors.ts');

const ROUND_ID = '9007199254740994';
const BASE = `/api/ctsv/drl/quan-ly/dot/${ROUND_ID}`;
const STRONG_OVERVIEW_TAG = '"drl-assignments-9007199254740994-v1-0001-abcd"';
const STRONG_CLASS_TAG = '"drl-assignment-class-701-v1-0001-abcd"';
const STRONG_CLASS_TAG_2 = '"drl-assignment-class-701-v1-0002-ef01"';
const STRONG_FACULTY_TAG = '"drl-assignment-faculty-601-v1-0001-abcd"';
const STRONG_FACULTY_TAG_2 = '"drl-assignment-faculty-601-v1-0002-ef01"';
const STRONG_ROUND_TAG = '"drl-round-9007199254740994-v1-0002-abcd"';
const SCHEDULE_TAG = '"drl-schedule-9007199254740994-v1-0002"';

function samplePosition(overrides = {}) {
  return {
    assigned: null,
    issue: 'MISSING',
    blockedBy: null,
    allowedActions: ['update'],
    ...overrides,
  };
}

function sampleFaculty(overrides = {}) {
  return {
    roundId: ROUND_ID,
    status: 'DRAFT',
    facultyRoundId: '601',
    facultyId: '10',
    name: 'Khoa Công nghệ Thông tin',
    representative: samplePosition(),
    allowedActions: ['update'],
    ...overrides,
  };
}

function sampleClassroom(overrides = {}) {
  return {
    roundId: ROUND_ID,
    status: 'DRAFT',
    classRoundId: '701',
    facultyRoundId: '601',
    evaluationClassId: '801',
    name: '22T_DT1',
    ballotCount: 35,
    advisorConfirmed: false,
    advisorConfirmedAt: null,
    leader: samplePosition(),
    advisor: samplePosition({
      assigned: { id: '802', code: 'CB802', name: 'Nguyễn Hải Nam', allowedActions: [] },
      issue: null,
    }),
    allowedActions: ['update'],
    ...overrides,
  };
}

const opening = {
  title: 'Đợt HKII',
  semesterCode: '2520',
  semesterName: 'Học kỳ II năm học 2025–2026',
  formCode: 'RL2120',
  formVersion: 1,
  schedule: {
    selfStartAt: '2099-03-01T00:00:00Z',
    commonSelfDeadline: '2099-03-10T16:59:00Z',
    classStartAt: '2099-03-11T00:00:00Z',
    classDeadline: '2099-03-20T16:59:00Z',
  },
  expired: false,
  started: false,
};

function sampleOverview(overrides = {}) {
  return {
    roundId: ROUND_ID,
    status: 'DRAFT',
    ballotCount: 35,
    facultyScopes: [sampleFaculty()],
    classScopes: [sampleClassroom()],
    allowedActions: [],
    opening: overrides.status && overrides.status !== 'DRAFT' ? null : opening,
    ...overrides,
  };
}

test('saved default names are readable without suggestions, with no assignment write or options lookup', async () => {
  const leader = { id: '10001', code: '102220001', name: 'Nguyễn Văn An', allowedActions: [] };
  const advisor = sampleClassroom().advisor;
  const representative = { id: '901', code: 'TK10', name: 'Nguyễn Minh Trí', allowedActions: [] };
  const data = sampleOverview({
    facultyScopes: [sampleFaculty({ representative: samplePosition({ assigned: representative, issue: null }) })],
    classScopes: [sampleClassroom({ leader: samplePosition({ assigned: leader, issue: null }), advisor })],
    allowedActions: ['open'],
  });
  const requests = [];
  const client = {
    async request(path, init = {}) {
      requests.push({ path, method: init.method ?? 'GET' });
      return Response.json(data, { headers: { ETag: STRONG_OVERVIEW_TAG } });
    },
  };
  const result = await assignmentsApi.getAssignmentOverview(client, ROUND_ID, new AbortController().signal);
  assert.equal(result.detail.classScopes[0].leader.assigned.name, 'Nguyễn Văn An');
  assert.equal(result.detail.classScopes[0].advisor.assigned.name, 'Nguyễn Hải Nam');
  assert.equal(result.detail.facultyScopes[0].representative.assigned.name, 'Nguyễn Minh Trí');
  assert.equal(view.countAssignmentIssues(result.detail), 0);
  assert.deepEqual(requests, [{ path: BASE + '/phan-cong', method: 'GET' }]);
  data.classScopes[0].leader.assigned = { ...leader, id: 'invalid' };
  await assert.rejects(assignmentsApi.getAssignmentOverview(client, ROUND_ID, new AbortController().signal));
});

test('opening a draft requires the matching validated server schedule and the server time decision', async () => {
  const read = data => assignmentsApi.getAssignmentOverview({
    request: async () => Response.json(sampleOverview({ opening: data, allowedActions: ['open'] }), {
      headers: { ETag: STRONG_OVERVIEW_TAG },
    }),
  }, ROUND_ID, new AbortController().signal);
  await assert.rejects(read(null));
  await assert.rejects(read({ ...opening, schedule: { ...opening.schedule, classStartAt: 'not UTC' } }));
  await assert.rejects(read({ ...opening, started: 'false' }));
  await assert.rejects(read({ ...opening, expired: true }));
  const started = await read({ ...opening, started: true });
  assert.equal(started.detail.opening.started, true);
  assert.equal(started.detail.opening.schedule.commonSelfDeadline, '2099-03-10T16:59:00Z');
});

test('exceptions count individual positions, preserve faculty-only issues and restrict classes to the selected scope', () => {
  const ready = sampleClassroom().advisor;
  const overview = sampleOverview({
    facultyScopes: [sampleFaculty(), sampleFaculty({ facultyRoundId: '602', representative: ready })],
    classScopes: [
      sampleClassroom({ leader: ready }),
      sampleClassroom({ classRoundId: '702', facultyRoundId: '602', advisor: { ...ready, issue: 'INVALID' } }),
      sampleClassroom({ classRoundId: '703', facultyRoundId: '602', leader: ready }),
    ],
  });
  assert.equal(view.countAssignmentIssues(overview), 3);
  const grouped = assignmentList(overview, 'issues', '', [], '').groups;
  assert.deepEqual(grouped.map(row => row.faculty.facultyRoundId), ['601', '602']);
  assert.deepEqual(grouped[0].classes, []);
  assert.deepEqual(grouped[1].classes.map(cls => cls.classRoundId), ['702']);
  assert.equal(assignmentList(overview, 'issues', '', ['602'], '', new Set(['703'])).groups.length, 0);
  assert.equal(assignmentList(overview, 'all', '', ['602'], '').groups[0].classes.length, 2);
  assert.equal(assignmentList(overview, 'all', '', [], '', new Set(['701'])).groups[0].faculty.facultyRoundId, '601');
});

test('editing a role respects signature restrictions, source conflicts and publication independently of issued actions', () => {
  const pending = samplePosition();
  assert.equal(view.canAssign('DRAFT', pending), true);
  assert.equal(view.canAssign('OPEN', pending), false);
  assert.equal(view.canAssign('DRAFT', { ...pending, issue: 'SCOPE_CHANGED' }), false);
  const changing = { ...sampleClassroom().advisor, allowedActions: ['reassign'] };
  assert.equal(view.canAssign('OPEN', changing), true);
  assert.equal(view.canAssign('OPEN', { ...changing, blockedBy: 'SIGNING_UNVERIFIED' }), false);
  assert.equal(view.canAssign('PUBLISHED', changing), false);
});

test('opening cannot report success when the server still returns a draft', async () => {
  const client = { request: async () => Response.json({
    ...opening, roundId: ROUND_ID, roundCode: 'DRL-2520', semesterId: '2520',
    formVersionId: '41', formTitle: 'Biểu mẫu ĐRL', status: 'DRAFT',
    allowedActions: ['update'], scheduleTag: SCHEDULE_TAG,
  }, { headers: { ETag: STRONG_ROUND_TAG } }) };
  await assert.rejects(assignmentsApi.openRound(client, ROUND_ID, STRONG_OVERVIEW_TAG), /mở đợt/);
});

test('assignments API validates all 7 endpoints, query guards, empty POST /mo body, and ETag rules', async () => {
  const signal = new AbortController().signal;
  const seen = [];

  const client = {
    async request(path, init = {}) {
      seen.push({
        path,
        method: init.method ?? 'GET',
        headers: init.headers ?? {},
        hasBody: Object.prototype.hasOwnProperty.call(init, 'body'),
        body: init.body ? JSON.parse(init.body) : undefined,
      });
      const url = new URL(path, 'https://ctsv.local');

      if (url.pathname === `${BASE}/phan-cong` && (init.method ?? 'GET') === 'GET') {
        return Response.json(
          sampleOverview({ allowedActions: ['open'] }),
          { headers: { ETag: STRONG_OVERVIEW_TAG } },
        );
      }

      if (url.pathname === `${BASE}/phan-cong/lop/701` && (init.method ?? 'GET') === 'GET') {
        return Response.json(sampleClassroom(), { headers: { ETag: STRONG_CLASS_TAG } });
      }

      if (url.pathname === `${BASE}/phan-cong/khoa/601` && (init.method ?? 'GET') === 'GET') {
        return Response.json(sampleFaculty(), { headers: { ETag: STRONG_FACULTY_TAG } });
      }

      if (url.pathname === `${BASE}/phan-cong/lua-chon` && (init.method ?? 'GET') === 'GET') {
        const role = url.searchParams.get('role');
        const scopeKey = role === 'REPRESENTATIVE' ? 'facultyRoundId' : 'classRoundId';
        const scopeVal = url.searchParams.get(scopeKey);
        return Response.json({
          items: [
            {
              id: role === 'ADVISOR' ? '802' : role === 'LEADER' ? '10001' : '901',
              code: 'CODE1',
              name: 'Người hợp lệ',
              allowedActions: [],
              ...(role === 'ADVISOR' ? { sourceAssigned: true } : {}),
            },
          ],
          page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
          allowedActions: [],
          meta: {
            moduleCode: 'DRL',
            scope: 'QUAN_LY',
            roundId: ROUND_ID,
            role,
            [scopeKey]: scopeVal,
          },
        });
      }

      if (url.pathname === `${BASE}/phan-cong/lop/701` && init.method === 'PUT') {
        return Response.json(
          sampleClassroom({
            leader: samplePosition({
              assigned: { id: '10001', code: '102220001', name: 'Nguyễn Văn An', allowedActions: [] },
              issue: null,
            }),
          }),
          { headers: { ETag: STRONG_CLASS_TAG_2 } },
        );
      }

      if (url.pathname === `${BASE}/phan-cong/khoa/601` && init.method === 'PUT') {
        return Response.json(
          sampleFaculty({
            representative: samplePosition({
              assigned: { id: '901', code: 'TK10', name: 'PGS.TS Nguyễn Minh Trí', allowedActions: [] },
              issue: null,
            }),
          }),
          { headers: { ETag: STRONG_FACULTY_TAG_2 } },
        );
      }

      if (url.pathname === `${BASE}/mo` && init.method === 'POST') {
        return Response.json(
          {
            roundId: ROUND_ID,
            roundCode: 'DRL-2520-02',
            title: 'Đợt đánh giá ĐRL học kỳ II',
            semesterId: '2520',
            semesterCode: '2520',
            semesterName: 'Học kỳ II năm học 2025–2026',
            formVersionId: '41',
            formCode: 'RL2120',
            formVersion: 1,
            formTitle: 'Biểu mẫu ĐRL chuẩn',
            status: 'OPEN',
            scheduleTag: SCHEDULE_TAG,
            allowedActions: ['update'],
            schedule: {
              selfStartAt: '2099-03-01T00:00:00Z',
              commonSelfDeadline: '2099-03-10T16:59:00Z',
              classStartAt: '2099-03-11T00:00:00Z',
              classDeadline: '2099-03-20T16:59:00Z',
            },
          },
          { headers: { ETag: STRONG_ROUND_TAG } },
        );
      }

      throw new Error(`Unexpected request: ${init.method ?? 'GET'} ${path}`);
    },
  };

  // 1. GET /phan-cong
  const overview = await assignmentsApi.getAssignmentOverview(client, ROUND_ID, signal);
  assert.equal(overview.etag, STRONG_OVERVIEW_TAG);
  assert.equal(overview.detail.ballotCount, 35);

  // 2. GET /phan-cong/lop/{classRoundId} & /phan-cong/khoa/{facultyRoundId}
  const cls = await assignmentsApi.getAssignmentClass(client, ROUND_ID, '701', signal);
  assert.equal(cls.etag, STRONG_CLASS_TAG);
  const fac = await assignmentsApi.getAssignmentFaculty(client, ROUND_ID, '601', signal);
  assert.equal(fac.etag, STRONG_FACULTY_TAG);

  // 3. GET /phan-cong/lua-chon query guards: facultyRoundId vs classRoundId, NEVER scopeId, advisorScope ONLY for ADVISOR
  const repOpts = await assignmentsApi.listAssignmentOptions(
    client,
    ROUND_ID,
    { role: 'REPRESENTATIVE', facultyRoundId: '601', advisorScope: 'ALL_FACULTIES', keyword: 'tri', page: 0, size: 20 },
    signal,
  );
  assert.equal(repOpts.items[0].id, '901');
  const repPath = seen.at(-1).path;
  assert.ok(repPath.includes('role=REPRESENTATIVE'));
  assert.ok(repPath.includes('facultyRoundId=601'));
  assert.ok(!repPath.includes('classRoundId'));
  assert.ok(!repPath.includes('scopeId'));
  assert.ok(!repPath.includes('advisorScope'));

  await assignmentsApi.listAssignmentOptions(
    client,
    ROUND_ID,
    { role: 'LEADER', classRoundId: '701', advisorScope: 'ALL_FACULTIES', page: 0, size: 20 },
    signal,
  );
  const leaderPath = seen.at(-1).path;
  assert.ok(leaderPath.includes('role=LEADER'));
  assert.ok(leaderPath.includes('classRoundId=701'));
  assert.ok(!leaderPath.includes('facultyRoundId'));
  assert.ok(!leaderPath.includes('scopeId'));
  assert.ok(!leaderPath.includes('advisorScope'));

  const advisorOpts = await assignmentsApi.listAssignmentOptions(
    client,
    ROUND_ID,
    { role: 'ADVISOR', classRoundId: '701', advisorScope: 'ALL_FACULTIES', keyword: 'nam', page: 0, size: 20 },
    signal,
  );
  assert.equal(advisorOpts.items[0].sourceAssigned, true);
  const advisorPath = seen.at(-1).path;
  assert.ok(advisorPath.includes('role=ADVISOR'));
  assert.ok(advisorPath.includes('classRoundId=701'));
  assert.ok(advisorPath.includes('advisorScope=ALL_FACULTIES'));
  assert.ok(!advisorPath.includes('scopeId'));
  assert.ok(!advisorPath.includes('facultyRoundId'));

  // 4. PUT /phan-cong/lop/{classRoundId} & /phan-cong/khoa/{facultyRoundId}
  const savedClass = await assignmentsApi.saveClassAssignment(client, ROUND_ID, '701', STRONG_CLASS_TAG, {
    leaderStudentId: '10001',
    advisorStaffId: null,
    reason: '   ',
  });
  assert.equal(savedClass.etag, STRONG_CLASS_TAG_2);
  assert.equal(seen.at(-1).headers['If-Match'], STRONG_CLASS_TAG);
  assert.deepEqual(seen.at(-1).body, { leaderStudentId: '10001', advisorStaffId: null, reason: null });

  const savedFaculty = await assignmentsApi.saveFacultyAssignment(client, ROUND_ID, '601', STRONG_FACULTY_TAG, {
    representativeStaffId: '901',
    reason: '  Cập nhật đại diện Khoa  ',
  });
  assert.equal(savedFaculty.etag, STRONG_FACULTY_TAG_2);
  assert.equal(seen.at(-1).headers['If-Match'], STRONG_FACULTY_TAG);
  assert.deepEqual(seen.at(-1).body, { representativeStaffId: '901', reason: 'Cập nhật đại diện Khoa' });

  // Clearing representativeStaffId to null on DRAFT serializes explicit null
  await assignmentsApi.saveFacultyAssignment(client, ROUND_ID, '601', STRONG_FACULTY_TAG, {
    representativeStaffId: null,
    reason: null,
  });
  assert.deepEqual(seen.at(-1).body, { representativeStaffId: null, reason: null });

  // 5. POST /mo sends If-Match and ZERO body / ZERO Content-Type
  const opened = await assignmentsApi.openRound(client, ROUND_ID, STRONG_OVERVIEW_TAG);
  assert.equal(opened.detail.status, 'OPEN');
  assert.equal(opened.etag, STRONG_ROUND_TAG);
  assert.equal(opened.detail.scheduleTag, SCHEDULE_TAG);
  const openReq = seen.at(-1);
  assert.equal(openReq.method, 'POST');
  assert.equal(openReq.headers['If-Match'], STRONG_OVERVIEW_TAG);
  assert.equal(openReq.hasBody, false, 'POST /mo must omit body completely');
  assert.equal(openReq.body, undefined);
  assert.equal(openReq.headers['Content-Type'], undefined);
});

test('assignments API accepts null ETag on OPEN/PUBLISHED overview and PUBLISHED details, and rejects malformed codecs', async () => {
  const signal = new AbortController().signal;

  // PUBLISHED overview + class + faculty with no ETag header
  const publishedClient = {
    async request(path) {
      if (path.endsWith('/phan-cong')) {
        return Response.json(
          sampleOverview({
            status: 'PUBLISHED',
            facultyScopes: [sampleFaculty({ status: 'PUBLISHED', representative: samplePosition({ issue: null, allowedActions: [] }), allowedActions: [] })],
            classScopes: [sampleClassroom({
              status: 'PUBLISHED',
              advisorConfirmed: true,
              advisorConfirmedAt: '2026-03-15T10:30:00Z',
              leader: samplePosition({ issue: null, allowedActions: [] }),
              advisor: samplePosition({ issue: null, allowedActions: [] }),
              allowedActions: [],
            })],
            allowedActions: [],
          }),
        );
      }
      if (path.includes('/lop/')) {
        return Response.json(sampleClassroom({
          status: 'PUBLISHED',
          leader: samplePosition({ issue: null, allowedActions: [] }),
          advisor: samplePosition({ issue: null, allowedActions: [] }),
          allowedActions: [],
        }));
      }
      return Response.json(sampleFaculty({
        status: 'PUBLISHED',
        representative: samplePosition({ issue: null, allowedActions: [] }),
        allowedActions: [],
      }));
    },
  };

  const pubOverview = await assignmentsApi.getAssignmentOverview(publishedClient, ROUND_ID, signal);
  assert.equal(pubOverview.etag, null);
  assert.equal(pubOverview.detail.status, 'PUBLISHED');

  const pubClass = await assignmentsApi.getAssignmentClass(publishedClient, ROUND_ID, '701', signal);
  assert.equal(pubClass.etag, null);

  const pubFaculty = await assignmentsApi.getAssignmentFaculty(publishedClient, ROUND_ID, '601', signal);
  assert.equal(pubFaculty.etag, null);

  // OPEN overview and non-openable DRAFT overview both accept null ETag
  const openOverview = await assignmentsApi.getAssignmentOverview(
    { request: async () => Response.json(sampleOverview({ status: 'OPEN', allowedActions: [] })) },
    ROUND_ID,
    signal,
  );
  assert.equal(openOverview.etag, null);
  assert.equal(openOverview.detail.status, 'OPEN');

  const draftNotReady = await assignmentsApi.getAssignmentOverview(
    { request: async () => Response.json(sampleOverview({ status: 'DRAFT', allowedActions: [] })) },
    ROUND_ID,
    signal,
  );
  assert.equal(draftNotReady.etag, null);

  // OPEN class and OPEN faculty missing ETag must fail closed
  await assert.rejects(assignmentsApi.getAssignmentClass(
    { request: async () => Response.json(sampleClassroom({ status: 'OPEN' })) },
    ROUND_ID,
    '701',
    signal,
  ));
  await assert.rejects(assignmentsApi.getAssignmentFaculty(
    { request: async () => Response.json(sampleFaculty({ status: 'OPEN' })) },
    ROUND_ID,
    '601',
    signal,
  ));

  // Mismatched classRoundId / facultyRoundId / roundId must fail closed
  await assert.rejects(assignmentsApi.getAssignmentClass(
    { request: async () => Response.json(sampleClassroom({ classRoundId: '999' }), { headers: { ETag: STRONG_CLASS_TAG } }) },
    ROUND_ID,
    '701',
    signal,
  ));
  await assert.rejects(assignmentsApi.getAssignmentFaculty(
    { request: async () => Response.json(sampleFaculty({ facultyRoundId: '999' }), { headers: { ETag: STRONG_FACULTY_TAG } }) },
    ROUND_ID,
    '601',
    signal,
  ));
  await assert.rejects(assignmentsApi.getAssignmentOverview(
    { request: async () => Response.json(sampleOverview({ roundId: '12345' }), { headers: { ETag: STRONG_OVERVIEW_TAG } }) },
    ROUND_ID,
    signal,
  ));

  // Weak If-Match on PUT / POST /mo must reject client-side
  await assert.rejects(assignmentsApi.saveClassAssignment(publishedClient, ROUND_ID, '701', 'W/"weak"', {
    leaderStudentId: '10001', advisorStaffId: '801',
  }));
  await assert.rejects(assignmentsApi.saveFacultyAssignment(publishedClient, ROUND_ID, '601', 'W/"weak"', {
    representativeStaffId: '901',
  }));
  await assert.rejects(assignmentsApi.openRound(publishedClient, ROUND_ID, 'W/"weak"'));

  // DRAFT overview with allowedActions: ['open'] but missing ETag must fail closed
  const missingOpenTagClient = {
    request: async () => Response.json(sampleOverview({ allowedActions: ['open'] })),
  };
  await assert.rejects(assignmentsApi.getAssignmentOverview(missingOpenTagClient, ROUND_ID, signal));

  // DRAFT class with weak ETag must fail closed
  const weakTagClient = {
    request: async () => Response.json(sampleClassroom(), { headers: { ETag: 'W/"weak"' } }),
  };
  await assert.rejects(assignmentsApi.getAssignmentClass(weakTagClient, ROUND_ID, '701', signal));

  // Invalid advisorScope and unknown role must fail client-side
  await assert.rejects(assignmentsApi.listAssignmentOptions(
    publishedClient,
    ROUND_ID,
    { role: 'ADVISOR', classRoundId: '701', advisorScope: 'INVALID_SCOPE', page: 0, size: 20 },
    signal,
  ));
  await assert.rejects(assignmentsApi.listAssignmentOptions(
    publishedClient,
    ROUND_ID,
    { role: 'UNKNOWN', classRoundId: '701', page: 0, size: 20 },
    signal,
  ));

  // Options response with mismatched meta.classRoundId or mismatched meta.role must fail closed
  const mismatchedScopeClient = {
    request: async () => Response.json({
      items: [],
      page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
      allowedActions: [],
      meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID, role: 'LEADER', classRoundId: '999' },
    }),
  };
  await assert.rejects(assignmentsApi.listAssignmentOptions(
    mismatchedScopeClient,
    ROUND_ID,
    { role: 'LEADER', classRoundId: '701', page: 0, size: 20 },
    signal,
  ));
  const mismatchedRoleClient = {
    request: async () => Response.json({
      items: [],
      page: { number: 0, size: 20, totalElements: 0, totalPages: 0 },
      allowedActions: [],
      meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: ROUND_ID, role: 'ADVISOR', classRoundId: '701' },
    }),
  };
  await assert.rejects(assignmentsApi.listAssignmentOptions(
    mismatchedRoleClient,
    ROUND_ID,
    { role: 'LEADER', classRoundId: '701', page: 0, size: 20 },
    signal,
  ));
});

test('assignmentErrors maps 412, 428, 409 blocked/scope, 422 prefixed/unprefixed, 503 SYNC_* and network errors', () => {
  const overview = sampleOverview();

  // 412 & 428
  const stale412 = errors.parseAssignmentWriteError(new ApiError(412, 'ETAG_MISMATCH', []));
  assert.equal(stale412.stale, true);
  assert.equal(stale412.reloadSuggested, true);
  assert.match(stale412.message, /tải lại/i);

  const stale428 = errors.parseAssignmentWriteError(new ApiError(428, 'PRECONDITION_REQUIRED', []));
  assert.doesNotMatch(stale428.message, /If-Match/);
  assert.equal(stale428.stale, true);
  assert.equal(stale428.reloadSuggested, true);

  const staleHeader = errors.parseAssignmentWriteError(new ApiError(400, 'INVALID_PRECONDITION_HEADER', []));
  assert.doesNotMatch(staleHeader.message, /If-Match/);
  assert.equal(staleHeader.stale, true);
  assert.equal(staleHeader.reloadSuggested, true);

  // Labels for blockedReason & issue
  assert.equal(errors.blockedReasonLabel('SIGNED'), 'Đã khóa ký');
  assert.equal(errors.blockedReasonLabel('SIGNING_UNVERIFIED'), 'Chờ xác minh ký số');
  assert.equal(errors.issueLabel('MISSING'), 'Chưa phân công');
  assert.equal(errors.issueLabel('INVALID'), 'Không hợp lệ');
  assert.equal(errors.issueLabel('SCOPE_CHANGED'), 'Lệch Khoa quản lý');

  // VALIDATION_ERROR with scope REQUEST surfaces request message
  const reqVal = errors.parseAssignmentWriteError(new ApiError(400, 'VALIDATION_ERROR', [], {
    fieldErrors: [{ scope: 'REQUEST', field: 'body', message: 'Lệnh mở đợt không nhận nội dung.' }],
  }));
  assert.equal(reqVal.message, 'Lệnh mở đợt không nhận nội dung.');
  assert.equal(reqVal.reloadSuggested, false);

  // 409 DRL_REASSIGNMENT_BLOCKED (SIGNED + SIGNING_UNVERIFIED)
  const blockedSigned = errors.parseAssignmentWriteError(
    new ApiError(409, 'DRL_REASSIGNMENT_BLOCKED', ['advisorStaffId'], {
      fieldErrors: [{ scope: 'FIELD', field: 'advisorStaffId', code: 'SIGNED', message: 'Blocked' }],
    }),
  );
  assert.equal(blockedSigned.blocked, true);
  assert.equal(blockedSigned.reloadSuggested, true);
  assert.match(blockedSigned.message, /Giáo viên chủ nhiệm/);
  assert.match(blockedSigned.fields.advisorStaffId, /xác nhận\/ký số/);

  const blockedUnverified = errors.parseAssignmentWriteError(
    new ApiError(409, 'DRL_REASSIGNMENT_BLOCKED', ['representativeStaffId'], {
      fieldErrors: [{ scope: 'FIELD', field: 'representativeStaffId', code: 'SIGNING_UNVERIFIED', message: 'Unverified' }],
    }),
  );
  assert.match(blockedUnverified.message, /Đại diện Khoa/);
  assert.match(blockedUnverified.fields.representativeStaffId, /chờ xác minh/);

  // 409 scope changed & published locked & semester not present
  const scopeChanged = errors.parseAssignmentWriteError(new ApiError(409, 'DRL_ROSTER_SCOPE_CHANGED', []));
  assert.equal(scopeChanged.scopeChanged, true);
  assert.equal(scopeChanged.reloadSuggested, true);

  const publishedLocked = errors.parseAssignmentWriteError(new ApiError(409, 'DRL_PUBLISHED_ROSTER_LOCKED', []));
  assert.equal(publishedLocked.reloadSuggested, true);
  assert.match(publishedLocked.message, /công bố/);

  const changeForbiddenCustom = errors.parseAssignmentWriteError(
    new ApiError(409, 'DRL_ROUND_CHANGE_FORBIDDEN', [], { detail: 'Đợt đã chuyển sang Đang mở.' }),
  );
  assert.equal(changeForbiddenCustom.reloadSuggested, true);
  assert.equal(changeForbiddenCustom.message, 'Đợt đã chuyển sang Đang mở.');

  const changeForbiddenFallback = errors.parseAssignmentWriteError(new ApiError(409, 'DRL_ROUND_CHANGE_FORBIDDEN', []));
  assert.equal(changeForbiddenFallback.reloadSuggested, true);
  assert.match(changeForbiddenFallback.message, /trạng thái/i);

  assert.match(errors.assignmentErrorMessage(new ApiError(409, 'DRL_SEMESTER_NOT_PRESENT', [])), /Học kỳ/);

  // 422 empty & no-change
  assert.match(errors.assignmentErrorMessage(new ApiError(422, 'DRL_ROUND_EMPTY', [])), /sinh viên/);
  assert.match(errors.assignmentErrorMessage(new ApiError(422, 'DRL_NO_CHANGE', [])), /không có thay đổi/);

  // 422 unprefixed PUT fields
  const putInvalid = errors.parseAssignmentWriteError(
    new ApiError(422, 'DRL_ROSTER_ASSIGNMENT_INVALID', ['leaderStudentId'], {
      fieldErrors: [
        { scope: 'FIELD', field: 'leaderStudentId', code: 'DRL_ROSTER_ASSIGNMENT_INVALID', message: 'Lớp trưởng phải thuộc lớp đánh giá.' },
      ],
    }),
  );
  assert.equal(putInvalid.fields.leaderStudentId, 'Lớp trưởng phải thuộc lớp đánh giá.');
  assert.equal(putInvalid.reloadSuggested, false);

  // 422 prefixed POST /mo fields resolved against loaded overview
  const openMissing = errors.parseAssignmentWriteError(
    new ApiError(422, 'DRL_ROSTER_ASSIGNMENT_REQUIRED', [
      'classAssignments.801.leaderStudentId',
      'facultyAssignments.10.representativeStaffId',
      'classAssignments.999.advisorStaffId',
    ], {
      fieldErrors: [
        { scope: 'FIELD', field: 'classAssignments.801.leaderStudentId', code: 'DRL_ROSTER_ASSIGNMENT_REQUIRED', message: 'Cần chọn lớp trưởng.' },
        { scope: 'FIELD', field: 'facultyAssignments.10.representativeStaffId', code: 'DRL_ROSTER_ASSIGNMENT_REQUIRED', message: 'Cần chọn đại diện Khoa.' },
        { scope: 'FIELD', field: 'classAssignments.999.advisorStaffId', code: 'DRL_ROSTER_ASSIGNMENT_REQUIRED', message: 'Cần chọn GVCN.' },
      ],
    }),
    overview,
  );
  assert.equal(openMissing.reloadSuggested, true);
  assert.equal(openMissing.issues.length, 3);
  assert.equal(openMissing.issues[0].label, 'Lớp 22T_DT1 — Lớp trưởng');
  assert.equal(openMissing.issues[1].label, 'Khoa Công nghệ Thông tin — Đại diện Khoa');
  assert.equal(openMissing.issues[2].label, 'Lớp #999 — Giáo viên chủ nhiệm');

  // 503 SYNC_*
  const syncErr = errors.parseAssignmentWriteError(new ApiError(503, 'SYNC_IN_PROGRESS', []));
  assert.match(syncErr.message, /đồng bộ/i);
  assert.equal(syncErr.stale, false);

  // Network error
  const netErr = errors.parseAssignmentWriteError(new TypeError('Failed to fetch'));
  assert.match(netErr.message, /kết nối/i);
  assert.equal(errors.parseAssignmentWriteError(new ApiError(504, 'REQUEST_FAILED', [])).reloadSuggested, true);
  assert.equal(syncErr.reloadSuggested, false);
});

test('toStatePanelError preserves raw 403/404 ApiError and wraps other errors with a readable message', () => {
  const err403 = new ApiError(403, 'PERMISSION_DENIED', []);
  const err404 = new ApiError(404, 'RESOURCE_NOT_FOUND', []);
  const err503 = new ApiError(503, 'SYNC_IN_PROGRESS', []);

  assert.equal(formErrors.toStatePanelError(err403, errors.assignmentErrorMessage), err403);
  assert.equal(formErrors.toStatePanelError(err404, errors.assignmentErrorMessage), err404);
  const wrapped503 = formErrors.toStatePanelError(err503, errors.assignmentErrorMessage);
  assert.ok(wrapped503 instanceof Error && !(wrapped503 instanceof ApiError));
  assert.match(wrapped503.message, /đồng bộ/i);
});
