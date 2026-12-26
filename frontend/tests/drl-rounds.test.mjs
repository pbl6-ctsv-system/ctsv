import assert from 'node:assert/strict';
import test from 'node:test';
import { ApiError } from '../src/shared/auth/auth-client.mjs';
import { importTs } from './drl-import.mjs';

const time = await importTs('../src/features/drl/shared/roundTime.ts');
const api = await importTs('../src/features/drl/api/rounds.ts');
const errs = await importTs('../src/features/drl/rounds/roundErrors.ts');
const { roundShortcut, checkSchedule, displaySchedule, suggestRoundTitle } = await importTs('../src/features/drl/rounds/roundPresentation.ts');
const { semesterLabel } = await importTs('../src/features/drl/shared/semester.ts');
const { readyForPublication } = await importTs('../src/features/drl/api/publication.ts');

test('DateTimeField normalizes short entries and keeps exact ordering at the shared boundary', () => {
  assert.equal(time.normalizeEntry(' 5/1/2027 8:00 '), '05/01/2027 08:00');
  assert.equal(time.normalizeEntry('050120270800'), '05/01/2027 08:00');
  assert.equal(time.normalizeEntry('5/1/2027 8:00:03'), '05/01/2027 08:00:03');
  assert.equal(time.normalizeEntry('31/02/2027 08:00'), '31/02/2027 08:00');
  const min = '2027-01-05T01:00:00.0000001Z';
  assert.equal(time.timeLimitIssue(min, { min, max: min }), '');
  assert.ok(time.timeLimitIssue(min, { min, minExclusive: true }));
  assert.ok(time.timeLimitIssue('2027-01-05T01:00:00Z', { min }));
  assert.ok(time.timeLimitIssue('2027-01-05T01:00:00.0000002Z', { max: min }));
  assert.ok(time.timeLimitIssue('2000-01-01T00:00:00Z', { afterNow: true }));
});

const BASE = '/api/ctsv/drl/quan-ly/dot';
const TAG = '"drl-round-9007199254740993-v1-0000000000000001-aaaa"';
const SCHEDULE_TAG = '"drl-schedule-9007199254740993-v1-0000000000000001"';
const KEY = 'f33fcd78-f6ac-4752-b8d8-8575ede20999';

const SAMPLE_SCHEDULE = {
  selfStartAt: '2026-10-01T17:00:00.1234567Z',
  commonSelfDeadline: '2026-10-10T16:59:00.0000000Z',
  classStartAt: '2026-10-11T00:00:00.0000000Z',
  classDeadline: '2026-10-20T16:59:00.0000000Z',
};

const SAMPLE_ROUND = {
  roundId: '9007199254740993',
  roundCode: 'DRL-2520-01',
  title: 'Đợt đánh giá HK II 2025–2026',
  semesterId: '2520',
  semesterCode: '2520',
  semesterName: 'Học kỳ II 2025–2026',
  formVersionId: '41',
  formCode: 'RL2120',
  formVersion: 1,
  formTitle: 'Biểu mẫu RL2120',
  status: 'OPEN',
  allowedActions: ['update'],
  schedule: SAMPLE_SCHEDULE,
  scheduleTag: SCHEDULE_TAG,
};

const SAMPLE_DEADLINE = {
  roundId: '9007199254740993',
  classRoundId: '100',
  evaluationClassId: '200',
  evaluationClassName: '22T_DT1',
  ballotId: '9007199254740995',
  studentId: '300',
  studentCode: '102220001',
  studentName: 'Nguyễn Văn An',
  selfConfirmed: false,
  classLockedAt: null,
  commonSelfDeadline: '2026-10-10T16:59:00.0000000Z',
  classDeadline: '2026-10-20T16:59:00.0000000Z',
  extendedSelfDeadline: null,
  effectiveSelfDeadline: '2026-10-10T16:59:00.0000000Z',
  allowedActions: ['grantDeadline'],
};

test('untouched Vietnam inputs preserve all 7 fractional digits across the UTC+7 day boundary', () => {
  const utc = '2026-10-01T17:00:00.1234567Z'; // 2026-10-02 00:00 VN
  const vnInput = time.utcToVnInput(utc);
  assert.equal(vnInput, '2026-10-02T00:00');
  assert.equal(time.vnInputToUtc(vnInput, utc), utc);
  assert.equal(time.formatVnDateTime(utc), '02/10/2026 00:00');
  assert.equal(time.formatVnPrecise(utc), '02/10/2026 00:00:00.1234567');
});

