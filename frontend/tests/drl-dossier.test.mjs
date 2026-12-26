import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';
const api = await importTs('../src/features/drl/api/dossier.ts');
const model = await importTs('../src/features/drl/dossier/meetingModel.ts');
const signal = () => new AbortController().signal;
const client = data => ({ request: async () => new Response(JSON.stringify(data)) });
const saved = { startedAt: '2026-12-20T18:30:00Z', endedAt: '2026-12-20T18:30:00Z', location: 'Phòng A', content: null, recommendations: null };
const meeting = { classRoundId: '81', classLockedAt: null, dossierCreatedAt: null, serverTime: '2026-12-21T00:00:00Z', meeting: saved, participants: { classLeaderName: null, advisorName: null }, attendanceSummary: { studentCount: 2, presentCount: 1, excusedAbsentCount: 0, unexcusedAbsentCount: 0, unmarkedCount: 1 }, allowedActions: ['update'] };
const notCreated = { classRoundId: '81', classLockedAt: null, dossierCreatedAt: null, serverTime: meeting.serverTime, dataSnapshotSha256: null, documents: [], readiness: { blockingReasons: ['CLASS_NOT_LOCKED'], missingMeetingFields: [], unmarkedCount: 0 }, allowedActions: [] };
test('meeting times use Vietnam timezone through midnight and a partial patch sends only changed fields', () => {
  assert.equal(model.meetingPatch({...model.meetingDraft(saved),endedAt:'2027-02-31T09:00'},saved).errors.endedAt,'Thời gian chưa hợp lệ.');
  assert.equal(model.meetingTimeInput(saved.startedAt), '2026-12-21T01:30');
  const draft = model.meetingDraft(saved);
  assert.deepEqual(model.meetingPatch({ ...draft, location: 'Phòng B', recommendations: '' }, saved), { errors: {}, body: { location: 'Phòng B' } });
  assert.deepEqual(model.meetingPatch({ ...draft, startedAt: '' }, saved), { errors: {}, body: { startedAt: null } });
  assert.deepEqual(model.meetingPatch({ ...draft, startedAt: '2026-12-21T01:00' }, saved), { errors: {}, body: { startedAt: '2026-12-20T18:00:00.000Z' } });
});
test('meeting merge accepts equal timestamps and rejects only a reversed completed interval', () => {
  const draft = model.meetingDraft(saved);
  assert.deepEqual(model.meetingPatch(draft, saved), { errors: {}, body: {} });
  assert.equal(model.meetingPatch({ ...draft, endedAt: '2026-12-21T01:29' }, saved).body, undefined);
  assert.ok(model.meetingPatch({ ...draft, endedAt: '2026-12-21T01:29' }, saved).errors.endedAt);
});
test('meeting adapter rejects a different class and inconsistent whole-class counts', async () => {
  assert.equal((await api.getMeeting(client(meeting), '81', signal())).meeting.content, null);
  await assert.rejects(api.getMeeting(client({ ...meeting, classRoundId: '82' }), '81', signal()));
  await assert.rejects(api.getMeeting(client({ ...meeting, attendanceSummary: { ...meeting.attendanceSummary, presentCount: 2 } }), '81', signal()));
  await assert.rejects(api.getMeeting(client({ ...meeting, meeting: { ...saved, recommendations: undefined } }), '81', signal()));
});
test('attendance adapter preserves unmarked separately from present and validates server pages', async () => {
  let path;
  const row = { ballotId: '71', studentId: '51', studentCode: '00123', studentName: null, attendanceStatus: null, allowedActions: ['update'] };
  const data = { items: [row], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, meta: { moduleCode: 'DRL', scope: 'LOP' }, allowedActions: ['update'] };
  const result = await api.listAttendance({ request: async value => { path = value; return new Response(JSON.stringify(data)); } }, '81', 'UNMARKED', '00123', 0, 20, signal());
  assert.equal(result.items[0].attendanceStatus, null);
  assert.match(path, /\/81\/diem-danh\?.*status=UNMARKED&keyword=00123/);
  await assert.rejects(api.listAttendance(client({ ...data, items: [{ ...row, attendanceStatus: 0 }] }), '81', 'ALL', '', 0, 20, signal()));
});
test('write requests target the assigned class without a version or idempotency key', async () => {
  const calls = [];
  const writer = { request: async (path, options) => { calls.push({ path, ...options }); return new Response(null, { status: 204 }); } };
  await api.saveMeeting(writer, '81', { content: null });
  await api.saveAttendance(writer, '81', [{ ballotId: '71', attendanceStatus: null }]);
  assert.deepEqual(calls.map(call => [call.method, JSON.parse(call.body)]), [['PATCH', { content: null }], ['PATCH', { items: [{ ballotId: '71', attendanceStatus: null }] }]]);
  for (const call of calls) { assert.equal(call.headers['If-Match'], undefined); assert.equal(call.headers['Idempotency-Key'], undefined); }
});
test('dossier adapter rejects an incomplete claimed success and POST does not send draft data', async () => {
  assert.equal((await api.getDossier(client(notCreated), '81', signal())).dossierCreatedAt, null);
  await assert.rejects(api.getDossier(client({ ...notCreated, dossierCreatedAt: meeting.serverTime, readiness: null }), '81', signal()));
  const calls = [];
  await assert.rejects(api.generateDossier({ request: async (path, options) => { calls.push({ path, ...options }); return new Response(JSON.stringify(notCreated), { status: 200 }); } }, '81'));
  assert.equal(calls.length, 1);
  assert.equal(calls[0].method, 'POST');
  assert.equal(calls[0].body, undefined);
});

