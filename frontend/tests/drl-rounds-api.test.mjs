import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const resolver = registerTsExtensionHook();

async function load(module) {
  return import(module);
}

const path = '/api/ctsv/drl/quan-ly/dot';
const roundId = '9007199254740993';
const ballotId = '9223372036854775807';
const tag = '"drl-sample-version"';
const signal = new AbortController().signal;
const schedule = {
  selfStartAt: '2026-12-16T18:20:51.1234567Z',
  commonSelfDeadline: '2026-12-19T17:00:00.0000001Z',
  classStartAt: '2026-12-19T17:00:00.0000002Z',
  classDeadline: '2026-12-28T17:00:00.0000003Z',
};

const initialRound = {
  roundId, roundCode: 'RL-1', title: 'Đợt chính', semesterId: '2',
  semesterCode: 'HK261', semesterName: 'Học kỳ 1 năm 2026-2027',
  formVersionId: '3', formCode: 'RL2120', formVersion: 1, formTitle: 'Mẫu chuẩn',
  status: 'DRAFT', allowedActions: ['update'], schedule,
};

const ballot = {
  roundId, classRoundId: '8', evaluationClassId: '42', evaluationClassName: '22T_DT1',
  ballotId, studentId: '5', studentCode: '102220001', studentName: 'Nguyễn Văn A',
  selfConfirmed: false, classLockedAt: null,
  commonSelfDeadline: schedule.commonSelfDeadline, classDeadline: schedule.classDeadline,
  extendedSelfDeadline: null, effectiveSelfDeadline: schedule.commonSelfDeadline,
  allowedActions: ['grantDeadline'],
};

test('untouched local times preserve all seven fractional digits across the Vietnam day boundary', async () => {
  const { toVietnamInput, makeSchedule, needsSubMinuteStep } = await load('../src/features/drl/shared/roundTime.ts');
  const fields = Object.fromEntries(Object.entries(schedule).map(([field, value]) => [field, toVietnamInput(value)]));
  assert.equal(fields.selfStartAt, '2026-12-17T01:20:51.123');
  assert.equal(fields.commonSelfDeadline, '2026-12-20T00:00');
  assert.equal(needsSubMinuteStep(fields.selfStartAt), true);
  assert.equal(needsSubMinuteStep(fields.commonSelfDeadline), false);
  fields.classDeadline = '2026-12-30T08:15';
  assert.deepEqual(makeSchedule(fields, schedule), {
    ...schedule, classDeadline: '2026-12-30T01:15:00.000Z',
  });
});

test('local input rejects normalized impossible dates and compares schedule boundaries at 100 ns', async () => {
  const { fromVietnamInput, makeSchedule, isRoundUtcTime } = await load('../src/features/drl/shared/roundTime.ts');
  assert.equal(fromVietnamInput('2027-02-29T12:00'), null);
  assert.equal(fromVietnamInput('2028-02-29T12:00:00.0123456'), '2028-02-29T05:00:00.0123456Z');
  assert.equal(isRoundUtcTime('2026-12-16T11:00:00.123456700Z'), true);

  const local = {
    selfStartAt: '2026-12-30T00:00:00.0000001',
    commonSelfDeadline: '2026-12-30T00:00:00.0000002',
    classStartAt: '2026-12-30T00:00:00.0000002',
    classDeadline: '2026-12-30T00:00:00.0000003',
  };
  assert.equal(makeSchedule(local).classDeadline, '2026-12-29T17:00:00.0000003Z');
  assert.throws(makeInvalidSchedule, error => error.field === 'classDeadline');
  function makeInvalidSchedule() {
    makeSchedule({ ...local, classDeadline: local.classStartAt });
  }
});

test('a precise conflict readout distinguishes two timestamps with the same millisecond', async () => {
  const { displayVietnamTime } = await load('../src/features/drl/shared/roundTime.ts');
  const earlier = '2026-12-19T17:00:00.123456Z';
  const later = '2026-12-19T17:00:00.1234561Z';
  assert.equal(displayVietnamTime(earlier), displayVietnamTime(later));
  assert.doesNotMatch(displayVietnamTime(earlier), /00:00:00/);
  assert.match(displayVietnamTime('2026-12-16T18:20:51Z'), /01:20:51/);
  assert.match(displayVietnamTime(earlier, true), /00:00:00,123456\b/);
  assert.match(displayVietnamTime(later, true), /00:00:00,1234561\b/);
});