test('local time validation rejects impossible dates and compares boundaries at 100 ns precision', () => {
  assert.equal(time.vnInputToUtc('2026-02-30T10:00'), null);
  assert.equal(time.vnInputToUtc('2026-04-31T10:00'), null);
  assert.equal(time.vnInputToUtc('2026-10-02T24:00'), null);
  assert.equal(time.parseUtcTicks('2026-02-29T00:00:00Z'), null);
  assert.equal(
    time.compareUtc('2026-10-10T16:59:00.0000000Z', '2026-10-10T16:59:00.0000001Z'),
    -1,
  );
  assert.equal(
    time.formatVnPrecise('2026-10-10T16:59:00.0000001Z'),
    '10/10/2026 23:59:00.0000001',
  );

  const invalidOrder = time.validateScheduleDraft({
    selfStartAt: '2026-10-10T10:00',
    commonSelfDeadline: '2026-10-10T10:00',
    classStartAt: '2026-10-09T10:00',
    classDeadline: '2026-10-09T10:00',
  });
  assert.equal(invalidOrder.utc, null);
  assert.ok(invalidOrder.errors['schedule.commonSelfDeadline']);
  assert.ok(invalidOrder.errors['schedule.classStartAt']);
  assert.ok(invalidOrder.errors['schedule.classDeadline']);

  // C5 boundary: commonSelfDeadline === classStartAt MUST be valid (KetThucSV <= BatDauLop)
  const equalBoundary = time.validateScheduleDraft({
    selfStartAt: '2026-10-01T07:00',
    commonSelfDeadline: '2026-10-10T10:00',
    classStartAt: '2026-10-10T10:00',
    classDeadline: '2026-10-20T23:59',
  });
  assert.deepEqual(equalBoundary.errors, {});
  assert.ok(equalBoundary.utc);
  assert.equal(equalBoundary.utc.commonSelfDeadline, equalBoundary.utc.classStartAt);
});

test('getRound preserves bigint IDs, accepts auxiliary metadata without schedule, and enforces strong ETag for writable details', async () => {
  const signal = new AbortController().signal;
  const okClient = {
    request: async () => Response.json(SAMPLE_ROUND, { headers: { ETag: TAG } }),
  };
  const loaded = await api.getRound(okClient, '9007199254740993', signal);
  assert.equal(loaded.detail.roundId, '9007199254740993');
  assert.equal(loaded.etag, TAG);
  assert.equal(loaded.detail.scheduleTag, SCHEDULE_TAG);
  for (const scheduleTag of [undefined, 'W/"weak"']) {
    await assert.rejects(api.getRound({
      request: async () => Response.json({ ...SAMPLE_ROUND, scheduleTag }, { headers: { ETag: TAG } }),
    }, SAMPLE_ROUND.roundId, signal), /phiên bản/);
  }

  // Writable detail missing ETag must reject
  await assert.rejects(
    api.getRound({ request: async () => Response.json(SAMPLE_ROUND) }, '9007199254740993', signal),
    { name: 'Error', message: 'Thiếu phiên bản hợp lệ. Hãy đọc lại dữ liệu.' },
  );

  // Auxiliary read-only detail (no schedule, no allowedActions, no ETag) succeeds
  const auxRound = { ...SAMPLE_ROUND, allowedActions: [] };
  delete auxRound.schedule;
  delete auxRound.scheduleTag;
  const aux = await api.getRound({ request: async () => Response.json(auxRound) }, '9007199254740993', signal);
  assert.equal(aux.detail.schedule, undefined);
  assert.equal(aux.etag, null);

  // Mismatched ID rejects
  await assert.rejects(
    api.getRound(okClient, '9007199254740994', signal),
    { name: 'Error', message: 'Dữ liệu đợt đánh giá không khớp với đợt đã chọn.' },
  );
});

