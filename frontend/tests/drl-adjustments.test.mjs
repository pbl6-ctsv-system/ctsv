import assert from 'node:assert/strict';
import test from 'node:test';
import { ApiError } from '../src/shared/auth/auth-client.mjs';
import { importTs } from './drl-import.mjs';

const api = await importTs('../src/features/drl/api/adjustments.ts');
const { setDefaultAuthzHooks } = await importTs('../src/shared/api/http.ts');

const signal = new AbortController().signal;
const target = { roundId: '7', classRoundId: '8', ballotId: '9' };
const score = {
  classRoundId: '8', ballotId: '9', studentId: '11', studentCode: 'DEMO', studentName: 'Sinh viên',
  classTotal: '70.0', lockedClassTotal: '70.0', lockedClassScoreSource: 'LT_CHAM',
  classRating: 'Khá', officeTotal: '0.0', finalScore: '0.0', finalRating: 'Kém',
  published: false, allowedActions: ['adjust', 'correctAdjustment', 'uploadDocument'],
};
const entry = {
  adjustmentId: '9007199254740993', adjustmentNumber: 1, previousScore: '70.0', finalScore: '0.0',
  ballotId: '9', supportingFileId: '12', actorId: '4', reason: 'Đổi', adjustedAt: '2026-12-23T10:00:00Z',
  allowedActions: ['downloadPdf'],
};
const collection = row => ({
  items: [row], allowedActions: [], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 },
  meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: '7' },
});
const client = row => ({ request: async () => Response.json(collection(row)) });

test('adjustment scores preserve zero and reject cross-class or published writes', async () => {
  const read = row => api.adjustmentScores(client(row), target, 0, signal);
  assert.equal((await read(score)).items[0].officeTotal, '0.0');
  await assert.rejects(read({ ...score, finalScore: '70.0' }));
  await assert.rejects(read({ ...score, classRoundId: '11' }));
  await assert.rejects(read({ ...score, published: true }));
  await assert.rejects(read({ ...score, allowedActions: ['review'] }));
});

test('no inline viewing or unrelated ballot in historical proposals', async () => {
  const read = row => api.adjustmentHistory(client(row), target, 0, signal);
  assert.equal((await read(entry)).items[0].adjustmentId, '9007199254740993');
  await assert.rejects(read({ ...entry, allowedActions: ['viewAttachment'] }));
  await assert.rejects(read({ ...entry, ballotId: '10' }));
});

test('correction carries the original key and checks the replay header', async () => {
  const body = { officeTotal: '0', reason: 'Đổi', supportingFileId: '12' };
  const request = async (path, options) => {
    assert.equal(path, '/api/ctsv/drl/quan-ly/dot/7/lop/8/phieu/9/dinh-chinh');
    assert.equal(options.headers['Idempotency-Key'], 'retry-key');
    assert.deepEqual(JSON.parse(options.body), body);
    return Response.json(entry, { headers: { 'Idempotency-Replayed': 'true' } });
  };
  assert.deepEqual(await api.saveAdjustment({ request }, target, true, body, 'retry-key', signal), entry);
  await assert.rejects(api.saveAdjustment({ request: async () => Response.json(entry) }, target, true, body, 'retry-key', signal));
});

test('only classes with a valid faculty signature can enter adjustment', async () => {
  const row = { ...target, className: 'Lớp 23A', classCode: '23A', facultySignedAt: '2026-12-23T10:00:00Z', allowedActions: [] };
  const read = data => api.adjustmentClasses(client(data), target.roundId, 0, signal);
  assert.deepEqual((await read(row)).items, [row]);
  for (const facultySignedAt of [null, undefined, 'invalid', '2026-02-30T12:00:00Z']) {
    await assert.rejects(read({ ...row, facultySignedAt }));
  }
});

test('adjustment requires matching class totals and a known score source', async () => {
  for (const change of [{ classTotal: null }, { classTotal: undefined }, { classTotal: '9,1' }, { classTotal: '71.0' },
    { lockedClassScoreSource: 'UNKNOWN' }]) {
    await assert.rejects(api.adjustmentScores(client({ ...score, ...change }), target, 0, signal));
  }
});

const proposal = new File(['%PDF'], 'a.pdf', { type: 'application/pdf' });
const uploaded = { supportingFileId: '12', fileName: 'a.pdf', contentType: proposal.type, size: '4', sha256: 'a'.repeat(64) };

test('multipart proposal forwards revision and permission loss through shared hooks without forcing JSON', async t => {
  const events = [];
  t.after(setDefaultAuthzHooks({
    onRevision: revision => events.push(revision), onReloadCapabilities: code => events.push(code),
  }));
  const request = async (path, options) => {
    assert.equal(path, '/api/ctsv/drl/quan-ly/dot/7/lop/8/to-trinh');
    assert.equal(options.method, 'POST');
    assert.equal(options.signal, signal);
    assert.equal(options.headers['Idempotency-Key'], 'upload-key');
    assert.equal(new Headers(options.headers).has('Content-Type'), false);
    assert.deepEqual([...options.body.keys()], ['file']);
    assert.equal(await options.body.get('file').text(), '%PDF');
    return Response.json(uploaded, { headers: { 'X-Authz-Revision': '17' } });
  };
  assert.equal(await api.uploadProposal({ request }, target, proposal, 'upload-key', signal), '12');
  const denied = new ApiError(403, 'PERMISSION_REVOKED_OR_CHANGED', [],
    { authzRevision: '18', authzAction: 'RELOAD_CAPABILITIES' });
  await assert.rejects(api.uploadProposal({ request: async () => { throw denied; } }, target, proposal, 'key', signal), denied);
  assert.deepEqual(events, ['17', '18', 'PERMISSION_REVOKED_OR_CHANGED']);
});

test('proposal receipt requires a nonempty file name', async () => {
  for (const fileName of [undefined, null, '  ', 123]) {
    const request = async () => Response.json({ ...uploaded, fileName });
    await assert.rejects(api.uploadProposal({ request }, target, proposal, 'key', signal));
  }
});

test('lookup ignores filters while searching and validates class IDs', async () => {
  const data = collection(score);
  const group = {classRoundId:'8',classCode:'A',className:'21A',facultyRoundId:'2',facultyName:'Khoa'};
  Object.assign(data.meta,{published:false,classes:[group],eligibleCount:2,adjustedCount:1,maxScore:'100.0'});
  const request = async path => {
    const url = new URL(path,'https://test.local');
    assert.ok(url.pathname.endsWith('/7/phieu-dieu-chinh'));
    assert.equal(url.searchParams.get('keyword'),'DEMO');
    assert.equal(url.searchParams.has('classRoundId'),false);
    return Response.json(data);
  };
  const lookup = () => api.lookupScores({request},'7',{keyword:' DEMO ',classRoundId:'99',page:0,size:20},signal);
  assert.equal((await lookup()).items[0].officeTotal,'0.0');
  data.meta.published=true;
  await assert.rejects(lookup());
  data.items[0]={...score,published:true,allowedActions:[]};
  assert.equal((await lookup()).items[0].finalScore,'0.0');
  group.classRoundId='88';
  await assert.rejects(lookup());
});