test('round reads preserve a bigint ID and require the action detail to have a strong tag', async () => {
  const { getRound } = await load('../src/features/drl/api/rounds.ts');
  let responseTag = tag;
  const requests = [];
  const client = {
    request: async (url, options) => {
      requests.push({ url, ...options });
      return Response.json(initialRound, { headers: { ETag: responseTag } });
    },
  };
  assert.deepEqual(await getRound(client, roundId, signal), { data: initialRound, etag: tag });
  assert.equal(requests[0].url, path + '/' + roundId);
  assert.equal(requests[0].signal, signal);
  responseTag = 'W/' + tag;
  await assert.rejects(getRound(client, roundId, signal));
  await assert.rejects(getRound(client, '9223372036854775808', signal));
  assert.equal(requests.length, 2);
});

test('deadline PATCH sends null when revoking and refuses a reply for another ballot', async () => {
  const { patchDeadline } = await load('../src/features/drl/api/rounds.ts');
  let snapshot = ballot;
  const requests = [];
  const client = {
    request: async (url, options) => {
      requests.push({ url, ...options });
      return Response.json(snapshot, { headers: { ETag: tag } });
    },
  };
  const payload = { extendedSelfDeadline: null, reason: 'Đã thống nhất thời hạn' };
  assert.deepEqual(await patchDeadline(client, roundId, ballotId, tag, payload), { data: ballot, etag: tag });
  assert.equal(requests[0].url, path + '/' + roundId + '/phieu/' + ballotId + '/han-tu-danh-gia');
  assert.equal(requests[0].headers['If-Match'], tag);
  assert.deepEqual(JSON.parse(requests[0].body), payload);
  snapshot = { ...ballot, ballotId: '100' };
  await assert.rejects(patchDeadline(client, roundId, ballotId, tag, payload));
});

test('deadline results validate both the collection scope and each row against the selected round and filters', async () => {
  const { listDeadlines } = await load('../src/features/drl/api/rounds.ts');
  const reply = {
    items: [{ ...ballot, studentCode: null, studentName: null }],
    page: { number: 1, size: 20, totalElements: 21, totalPages: 2 },
    meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId },
    allowedActions: [],
  };
  const requests = [];
  const client = {
    request: async (url, options) => {
      requests.push({ url: new URL(url, 'https://ctsv.test'), ...options });
      return Response.json(reply);
    },
  };
  const filters = { classRoundId: '8', studentId: '5' };
  assert.deepEqual(await listDeadlines(client, roundId, 1, signal, filters), reply);
  const { url } = requests[0];
  assert.equal(url.pathname, path + '/' + roundId + '/han-tu-danh-gia');
  assert.deepEqual(Object.fromEntries(url.searchParams), { page: '1', size: '20', classRoundId: '8', studentId: '5' });
  reply.items[0].studentId = '17';
  await assert.rejects(listDeadlines(client, roundId, 1, signal, filters));
  reply.items[0].studentId = '5';
  reply.meta.roundId = '7';
  await assert.rejects(listDeadlines(client, roundId, 1, signal, filters));
});

test('creation with the same key verifies the receipt matches its Location', async () => {
  const { createRound } = await load('../src/features/drl/api/rounds.ts');
  const key = '1af87f0d-a04b-49a2-acc6-ac74b9db6952';
  let location = path + '/' + roundId;
  const requests = [];
  const client = {
    request: async (url, options) => {
      requests.push({ url, ...options });
      return Response.json({ roundId }, {
        status: 201, headers: { Location: location, 'Idempotency-Replayed': 'true' },
      });
    },
  };
  const { roundCode, title, semesterId, formVersionId } = initialRound;
  const input = { roundCode, title, semesterId, formVersionId, schedule };
  assert.deepEqual(await createRound(client, key, input), { roundId });
  assert.equal(requests[0].url, path);
  assert.equal(requests[0].headers['Idempotency-Key'], key);
  assert.deepEqual(JSON.parse(requests[0].body), input);
  location = path + '/100';
  await assert.rejects(createRound(client, key, input));
});

test.after(() => resolver.deregister());