test('createRound verifies 201, exact Location, Idempotency-Replayed, and valid bigint receipt without raw TypeError', async () => {
  const payload = {
    roundCode: 'DRL-2520-01',
    title: 'Đợt HK II',
    semesterId: '2520',
    formVersionId: '41',
    schedule: SAMPLE_SCHEDULE,
  };
  const seen = [];
  const goodClient = {
    request: async (url, options) => {
      seen.push({ url, options });
      return Response.json(
        { roundId: '9007199254740993' },
        {
          status: 201,
          headers: { Location: `${BASE}/9007199254740993`, 'Idempotency-Replayed': 'false' },
        },
      );
    },
  };
  const receipt = await api.createRound(goodClient, KEY, payload);
  assert.deepEqual(receipt, { roundId: '9007199254740993', replayed: false });
  assert.equal(seen[0].options.headers['Idempotency-Key'], KEY);

  for (const badResponse of [
    Response.json({ roundId: '9007199254740993' }, { status: 200, headers: { Location: `${BASE}/9007199254740993`, 'Idempotency-Replayed': 'false' } }),
    Response.json({ roundId: '9007199254740993' }, { status: 201, headers: { 'Idempotency-Replayed': 'false' } }),
    Response.json({ roundId: '9007199254740993' }, { status: 201, headers: { Location: `${BASE}/9007199254740993` } }),
    Response.json({ roundId: '9007199254740993' }, { status: 201, headers: { Location: `${BASE}/123`, 'Idempotency-Replayed': 'false' } }),
    Response.json(null, { status: 201, headers: { Location: `${BASE}/9007199254740993`, 'Idempotency-Replayed': 'false' } }),
  ]) {
    await assert.rejects(
      api.createRound({ request: async () => badResponse }, KEY, payload),
      { name: 'Error', message: 'Chưa xác minh được biên nhận lập đợt đánh giá.' },
    );
  }
});

test('personal deadlines need no ETag, send null on revocation and reject mixed round or ballot identities', async () => {
  const requests = [];
  const client = {
    request: async (url, options) => {
      requests.push({ url, options });
      return Response.json(SAMPLE_DEADLINE);
    },
  };
  const revoked = await api.patchDeadline(client, '9007199254740993', '9007199254740995', {
    extendedSelfDeadline: null,
    reason: 'Hủy gia hạn theo yêu cầu',
  });
  assert.equal(revoked.extendedSelfDeadline, null);
  assert.equal(requests[0].options.method, 'PATCH');
  assert.equal(requests[0].options.headers['If-Match'], undefined);
  assert.deepEqual(JSON.parse(requests[0].options.body), {
    extendedSelfDeadline: null,
    reason: 'Hủy gia hạn theo yêu cầu',
  });

  await assert.rejects(
    api.patchDeadline(
      { request: async () => Response.json({ ...SAMPLE_DEADLINE, ballotId: '999' }) },
      '9007199254740993',
      '9007199254740995',
      { extendedSelfDeadline: null, reason: 'Hủy gia hạn theo yêu cầu' },
    ),
    { name: 'Error', message: 'Dữ liệu hạn tự đánh giá không khớp với phiếu đã chọn.' },
  );

  const signal = new AbortController().signal;
  assert.deepEqual(await api.getDeadline(client, SAMPLE_DEADLINE.roundId, SAMPLE_DEADLINE.ballotId, signal), SAMPLE_DEADLINE);
  assert.equal(requests[1].options.headers['If-Match'], undefined);
  await assert.rejects(
    api.getDeadline(
      { request: async () => Response.json({ ...SAMPLE_DEADLINE, roundId: '999' }) },
      '9007199254740993',
      '9007199254740995',
      signal,
    ),
    { name: 'Error', message: 'Dữ liệu hạn tự đánh giá không khớp với phiếu đã chọn.' },
  );
});

test('listDeadlines verifies collection scope and filter invariants on every returned row', async () => {
  const signal = new AbortController().signal;
  const pageEnvelope = (items) => ({
    items,
    page: { number: 0, size: 20, totalElements: items.length, totalPages: items.length ? 1 : 0 },
    allowedActions: [],
    meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: '9007199254740993' },
  });

  const ok = await api.listDeadlines(
    { request: async () => Response.json(pageEnvelope([SAMPLE_DEADLINE])) },
    '9007199254740993',
    { page: 0, size: 20, classRoundId: '100', studentId: '300' },
    signal,
  );
  assert.equal(ok.items.length, 1);

  await assert.rejects(
    api.listDeadlines(
      { request: async () => Response.json(pageEnvelope([{ ...SAMPLE_DEADLINE, studentId: '999' }])) },
      '9007199254740993',
      { page: 0, size: 20, studentId: '300' },
      signal,
    ),
    { name: 'Error', message: 'Dữ liệu gia hạn không khớp bộ lọc sinh viên đang chọn.' },
  );
});

