import test from 'node:test';
import assert from 'node:assert/strict';
import { readCouncilSummary, readCouncilPage, mergeDecisions, readCouncil, writeCouncil, councilIntent, COUNCIL_MEDIA } from '../src/features/hocbong/sponsorship/council/api.ts';
import { readMinutes, signingBase, signingMedia, saveMinutesIntent, restoreMinutesIntent } from '../src/features/hocbong/api/minutes-signing.ts';
const key = 'f1380000-1213-4000-8000-000000000001', accountId = 'a1380000-1213-4000-8000-000000000001', tag = '"hbtt-council-' + 'A'.repeat(43) + '"';
const row = () => ({ applicationId: '9007199254740993', studentId: '2', studentCode: 'SYN1', fullName: 'SYN', className: 'SYN class', facultyName: 'SYN Faculty', submissionId: '3', candidateId: '4', provisional: 'TRUNG_TUYEN', waitingCouncil: false, frozenAmount: '9007199254740993', ready: true, decision: 'CAP', amount: '9007199254740993', reason: null });
const view = () => ({ noticeId: '8', title: 'SYN', academicYear: '2026-2027', etag: tag, withdrawalLocked: false, canFreeze: true, canSave: false, canConfirm: false, canExport: false, current: null, history: [], rows: [row()] });
const client = (value, headers = { ETag: tag }) => ({ request: async () => Response.json(value, { headers }) });
test('HB-PERF-11 workflow progress loads only the summary',async()=>{
 const signal=new AbortController().signal;
 const summary={noticeId:'8',current:null,title:'SYN',academicYear:'2026-2027',canExport:false};
 const result=await readCouncilSummary({request:async path=>{assert.match(path,/8\/tong-quan$/);return Response.json(summary);}},'8',signal);
 assert.deepEqual(result,summary);
 await assert.rejects(()=>readCouncilSummary(client(view()),'8',signal));
});
test('HB-PERF-11 validates a filtered last page independently of the revision size', async()=>{
 const page={view:view(),page:2,size:20,total:60,matched:41,granted:1,totalAmount:row().amount};
 const q={page:2,q:'SYN',decision:'CAP',provisional:'',beforeMeeting:false,order:null};
 const result=await readCouncilPage(client(page),'8',q);
 assert.equal(result.total,60);
 for(const bad of [{...page,matched:42},{...page,granted:61},{...page,page:0},{...page,totalAmount:123}])
  await assert.rejects(()=>readCouncilPage(client(bad),'8',q));
});
test('HB-PERF-12 keeps page 1 and 3 edits, all untouched IDs and rejects stale drafts',()=>{
 const full={...view(),rows:Array.from({length:53},(_,i)=>({...row(),applicationId:String(i+1)}))};
 const edits=new Map(['1','46'].map(applicationId=>[applicationId,{applicationId,reason:'X',decision:'KHONG_CAP'}]));
 const rows=mergeDecisions(full,tag,edits);
 assert.equal(rows.length,53);assert.equal(rows[0].decision,'KHONG_CAP');assert.equal(rows[45].reason,'X');assert.equal(rows[21].decision,'CAP');
 assert.throws(()=>mergeDecisions(full,'old',edits));
 assert.throws(()=>mergeDecisions(view(),tag,edits));
});
test('council API retains bigint IDs, exact frozen money and class', async () => { const v = await readCouncil(client(view()), '8'); assert.equal(v.rows[0].amount, '9007199254740993'); assert.equal(v.rows[0].className, 'SYN class'); });
test('council rejects cross notice, stale header, duplicate students and non-string money', async () => { for (const bad of [{ ...view(), noticeId: '9' }, { ...view(), etag: 'wrong' }, { ...view(), rows: [row(), row()] }, { ...view(), rows: [{ ...row(), amount: 9007199254740992 }] }])
    await assert.rejects(() => readCouncil(client(bad), '8')); await assert.rejects(() => readCouncil(client(view(), { ETag: 'wrong' }), '8')); });