function createdDossier() {
  const document = (documentType, title, id, roles) => ({
    documentId: String(id), documentVersionId: String(10 + id), documentType, title, layoutVersion: 'drl-dossier-1',
    file: { fileId: String(20 + id), fileName: title + '.pdf', contentType: 'application/pdf', size: '2000',
      sha256: String(id).repeat(64), pageCount: 1, allowedActions: ['viewAttachment'] },
    signingSlots: roles.map((signerRole, index) => ({ slotId: String(30 * id + index), signerRole,
      page: 1, x: 120 * index, y: 10, width: 100, height: 40, state: 'PREPARED', allowedActions: [] })),
    allowedActions: ['viewAttachment']
  });
  return { ...notCreated, classLockedAt: saved.endedAt, dossierCreatedAt: meeting.serverTime,
    dataSnapshotSha256: 'a'.repeat(64), readiness: null, documents: [
      document('BIEN_BAN', 'Biên bản', 1, ['lop_truong', 'gvcn']),
      document('BANG_TONG_HOP', 'Bảng tổng hợp', 2, ['lop_truong', 'gvcn', 'khoa'])
    ] };
}

test('dossier readback preserves the current signing state on each PDF', async () => {
  const dossier = createdDossier();
  for (const state of ['PREPARED', 'IN_PROGRESS', 'PENDING_RECONCILIATION', 'PENDING_SAVE', 'SIGNED']) {
    dossier.documents[0].signingSlots[0].state = state;
    const result = await api.getDossier(client(dossier), '81', signal());
    assert.equal(result.documents[0].signingSlots[0].state, state);
    assert.equal(result.documents[1].signingSlots[0].state, 'PREPARED');
  }
});

test('dossier keeps unknown historical state null and rejects malformed slots after signing', async () => {
  const historical = createdDossier();
  historical.documents[0].layoutVersion = null;
  historical.documents[0].signingSlots[0].state = null;
  assert.equal((await api.getDossier(client(historical), '81', signal())).documents[0].signingSlots[0].state, null);
  for (const invalid of [{ state: 'FAILED' }, { state: undefined }, { state: ['SIGNED'] }, { page: 2 }, { x: null }, { width: 0 }, { allowedActions: null }]) {
    const dossier = createdDossier();
    Object.assign(dossier.documents[0].signingSlots[0], { state: 'SIGNED' }, invalid);
    await assert.rejects(api.getDossier(client(dossier), '81', signal()), /Hồ sơ chưa đầy đủ/);
  }
});
