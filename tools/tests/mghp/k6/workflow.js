import http from 'k6/http';
import exec from 'k6/execution';
import { check, sleep } from 'k6';
import { Counter, Rate, Trend } from 'k6/metrics';

const fixture = JSON.parse(open(__ENV.MGHP_QUALITY_LOAD_DIR.replace(/\\/g, '/') + '/ready.json'));
const pdf = open(__ENV.MGHP_QUALITY_PDF.replace(/\\/g, '/'), 'b');
const mode = fixture.mode;
const combined = ['stress', 'spike', 'smoke'].includes(mode);
const studentVus = mode === 'stress' ? 100 : mode === 'spike' ? 200 : mode === 'baseline-students' ? 1 : 9;
const windowSeconds = mode === 'stress' ? 900 : mode === 'spike' ? 600 : mode === 'baseline-staff' ? 120 : 90;
const manager = '/api/ctsv/mghp/quan-ly';
const personal = '/api/ctsv/mghp/ca-nhan';
const latency = new Trend('mghp_latency', true);
const errors = new Rate('mghp_unexpected_errors');
const requests = new Counter('mghp_requests');
const successfulRequests = new Counter('mghp_successful_requests');
const uploadRetries = new Counter('mghp_upload_retries');
const registrations = new Counter('mghp_registered');
const completions = new Counter('mghp_council_completed');
const fatal = new Counter('mghp_fatal');
const business = new Counter('mghp_business_operations');
const clock = new Trend('mghp_wall_clock');
const states = {};
let assignedStudent=null;
let assignedDrain=null;