test('an unanswered schedule write requires reconciliation before the manager may write again', () => {
  for (const error of [new TypeError('Failed to fetch'), new ApiError(504, 'REQUEST_FAILED')]) {
    const parsed = errs.parseRoundWriteError(error, new Set(['reason']));
    assert.equal(parsed.uncertain, true);
    assert.equal(parsed.stale, false);
  }
});

test('roundErrors classifies 412 stale, SYNC_* non-uncertain, network errors, and multi-cause DRL details cleanly', () => {
  const fields = new Set(['reason']);
  const stale = errs.parseRoundWriteError(
    new ApiError(412, 'ETAG_MISMATCH', [], { detail: 'raw english stale' }),
    fields,
  );
  assert.equal(stale.stale, true);
  assert.equal(stale.uncertain, false);
  assert.match(stale.message, /tải lại bản mới nhất/i);

  for (const err of [
    new ApiError(428, 'PRECONDITION_REQUIRED', []),
    new ApiError(400, 'INVALID_PRECONDITION_HEADER', []),
  ]) {
    const pre = errs.parseRoundWriteError(err, fields);
    assert.equal(pre.stale, true);
    assert.equal(pre.uncertain, false);
  }

  const uncertain = errs.parseRoundWriteError(
    new ApiError(409, 'IDEMPOTENCY_IN_PROGRESS', [], { detail: 'raw busy' }),
    fields,
  );
  assert.equal(uncertain.uncertain, true);
  assert.match(uncertain.message, /mã giao dịch đang được xử lý/i);

  // All 4 503 SYNC_* gate codes reject before DB write -> never uncertain, always specific Vietnamese copy
  for (const code of ['SYNC_IN_PROGRESS', 'SYNC_BASELINE_REQUIRED', 'SYNC_DATA_INCONSISTENT', 'SYNC_EPOCH_MISMATCH']) {
    const syncErr = errs.parseRoundWriteError(new ApiError(503, code, [], { detail: 'gate' }), fields);
    assert.equal(syncErr.uncertain, false, `${code} must not lock form as uncertain`);
    assert.match(syncErr.message, /đồng bộ/i);
  }

  // Raw browser network/timeout failures must normalize to Vietnamese without leaking English
  const netErr = errs.parseRoundWriteError(new TypeError('Failed to fetch'), fields);
  assert.equal(netErr.uncertain, true);
  assert.equal(netErr.message.includes('Failed to fetch'), false);
  assert.match(netErr.message, /kết nối/i);

  // Multi-cause DRL conflict preserves specific Vietnamese backend detail
  const conflict = errs.parseRoundWriteError(
    new ApiError(409, 'DRL_PERSONAL_DEADLINE_CONFLICT', [], {
      detail: 'Sinh viên đã xác nhận điểm tự đánh giá.',
    }),
    fields,
  );
  assert.equal(conflict.message, 'Sinh viên đã xác nhận điểm tự đánh giá.');

  const hiddenField = errs.parseRoundWriteError(
    new ApiError(400, 'VALIDATION_ERROR', ['unknownField'], {
      detail: 'bad',
      fieldErrors: [{ scope: 'FIELD', field: 'unknownField', message: 'Chi tiết lỗi từ máy chủ.' }],
    }),
    fields,
  );
  assert.equal(hiddenField.message, 'Chi tiết lỗi từ máy chủ.');
  assert.deepEqual(hiddenField.fields, {});
});