test('saved Council intent survives reload with exact decisions for replay', async () => { const v = councilIntent(JSON.parse(JSON.stringify({ noticeId: '8', key, operation: 'luu', etag: tag, rows: [{ applicationId: '1', decision: 'KHONG_CAP', reason: 'Hội đồng thống nhất' }] })), '8'); let sent; await writeCouncil({ request: async (path, init) => { sent = { path, init }; return Response.json(view(), { headers: { ETag: tag } }); } }, v); assert.equal(sent.init.headers['Idempotency-Key'], key); assert.equal(sent.init.headers['If-Match'], tag); assert.equal(sent.init.headers.Accept, COUNCIL_MEDIA); assert.deepEqual(JSON.parse(sent.init.body).rows, v.rows); });
test('Council recovery cannot change notice or inject money, duplicate roots or drop save body', () => { const intent = { noticeId: '8', key, operation: 'luu', etag: tag, rows: [{ applicationId: '1', decision: 'CAP', reason: null }] }; for (const bad of [{ ...intent, noticeId: '9' }, { ...intent, rows: undefined }, { ...intent, rows: [...intent.rows, ...intent.rows] }, { ...intent, rows: [{ ...intent.rows[0], amount: '1' }] }, { ...intent, etag: 'bad' }])
    assert.throws(() => councilIntent(bad, '8')); });
const file = (n = 0) => ({ id: String(900 + n), fileName: 'SYN.pdf', sha256: 'a'.repeat(64) });
function detail(kind = 'tt-minutes') { return { reviewId: '8', roundId: '2', runId: '8', roundName: 'SYN TT', requestId: '100', mode: 'TEST', state: 'waiting', etag: '"hb-' + kind + '-8-AAAAAAAAAAA"', currentStep: 1, canPrepare: false, canSign: true, canRecover: false, configured: true, original: file(), input: file(), steps: [{ order: 1, role: kind === 'tt-minutes' ? 'cv_ctsv' : 'pho_truong_phong', email: kind === 'tt-minutes' ? 'officer.e@dut.udn.vn' : 'staff.c@dut.udn.vn', state: 'waiting', actorId: null, signedAt: null, output: null, geometry: null, errorCode: null }, { order: 2, role: 'pho_hieu_truong', email: 'officer.e@dut.udn.vn', state: 'waiting', actorId: null, signedAt: null, output: null, geometry: null, errorCode: null }] }; }
test('TT signing uses separate namespaces and correct two-role parser', async () => { for (const kind of ['tt-minutes', 'tt-awards']) {
    let path = '';
    const v = detail(kind);
    await readMinutes({ request: async (p) => { path = p; return Response.json(v, { headers: { ETag: v.etag } }); } }, '8', undefined, kind);
    assert.equal(path, signingBase(kind) + '/8');
    assert.ok(signingMedia(kind).Accept.includes('sponsored-'));
} });
test('TT parser rejects KKHT three steps and wrong signer role', async () => { const d = detail(); for (const v of [{ ...d, steps: [...d.steps, { ...d.steps[1], order: 3 }] }, { ...d, steps: [d.steps[0], { ...d.steps[1], role: 'pho_truong_phong' }] }, { ...d, etag: '"hb-minutes-8-AAAAAAAAAAA"' }])
    await assert.rejects(() => readMinutes(client(v, { ETag: v.etag }), '8', undefined, 'tt-minutes')); });
test('TT dossier with no upload is readable and cannot prepare', async () => { const d = { ...detail(), requestId: null, state: 'unprepared', etag: '"hb-tt-minutes-8-new-AAAAAAAAAAA"', canPrepare: false, canSign: false, original: null, input: null, steps: [] }; assert.equal((await readMinutes(client(d, { ETag: d.etag }), '8', undefined, 'tt-minutes')).input, null); await assert.rejects(() => readMinutes(client({ ...d, canPrepare: true }, { ETag: d.etag }), '8', undefined, 'tt-minutes')); });
test('TT and KKHT pending signing storage stay isolated per actor and kind', () => { const data = new Map(), storage = { getItem: (k) => data.get(k) ?? null, setItem: (k, v) => data.set(k, v), removeItem: (k) => data.delete(k) }; const v = { kind: 'tt-minutes', accountId, key, reviewId: '8', order: 0, etag: '"hb-tt-minutes-8-new-AAAAAAAAAAA"' }; saveMinutesIntent(storage, v); assert.deepEqual(restoreMinutesIntent(storage, accountId, 'tt-minutes'), v); assert.equal(restoreMinutesIntent(storage, accountId, 'minutes'), null); assert.equal(restoreMinutesIntent(storage, accountId, 'tt-awards'), null); });