const stressStages = [
  { duration: '2m', target: 25 }, { duration: '2m', target: 50 },
  { duration: '2m', target: 100 }, { duration: '7m', target: 100 },
  { duration: '2m', target: 0 },
];
const spikeStages = [
  { duration: '2m', target: 100 }, { duration: '2m', target: 100 },
  { duration: '10s', target: 200 }, { duration: '1m', target: 200 },
  { duration: '10s', target: 100 }, { duration: '3m40s', target: 100 },
  { duration: '1m', target: 0 },
];
const scenarios = {};
if (mode !== 'baseline-staff') {
  scenarios.students = combined ? {
    executor: 'ramping-vus', exec: 'student', startVUs: 0,
    stages: mode === 'stress' ? stressStages : mode === 'spike' ? spikeStages : [
      { duration: '15s', target: 9 }, { duration: '60s', target: 9 }, { duration: '15s', target: 0 },
    ],
    gracefulRampDown: '120s', gracefulStop: '120s',
  } : { executor: 'constant-vus', exec: 'student', vus: 1, duration: '90s', gracefulStop: '120s' };
}
if (mode !== 'baseline-students') {
  // Exactly one staff actor; one finite iteration drains queued business work after the load window.
  scenarios.specialist = { executor: 'shared-iterations', exec: 'specialist', vus: 1, iterations: 1, maxDuration: '40m', gracefulStop: '30s' };
}
if (combined) {
  // Retired ramp VUs cannot receive a later supplement request. Resume only those finite
  // student replies after the load AND its 120-second grace have ended, without adding peak load.
  scenarios.students_drain = { executor: 'per-vu-iterations', exec: 'studentDrain', vus: 4, iterations: 1,
    startTime: (windowSeconds + 120) + 's', maxDuration: '24m', gracefulStop: '30s' };
}
const thresholds = { mghp_fatal: ['count==0'], checks: ['rate==1'] };
for (const [stage, read, write, upload, rate] of [
  ['stress_100', 2000, 3000, 20000, 0.01], ['spike_200', 5000, 8000, 30000, 0.02],
  ['spike_recovery', 2000, 3000, 20000, 0.01], ['baseline', 2000, 3000, 20000, 0.01],
]) {
  if ((stage.startsWith('stress') && mode !== 'stress') || (stage.startsWith('spike') && mode !== 'spike') || (stage === 'baseline' && ['stress', 'spike'].includes(mode))) continue;
  thresholds[`mghp_latency{stage:${stage},kind:read}`] = [`p(95)<=${read}`];
  thresholds[`mghp_latency{stage:${stage},kind:write}`] = [`p(95)<=${write}`];
  thresholds[`mghp_latency{stage:${stage},kind:upload}`] = [`p(95)<=${upload}`];
  thresholds[`mghp_unexpected_errors{stage:${stage}}`] = [`rate<${rate}`];
}
export const options = {
  scenarios, thresholds, noCookiesReset: true,
  // The loopback server uses an ephemeral self-signed test leaf; HTTPS/JWT/CSRF remain active.
  insecureSkipTLSVerify: true, summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
  systemTags: ['status', 'method', 'name', 'scenario', 'error_code'],
};
export function setup() { fatal.add(0); registrations.add(0); completions.add(0); clock.add(Date.now()); }
function seconds() { return exec.instance.currentTestRunDuration / 1000; }
function stage() {
  const at = seconds();
  if (!['stress', 'spike'].includes(mode)) return at < windowSeconds ? 'baseline' : 'drain';
  if (at >= windowSeconds) return 'drain';
  if (mode === 'stress') return at < 120 ? 'stress_25' : at < 240 ? 'stress_50' : at < 360 ? 'stress_ramp100' : at < 780 ? 'stress_100' : 'stress_down';
  return at < 120 ? 'spike_ramp100' : at < 240 ? 'spike_100' : at < 250 ? 'spike_up' : at < 310 ? 'spike_200' : at < 320 ? 'spike_down' : at < 540 ? 'spike_recovery' : 'spike_finish';
}
function uuid() { return 'xxxxxxxx-xxxx-4xxx-yxxx-xxxxxxxxxxxx'.replace(/[xy]/g, c => { const r = Math.floor(Math.random() * 16); return (c === 'x' ? r : (r & 3) | 8).toString(16); }); }
function think() { sleep(2 + Math.random() * 3); }
function tag(response) { return response.headers.Etag || response.headers.ETag; }
function die(message) { fatal.add(1); exec.test.abort(message); }
function session(username, role) { return { username, role, jar: new http.CookieJar(), token: null, renew: 0 }; }
function auth(actor) {
  if (actor.token && Date.now() < actor.renew) return;
  const refreshing = Boolean(actor.token);
  const path = '/api/xac-thuc/' + (refreshing ? 'lam-moi-token' : 'dang-nhap');
  const response = http.post(fixture.baseUrl + path, refreshing ? null : JSON.stringify({ username: actor.username, password: __ENV.MGHP_QUALITY_PASSWORD }), {
    headers: { Origin: 'https://web.mghp.test', 'X-CSRF-Protection': '1', 'Content-Type': 'application/json' },
    jar: actor.jar, timeout: '30s', tags: { name: refreshing ? 'AUTH refresh' : 'AUTH login', role: actor.role, stage: stage(), kind: 'auth' },
  });
  if (!check(response, { 'real authentication succeeds': r => r.status === 200 })) die('Authentication failed; no token/password is written to logs');
  const result = response.json();
  actor.token = result.accessToken;
  actor.renew = Date.now() + Math.max(20, result.expiresIn - 60) * 1000;
}
function api(actor, method, path, body, expected = 200, kind) {
  auth(actor);
  const group = kind || (method === 'GET' ? 'read' : 'write');
  const headers = { Authorization: `Bearer ${actor.token}`, 'Content-Type': 'application/json' };
  if (body && body.__etag) { headers['If-Match'] = body.__etag; body = { ...body }; delete body.__etag; }
  const name = method + ' ' + path.split('?')[0].replace(/\/[0-9]+(?=\/|$)/g, '/:id');
  const tags = { role: actor.role, stage: stage(), kind: group, name, phase: seconds() < windowSeconds ? 'active' : 'drain' };
  const response = http.request(method, fixture.baseUrl + path, body == null ? null : JSON.stringify(body), { headers, jar: actor.jar, timeout: '60s', tags });
  const ok = (Array.isArray(expected) ? expected : [expected]).includes(response.status);
  latency.add(response.timings.duration, tags); requests.add(1, tags); errors.add(!ok, tags);
  if(response.status>=200 && response.status<300) successfulRequests.add(1,tags);
  if (!check(response, { [name + ' expected status']: () => ok })) {
    let diagnostic='';
    try {const problem=response.json();diagnostic=` code=${problem.code||problem.errorCode||'unknown'} fields=${(problem.errors||[]).map(e=>e.field).join(',')} trace=${problem.traceId||'none'}`;}catch(_){ /* Whitelist diagnostics only. */ }
    die(`Unexpected ${response.status} for ${name};${diagnostic}; reconcile server state before retrying a write`);
  }
  return response;
}
function upload(actor) {
  const operation=uuid();const started=Date.now();
  const initialTags={ role: actor.role, stage: stage(), kind: 'upload', name: 'POST evidence PDF', phase: seconds() < windowSeconds ? 'active' : 'drain' };
  while(Date.now()-started<1200000) {
    auth(actor);
    const tags={...initialTags,stage:stage(),phase:seconds()<windowSeconds?'active':'drain'};
    const response = http.post(fixture.baseUrl + personal + '/tep/minh-chung', { file: http.file(pdf, 'mau-hoc-phi.pdf', 'application/pdf') }, {
      headers: { Authorization: `Bearer ${actor.token}`, 'Idempotency-Key': operation }, jar: actor.jar, timeout: '90s', tags,
    });
    const accepted=[200,201].includes(response.status);
    requests.add(1,tags);errors.add(!accepted,tags);
    check(response, { 'Cloudinary upload HTTP attempt succeeds': () => accepted });
    if(accepted) {
      successfulRequests.add(1,tags);latency.add(Date.now()-started,initialTags);
      return response.json().id;
    }
    let code='unknown';let trace='none';
    try { const problem=response.json();code=problem.code || problem.errorCode || 'unknown';trace=problem.traceId || 'none'; } catch (_) { /* Never dump raw responses or credentials. */ }
    const unavailable = response.status === 503 && code === 'STORAGE_UNAVAILABLE';
    const pending = response.status === 409 && code === 'FILE_UPLOAD_PENDING';
    if (response.status !== 0 && !unavailable && !pending) die(`Upload ${response.status}, code=${code}, trace=${trace}; inspect before retry`);
    const observed=api(actor,'GET',personal+'/tep/luot-tai/'+operation,null,[200,404]);
    if(observed.status===200 && observed.json().state==='ready') {
      latency.add(Date.now()-started,initialTags);return observed.json().file.id;
    }
    // The operation was observed first. A 404 means no upload was dispatched; a pending
    // ledger is adopted by the SAME operation/key/hash through provider GET, never blind re-upload.
    uploadRetries.add(1,tags);sleep(2+Math.random()*3);
  }
  die('Upload remained unavailable for twenty minutes; preserved its operation ledger');
}
function declaration(actor, entry) {
  const context = api(actor, 'GET', personal + '/toi/ngu-canh-ke-khai?dot_xet_id=' + fixture.roundId).json();
  const policy = context.policyVersions.find(p => p.id === fixture.policyIds[entry.profile]);
  if (!policy) die('The form context has no matching physical policy for ' + entry.profile);
  const common = fixture.common;
  const claims = { ...context.suggestedClaims, studentCode: actor.username, birthPlace:context.suggestedClaims.birthPlace||'Đà Nẵng', permanentAddress: 'Địa chỉ trong bộ dữ liệu kiểm thử MGHP', phoneNumber: '0900000001' };
  const missing=Object.entries(claims).filter(([key,value])=>['fullName','citizenId','birthDate','birthPlace','gender','ethnicityId','classId','studentCode','cohortId','managementUnitId','permanentAddress','phoneNumber'].includes(key) && (value==null || value==='')).map(([key])=>key);
  if(missing.length) die('The synthetic fixture is incomplete before upload: '+missing.join(','));
  const body = {
    operationId: uuid(), roundId: fixture.roundId, sourceReference: context.sourceReference, policyVersionId: policy.id,
    claims, requestedSemesterIds: [fixture.semesterId], statements: { firstDegree: true, alreadyBenefitedAtSameLevel: false, salariedWhileStudying: false, declarationConfirmed: true },
    relatedPeople: [{ relation: 'cha', fullName: 'Người cha trong dữ liệu kiểm thử', citizenId: '000000000002', ethnicityId: common.ethnicityId,
      permanentAddress: 'Địa chỉ trong bộ dữ liệu kiểm thử MGHP', localityCode: 'TEST', workplaceUnitId: common.unitId, workplaceName: 'Đơn vị kiểm thử',
      workplaceGroup: 'DUT', employmentStatus: entry.profile === 'M9' ? 'da_nghi_huu' : 'dang_cong_tac', statusFrom: '2020-01-01', statusUntil: null, matchingStaffCode: null }], documents: [],
  };
  for (const group of policy.documentGroups) for (const paper of group.documents) {
    body.documents.push({ requirementId: paper.id, fileId: upload(actor), documentNumber: 'KT-' + entry.profile, issuer: 'Cơ quan kiểm thử', issuedOn: null, expiresOn: null,
      relatedPersonIndex: paper.evidenceSubject === 'sinh_vien' ? null : 0 });
    think();
  }
  return body;
}
function studentState(entry) {
  if (!states[entry.index]) states[entry.index] = { actor: session(entry.username, 'student'), entry, id: null, lastPoll: 0 };
  return states[entry.index];
}
function progressStudent(state) {
  const actor = state.actor;
  if (!state.id) {
    state.payload = declaration(actor, state.entry); think();
    const response = api(actor, 'POST', personal + '/ho-so', state.payload, 201);
    state.id = response.json().applicationId || response.headers.Location.split('/').slice(-3)[0];
    registrations.add(1, { profile: state.entry.profile, outcome: state.entry.outcome, stage:stage(), phase:seconds()<windowSeconds?'active':'drain' });
    business.add(1, { operation: 'register' });
    think();
  }
  if (Date.now() - state.lastPoll < 10000) return;
  const read = api(actor, 'GET', personal + '/ho-so/' + state.id);
  state.lastPoll = Date.now();
  const detail = read.json();
  state.finished = state.responded || ['approved', 'rejected', 'withdrawn'].includes(detail.status)
    || (detail.supplementRequests || []).some(r => ['responded', 'completed'].includes(r.status));
  const request = (detail.supplementRequests || []).find(r => r.status === 'open');
  if (request && !state.responded) {
    const path = personal + '/yeu-cau-bo-sung/' + request.id + '/phan-hoi';
    const context = api(actor, 'GET', path);
    if (!state.payload) {
      const base = context.json().baseDeclaration;
      const source = api(actor, 'GET', personal + '/toi/ngu-canh-ke-khai?dot_xet_id=' + fixture.roundId).json();
      state.payload = { operationId: uuid(), roundId: fixture.roundId, sourceReference: source.sourceReference,
        policyVersionId: detail.policyVersionId, claims: base.claims, statements: base.statements,
        relatedPeople: base.relatedPeople, requestedSemesterIds: base.requestedSemesters.map(t => t.semesterId),
        documents: context.json().baseDocuments.map(d => ({ requirementId: d.requirementId, fileId: d.fileId,
          documentNumber: d.documentNumber, issuer: d.issuer, issuedOn: d.issuedOn, expiresOn: d.expiresOn, relatedPersonIndex: d.relatedPersonIndex })) };
    }
    // The initial supplement API takes a complete immutable snapshot, not a patch.
    const body = { ...state.payload, operationId: uuid(), documents: [] };
    for (const paper of state.payload.documents) { body.documents.push({ ...paper, fileId: upload(actor) }); think(); }
    body.__etag = tag(context);
    api(actor, 'POST', path, body, 201);
    state.responded = true; state.finished = true; business.add(1, { operation: 'supplement' }); think();
  }
}
export function student() {
  if(assignedStudent==null) assignedStudent=claimSlot('students');
  const slot = assignedStudent;
  const entries = fixture.cases.filter(e => e.index % studentVus === slot);
  for (const entry of entries) progressStudent(studentState(entry));
  sleep(10 + Math.random() * 5);
}
function claimSlot(role) {
  const response=http.get(fixture.coordinatorUrl+'/claim?role='+role+'&vu='+exec.vu.idInTest,
    {headers:{'X-Quality-Key':__ENV.MGHP_QUALITY_PASSWORD},tags:{name:'HARNESS account lease',kind:'harness',role:'harness'}});
  if(response.status!==200) die('The test-only account allocator could not assign a unique slot');
  return response.json().slot;
}
export function studentDrain() {
  if(assignedDrain==null) assignedDrain=claimSlot('drain');
  const slot=assignedDrain;
  const pending = fixture.cases.filter(entry => entry.index%4===slot).map(entry => studentState(entry));
  while (pending.some(state => !state.finished)) {
    for (const state of pending.filter(value => !value.finished)) {
      if (!state.id) {
        const own = api(state.actor, 'GET', personal + '/ho-so?roundId=' + fixture.roundId).json().items;
        if (own.length > 1) die('A retired VU has duplicate dossiers; refusing another registration');
        if(own.length===1) state.id=own[0].id;
      }
      progressStudent(state);
      if(state.id && state.entry.outcome!=='supplement') state.finished=true;
    }
    if (pending.some(state => !state.finished)) sleep(10 + Math.random() * 5);
  }
}
function root(actor, id) { return api(actor, 'GET', manager + '/ho-so/' + id); }
function review(actor, id) { return api(actor, 'GET', manager + '/ho-so/' + id + '/ngu-canh-xet-duyet').json(); }
function conclude(actor, row, entry) {
  const path = manager + '/ho-so/' + row.id;
  let current = root(actor, row.id);
  let detail = current.json();
  if (entry.outcome === 'rejected') {
    think(); api(actor, 'POST', path + '/ket-luan', { result: 'rejected', reason: 'Giấy chưa chứng minh đúng đối tượng trong kịch bản kiểm thử', __etag: tag(current) });
    business.add(1, { operation: 'reject' }); return;
  }
  if (entry.outcome === 'supplement' && !(detail.supplementRequests || []).length) {
    think(); api(actor, 'POST', path + '/yeu-cau-bo-sung', { reason: 'Cần giấy rõ nội dung để đối chiếu', deadline: new Date(Date.now() + 1800000).toISOString(), __etag: tag(current) }, 201);
    business.add(1, { operation: 'request_supplement' }); return;
  }
  if ((detail.supplementRequests || []).some(r => r.status === 'open')) return;
  const context = review(actor, row.id);
  const submission = context.submittedVersions[0];
  for (const paper of context.documents.filter(d => d.submissionId === submission.id)) {
    if (!(paper.checks || []).some(c => c.kind === 'content' && c.result === 'pass')) {
      api(actor, 'POST', manager + '/giay-to-da-nop/' + paper.id + '/kiem-tra', { kind: 'content', result: 'pass', note: null, replacesCheckId: null, __etag: tag(root(actor, row.id)) }, 201);
    }
  }
  const definition = context.onlineChecklist;
  // Checked keys come from the versioned backend definition, never from a hand-maintained test list.
  const checklist = { submissionId: submission.id, policyVersionId: detail.policyVersionId,
    definitionVersion: definition.definitionVersion, checkedKeys: definition.items.map(i => i.key), __etag: tag(root(actor, row.id)) };
  api(actor, 'PUT', path + '/dieu-kien-online', checklist);
  think(); api(actor, 'POST', path + '/ket-luan', { result: 'approved', __etag: tag(root(actor, row.id)) });
  business.add(1, { operation: 'approve_online' });
}
function list(actor) {
  const rows = [];
  for (let page = 0; ; page++) {
    const response = api(actor, 'GET', manager + '/ho-so?roundId=' + fixture.roundId + '&page=' + page + '&size=100').json();
    rows.push(...response.items);
    if (rows.length >= response.totalElements) return rows;
  }
}
function online(row) {return row.onlineStatus || row.status;}
function sealOnline(actor) {
  const path = manager + '/dot-xet/' + fixture.roundId + '/chot-ho-so-online';
  const context = api(actor, 'GET', path + '?semesterId=' + fixture.semesterId);
  think(); api(actor, 'POST', path, { semesterId: fixture.semesterId, reason: 'Đã xử lý toàn bộ bộ hồ sơ kiểm thử', __etag: tag(context) });
  business.add(1, { operation: 'seal_online' });
}
function hardCopy(actor, row) {
  const detail = root(actor, row.id).json();
  const context = review(actor, row.id);
  const submission = context.submittedVersions[0];
  const body = {
    applicationId: row.id, submissionId: submission.id, benefitId: null, updateSubmissionId: null, processId: null,
    semesterId: fixture.semesterId, policyVersionId: detail.policyVersionId, scopeCode: fixture.scopeCode, result: 'dat', reason: null,
    timeEvidence: 'Chuyên viên đối chiếu và xác định trong học kỳ kiểm thử', ageReferenceDate: '2026-09-01', birthDateUsed: '2006-01-15', statusHistoryId: null,
    trainingResolution: null, criteria: [], evidence: context.documents.filter(d => d.submissionId === submission.id).map(d => ({ documentId: d.id, criterionId: null, from: null, to: null, result: 'dat', reason: null })),
    eligiblePeriods: [{ from: '2026-09-01', to: '2027-01-31', evidence: 'Đủ căn cứ học kỳ trong dữ liệu kiểm thử' }],
  };
  const evaluation = api(actor, 'POST', manager + '/danh-gia', body, 201);
  think(); api(actor, 'POST', manager + '/danh-gia/' + evaluation.json().id + '/xac-nhan', { reason: 'Đã đối chiếu bản cứng', __etag: tag(evaluation) });
  business.add(1, { operation: 'approve_hardcopy' });
}
function council(actor) {
  const path = manager + '/dot-xet/' + fixture.roundId + '/dong-xet';
  const context = api(actor, 'GET', path + '?semesterId=' + fixture.semesterId);
  think(); api(actor, 'POST', path, { semesterId: fixture.semesterId, reason: 'Đã kiểm hết bản cứng', __etag: tag(context) });
  const created = api(actor, 'POST', manager + '/quyet-dinh', { roundId: fixture.roundId, code: fixture.profile + '-QD', type: 'initial', number: null, date: null, issuingUnitId: null }, 201);
  const meeting = api(actor, 'POST', manager + '/phien-ban-quyet-dinh/' + created.json().id + '/ket-luan-hop', {
    minutesCode: fixture.profile + '-BB', reference: null, meetingAt: new Date(Date.now() - 30000).toISOString(), place: 'Phòng Hội đồng kiểm thử', reason: 'Đồng ý hồ sơ đủ căn cứ', __etag: tag(created),
  }, 201);
  think(); api(actor, 'POST', manager + '/phien-ban-quyet-dinh/' + meeting.json().id + '/xac-nhan', { reason: 'Chốt kết quả kiểm thử', __etag: tag(meeting) });
  completions.add(1); business.add(1, { operation: 'lock_council' });
}
export function specialist() {
  const actor = session(fixture.specialist, 'specialist');
  const entries = new Map(fixture.cases.map(e => [e.studentId, e]));
  const handled = new Set();
  let rows = [];
  const deadline = Date.now() + 39 * 60000;
  while (true) {
    if (Date.now() > deadline) die('The finite staff business drain exceeded 39 minutes');
    rows = list(actor);
    for (const row of rows) {
      if (handled.has(row.id)) continue;
      if (['approved', 'rejected', 'withdrawn'].includes(online(row))) { handled.add(row.id); continue; }
      const entry = entries.get(row.studentId);
      if (!entry) die('Unexpected student outside this load fixture');
      conclude(actor, row, entry);
    }
    rows = list(actor);
    if (rows.length === fixture.cases.length && rows.every(r => ['approved', 'rejected'].includes(online(r)))) break;
    sleep(10 + Math.random() * 5);
  }
  sealOnline(actor);
  for (const row of rows.filter(r => online(r) === 'approved')) hardCopy(actor, row);
  council(actor);
  // Keep the one actor browsing until the planned load window ends, if the finite work completed early.
  while (seconds() < windowSeconds) { api(actor, 'GET', manager + '/dot-xet/' + fixture.roundId); sleep(10 + Math.random() * 5); }
}
export function handleSummary(data) {
  const directory = __ENV.MGHP_QUALITY_LOAD_DIR.replace(/\\/g, '/');
  return { [directory + '/summary.json']: JSON.stringify({ mode, loadWindowSeconds: windowSeconds, fixture: fixture.profile, database: fixture.database, metrics: data.metrics, state: data.state }, null, 2),
    stdout: `\nMGHP ${mode}: metrics saved on D:. Load window ${windowSeconds}s; staff drain reported separately.\n` };
}