test('listRounds sends year and half before paging and rejects impossible management totals', async () => {
  const item = { ...SAMPLE_ROUND, scope: { studentCount: 14000, facultyCount: 9, classCount: 396, missingCount: 4 } };
  const collection = {
    items: [item], page: { number: 0, size: 10, totalPages: 1, totalElements: 1 }, allowedActions: ['create'],
    meta: { moduleCode: 'DRL', scope: 'QUAN_LY', academicYears: [2026, 2025] },
  };
  const client = {
    request: async url => {
      const params = new URL(url, 'https://test.local').searchParams;
      assert.equal(params.get('academicYear'), '2025');
      assert.equal(params.get('semesterHalf'), '2');
      return Response.json(collection);
    },
  };
  const list = () => api.listRounds(client, { page: 0, size: 10, academicYear: 2025, semesterHalf: 2 }, new AbortController().signal);
  const response = await list();
  assert.equal(response.items[0].scope.studentCount, 14000);
  assert.deepEqual(response.meta.academicYears, [2026, 2025]);
  item.scope.missingCount = -1;
  await assert.rejects(list(), /Dữ liệu danh sách/);
});

test('editing a draft sends the schedule tag while deleting the emptied draft requires the latest detail ETag', async () => {
  const requests = [];
  const title = 'Đợt mới';
  const body = { title, schedule: SAMPLE_SCHEDULE };
  const client = { request: async (url, { method, body: raw, headers }) => {
    requests.push([url, method, headers['If-Match'], JSON.parse(raw)]);
    return method === 'DELETE' ? new Response(null, { status: 204 })
      : Response.json({ ...SAMPLE_ROUND, status: 'DRAFT', title, scheduleTag: '"schedule-2"', allowedActions: ['update', 'delete'] },
        { headers: { ETag: '"v2"' } });
  } };
  const round = SAMPLE_ROUND.roundId;
  const result = await api.editDraftRound(client, { ...SAMPLE_ROUND, status: 'DRAFT' }, body);
  assert.equal(result.detail.title, title);
  assert.equal(result.detail.scheduleTag, '"schedule-2"');
  assert.ok(result.detail.allowedActions.includes('delete'));
  const reason = 'Nhầm biểu mẫu';
  await api.deleteDraftRound(client, round, result.etag, reason);
  await assert.rejects(api.deleteDraftRound(client, round, 'W/"v2"', reason), /phiên bản/);
  assert.deepEqual(requests, [
    [BASE + '/' + round, 'PATCH', SCHEDULE_TAG, body],
    [BASE + '/' + round, 'DELETE', '"v2"', { reason }],
  ]);
});

test('changing an open schedule sends its own quoted tag, never the whole round ETag', async () => {
  const payload = { schedule: SAMPLE_SCHEDULE, reason: 'Điều chỉnh kế hoạch' };
  const client = { request: async (url, { method, body, headers }) => {
    assert.equal(url, BASE + '/' + SAMPLE_ROUND.roundId + '/lich');
    assert.equal(method, 'PATCH');
    assert.equal(headers['If-Match'], SCHEDULE_TAG);
    assert.deepEqual(JSON.parse(body), payload);
    return Response.json({ ...SAMPLE_ROUND, scheduleTag: '"schedule-2"' }, { headers: { ETag: '"v2"' } });
  } };
  const result = await api.patchRoundSchedule(client, SAMPLE_ROUND, payload);
  assert.equal(result.detail.scheduleTag, '"schedule-2"');
  assert.equal(result.etag, '"v2"');
});

test('title and deletion conflicts explain the corrective action without requesting a technical round code', () => {
  const titleError = errs.parseRoundWriteError(new ApiError(409, 'DRL_ROUND_TITLE_EXISTS'), new Set(['title']));
  assert.match(titleError.fields.title, /Tên đợt.+học kỳ/);
  const deleteError = errs.parseRoundWriteError(new ApiError(409, 'DRL_ROUND_DELETE_FORBIDDEN'), new Set());
  assert.match(deleteError.message, /không thể xóa/i);
  assert.match(deleteError.message, /danh sách xét.*trống/i);
});

test('draft shortcuts prioritize expired schedules, then selection, assignment and opening checks', () => {
  const draft = { ...SAMPLE_ROUND, status: 'DRAFT', scope: { studentCount: 0, missingCount: 2 } };
  const end = Date.parse(SAMPLE_SCHEDULE.commonSelfDeadline);
  assert.equal(roundShortcut(draft, true, end).tab, 'lich');
  assert.equal(roundShortcut(draft, true, end - 1).label, 'Chọn sinh viên');
  draft.scope.studentCount = 2000;
  assert.equal(roundShortcut(draft, true, end - 1).label, 'Hoàn thiện phân công');
  draft.scope.missingCount = 0;
  assert.equal(roundShortcut(draft, true, end).label, 'Điều chỉnh lịch');
  assert.equal(roundShortcut(draft, true, end - 1).check, true);
  assert.equal(roundShortcut(draft, false, end - 1).tab, 'lich');
  assert.deepEqual(roundShortcut(draft, false, end, true, true), {label: 'Xem danh sách xét', tab: 'danh-sach-xet'});
  assert.equal(roundShortcut({ ...draft, status: 'OPEN' }, true, end).label, 'Vào quản lý');
  assert.equal(roundShortcut({ ...draft, status: 'OPEN' }, true, end, true).tab, 'cong-bo');
  assert.equal(roundShortcut({ ...draft, status: 'OPEN' }, true, end, false).tab, 'danh-sach-xet');
  assert.equal(roundShortcut({ ...draft, status: 'PUBLISHED' }, true, end).label, 'Tra cứu');
});

test('Vietnam date entry handles pasted digits, validates impossible dates and preserves the existing 100 ns timestamp on a rename', () => {
  const displayed = {
    selfStartAt: '021020260000', commonSelfDeadline: '10/10/2026 23:59',
    classStartAt: '11/10/2026 7:00', classDeadline: '20/10/2026 23:59',
  };
  assert.deepEqual(checkSchedule(displayed, SAMPLE_SCHEDULE).utc, SAMPLE_SCHEDULE);
  assert.equal(checkSchedule({ ...displayed, selfStartAt: '31/02/2026 17:00' }).utc, null);
  assert.equal(checkSchedule({ ...displayed, classDeadline: '20/10/2026 24:59' }).utc, null);
  assert.equal(checkSchedule({ ...displayed, classDeadline: '20/10/2026 07:3' }).utc, null);
  assert.equal(semesterLabel({ semesterCode: '2520' }), 'Học kỳ II · 2025–2026');
  assert.equal(semesterLabel({ semesterCode: '2610' }), 'Học kỳ I · 2026–2027');
});
test('new rounds reject a start at the current minute, existing drafts can reschedule after it', () => {
  const fields = displaySchedule(SAMPLE_SCHEDULE);
  const atStart = Date.parse('2026-10-01T17:00:00Z');
  assert.equal(checkSchedule(fields, undefined, atStart).utc, null);
  assert.match(checkSchedule(fields, undefined, atStart).errors['schedule.selfStartAt'], /sau giờ/);
  assert.equal(checkSchedule(fields, undefined, atStart - 1).utc.selfStartAt, '2026-10-01T17:00:00.0000000Z');
  assert.deepEqual(checkSchedule(fields, SAMPLE_SCHEDULE, atStart + 8640000000).utc, SAMPLE_SCHEDULE);
});
test('publication dates must be valid UTC and belong to published rounds', () => {
  for (const [status, publishedAt] of [['OPEN', '2026-01-01T00:00:00Z'], ['PUBLISHED', 'oops']]) {
    assert.throws(() => api.parseRoundDetail({ ...SAMPLE_ROUND, status, publishedAt }, SAMPLE_ROUND.roundId, TAG));
  }
});

test('publication readiness requires every handoff, faculty and valid result, independent of self-confirmations', () => {
  const base = { classCount: 2, sentCount: 2, signedCount: 2, confirmedCount: 2,
    facultyCount: 1, completedFacultyCount: 1, ballotCount: 65, validResultCount: 65 };
  assert.equal(readyForPublication(base), true);
  for (const key of Object.keys(base)) assert.equal(readyForPublication({ ...base, [key]: 0 }), false);
});

test('create suggests an academic year and half only for recognized main semester codes', () => {
  assert.equal(suggestRoundTitle('2610'), 'Đánh giá rèn luyện học kỳ I năm học 2026–2027');
  assert.equal(suggestRoundTitle('2520'), 'Đánh giá rèn luyện học kỳ II năm học 2025–2026');
  for (const code of [undefined, '', '2630', 'other']) assert.equal(suggestRoundTitle(code), '');
});
