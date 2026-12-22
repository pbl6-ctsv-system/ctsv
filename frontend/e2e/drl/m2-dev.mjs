// DRL-111: REAL launcher, Chrome, Auth, Foundation, SQL, SYNC and private storage.
// Invoke through Drl.M2.Acceptance.ps1; credentials exist only in process memory.
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { readFile, writeFile, rename, mkdir } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright-core';
import { getDocument } from 'pdfjs-dist/legacy/build/pdf.mjs';
import { checkM2Verification, checkM2Resume, fillAttendance, matchesScores, runM2Command } from './m2-command.mjs';
import { verifyAttendance, verifySummary } from './m2-pdf.mjs';

const manifestPath = process.env.CTSV_DRL_M2_DEV_MANIFEST;
const passwordText = process.env.CTSV_DRL_M2_DEV_PASSWORDS;
delete process.env.CTSV_DRL_M2_DEV_PASSWORDS;
assert.ok(manifestPath && passwordText, 'Use the private DRL-111 PowerShell runner.');
const manifest = JSON.parse((await readFile(manifestPath, 'utf8')).replace(/^\uFEFF/, ''));
let passwords = JSON.parse(passwordText);
assert.equal(manifest.version, 1);
assert.match(manifest.applicationHash, /^[A-F0-9]{64}$/);
assert.equal(manifest.origin, 'https://127.0.0.1:5173');
assert.equal(manifest.backendOrigin, 'https://127.0.0.1:8443');
assert.equal(manifest.roundCode, 'DRL-2510-01');
assert.match(manifest.databaseGuid, /^[a-f0-9-]{36}$/i);
assert.deepEqual(manifest.verifiedDatabase, { instance: 'DEV2022', database: 'ctsv_dev' });
assert.ok(['Check', 'Browser', 'Verify'].includes(manifest.action));
assert.ok(manifest.classes.length >= 2 && manifest.classes.length <= 3);
assert.equal(new Set(manifest.classes.map(c => c.classRoundId)).size, manifest.classes.length);
const output = path.resolve(manifest.outputDir);
assert.equal(output, path.resolve('../target/drl-111-dev-real'));
await mkdir(output, { recursive: true });
const verifyId = manifest.action === 'Verify' ? 'verify-' + randomUUID() : null;
const historyPath = path.join(path.dirname(manifestPath), 'drl-111-browser-state.json');
const markerPath = verifyId ? path.join(path.dirname(manifestPath), verifyId + '.json') : historyPath;
const reportPath = path.join(output, verifyId ? verifyId + '.json' : manifest.action === 'Check' ? 'check.json' : 'browser-result.json');
const rootApi = '/api/ctsv/drl/lop/lop-dot';
const ownApi = '/api/ctsv/drl/ca-nhan/phieu';
const roundApi = `/api/ctsv/drl/quan-ly/dot/${manifest.roundId}`;
const sessions = new Map();
const redact = Object.values(passwords).concat(manifest.personas.map(p => p.username));
const canonical = value => Array.isArray(value) ? value.map(canonical)
  : value && typeof value === 'object' ? Object.fromEntries(Object.keys(value).sort().map(key => [key, canonical(value[key])])) : value;
const digest = value => createHash('sha256').update(Buffer.isBuffer(value) ? value : JSON.stringify(canonical(value))).digest('hex');
const runnerFiles = ['./m2-dev.mjs', './m2-command.mjs', './m2-pdf.mjs', '../../../tools/dev/drl/Drl.M2.Acceptance.ps1'];
const runnerHash = digest(await Promise.all(runnerFiles.map(async file => digest(await readFile(new URL(file, import.meta.url))))));
const button = (page, name) => page.getByRole('button', { name, exact: true });
const cp = (c, suffix = '') => `${rootApi}/${c.classRoundId}${suffix}`;
const bp = (s, suffix = '') => cp(s, `/phieu/${s.ballotId}${suffix}`);
const op = (s, suffix = '') => `${ownApi}/${s.ballotId}${suffix}`;
const student = scenario => { const p = manifest.students.find(s => s.scenario === scenario); assert.ok(p, `Missing ${scenario} persona.`); return p; };
const draft = student('draft'), direct = student('direct0'), extension = student('extension');
const session = key => { assert.ok(sessions.has(key), 'Persona has no authenticated session.'); return sessions.get(key); };
const leader = c => session(c.leaderKey);
const advisor = c => session(c.advisorKey);
const cls = s => { const c = manifest.classes.find(c => c.classRoundId === s.classRoundId); assert.ok(c); return c; };
let browser, marker, writable = false;
let report = { status: 'RUNNING', startedAt: new Date().toISOString(), database: 'DEV2022/ctsv_dev', profile: 'dev',
  sourceHead: manifest.sourceHead, applicationHash: manifest.applicationHash, runnerHash, roundId: manifest.roundId, stubs: false, tlsBypass: false,
  integration: manifest.action === 'Check' ? 'REAL Chrome/Auth/Foundation/DRL/SQL; source SYNC verified by PowerShell preflight; no storage upload'
    : 'REAL Chrome/Auth/Foundation/DRL/SQL/ManagedFiles/Cloudinary; verified source SYNC 27/27',
  targetedResume: Boolean(manifest.resume), previousPasses: 0, cases: [], observations: [] };

function safe(value) {
  let text = String(value).replace(/eyJ[A-Za-z0-9_.-]+/g, '<JWT>').replace(/https?:\/\/\S+/g, '<URL>');
  for (const item of redact) if (typeof item === 'string' && item) text = text.replaceAll(item, '<REDACTED>');
  return text;
}
function remember(value) {
  if (!value || typeof value !== 'object') return;
  for (const [key, item] of Object.entries(value)) {
    if (typeof item === 'string' && /(?:Name|Code)$/.test(key)) redact.push(item);
    else if (item && typeof item === 'object') remember(item);
  }
}
async function saveReport() {
  if (!writable) return;
  report.finishedAt = new Date().toISOString();
  const current = report.cases.slice(report.previousPasses);
  report.counts = { run: current.length, pass: current.filter(c => c.status === 'PASS').length,
    fail: current.filter(c => c.status === 'FAIL').length, error: 0, skip: 0 };
  await writeFile(reportPath, JSON.stringify(report, null, 2));
}
async function saveMarker() {
  marker.updatedAt = new Date().toISOString();
  await writeFile(markerPath + '.tmp', JSON.stringify(marker, null, 2));
  await rename(markerPath + '.tmp', markerPath);
}
async function check(id, run) {
  if (marker?.steps.includes(id)) return;
  try {
    await run(); report.cases.push({ id, status: 'PASS' }); console.log(`PASS ${id}`);
    if (marker) { marker.steps.push(id); marker.cases = report.cases; marker.observations = report.observations; await saveMarker(); }
  } catch (error) { report.cases.push({ id, status: 'FAIL', error: safe(error.message) }); throw error; }
  finally { await saveReport(); }
}
// A pending write can advance only when GET proves its exact committed outcome.
// No helper resends an uncertain POST/PATCH/PUT or changes its identity to retry.
async function command(id, send, proof) {
  await runM2Command(marker, id, saveMarker, send, proof);
}
function allowedWrite(resource) {
  return resource === `${roundApi}/lich`
    || manifest.students.some(s => resource === op(s, '/nhap') || resource === op(s, '/xac-nhan') || resource === `${roundApi}/phieu/${s.ballotId}/han-tu-danh-gia`)
    || manifest.classes.some(c => ['/chot-diem', '/hop', '/diem-danh', '/ho-so'].some(suffix => resource === cp(c, suffix))
      || c.roster.some(s => resource === bp({ ...s, classRoundId: c.classRoundId }, '/diem')));
}
async function api(actor, resource, method = 'GET', body, headers = {}) {
  assert.ok(resource.startsWith('/api/'));
  if (method !== 'GET') {
    assert.ok(marker?.pending, 'Business write must have a persisted pending marker.');
    if (verifyId) {
      assert.equal(method, 'POST');
      assert.equal(resource, op(draft, '/xac-nhan'));
      assert.deepEqual(body, {});
    } else assert.ok(allowedWrite(resource), 'Write escaped selected classes and approved round schedule.');
  }
  const result = await actor.page.evaluate(async ({ resource, method, body, headers, token }) => {
    const response = await fetch(resource, { method, credentials: 'include', cache: 'no-store', redirect: 'error',
      signal: AbortSignal.timeout(180000), headers: { Authorization: 'Bearer ' + token, Accept: 'application/json',
        ...(method === 'GET' ? {} : { 'X-CSRF-Protection': '1' }), ...(body === undefined ? {} : { 'Content-Type': 'application/json' }), ...headers },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }) });
    const text = await response.text();
    return { status: response.status, data: text ? JSON.parse(text) : null, tag: response.headers.get('etag') };
  }, { resource, method, body, headers, token: actor.token });
  remember(result.data); return result;
}
async function get(actor, resource) { const r = await api(actor, resource); assert.equal(r.status, 200, `Read failed at ${resource}`); return r.data; }
function problem(r, status, code) { assert.equal(r.status, status); assert.equal(r.data.errorCode ?? r.data.code, code); }
async function all(actor, resource) {
  const rows = []; let page = 0, more;
  do {
    const value = await get(actor, `${resource}${resource.includes('?') ? '&' : '?'}page=${page}&size=100`);
    assert.ok(Array.isArray(value.items)); rows.push(...value.items); page++;
    assert.ok(value.page && ('hasNext' in value.page || 'totalPages' in value.page), 'Missing pagination metadata.');
    more = 'hasNext' in value.page ? value.page.hasNext : page < value.page.totalPages;
  } while (more);
  return rows;
}
async function login(persona) {
  assert.equal(typeof passwords[persona.key], 'string');
  const context = await browser.newContext({ viewport: { width: 1920, height: 1080 }, ignoreHTTPSErrors: false });
  const page = await context.newPage(); page.setDefaultTimeout(25000);
  const actor = { page, context, persona, token: null, errors: [] }; sessions.set(persona.key, actor);
  page.on('pageerror', error => actor.errors.push(safe(error.message)));
  await page.goto(manifest.origin);
  await page.getByLabel('Tên đăng nhập', { exact: true }).fill(persona.username);
  await page.getByLabel('Mật khẩu', { exact: true }).fill(passwords[persona.key]);
  const response = page.waitForResponse(r => new URL(r.url()).pathname === '/api/xac-thuc/dang-nhap');
  await button(page, 'Đăng nhập').click(); const issued = await response; assert.equal(issued.status(), 200);
  actor.token = (await issued.json()).accessToken; assert.equal(typeof actor.token, 'string'); redact.push(actor.token);
  await button(page, 'Đăng xuất').waitFor();
  assert.ok(!(await get(actor, '/api/ctsv/nen-tang/toi/quyen-han')).degradedModules?.includes('DRL'));
}
async function shot(page, name) {
  await page.screenshot({ path: path.join(output, name), fullPage: false, mask: [
    page.locator('[aria-label="Tài khoản và đăng xuất"]'), page.locator('main dl'), page.locator('main p'), page.locator('dialog'),
    page.locator('tbody td:nth-child(-n+2)'), page.locator('canvas'), page.locator('input'), page.locator('textarea'),
  ] });
}
async function ownPage(s) {
  const actor = session(s.key); await actor.page.goto(`${manifest.origin}/ca-nhan/drl?roundLifecycle=ACTIVE&ballotId=${s.ballotId}`);
  await actor.page.getByRole('heading', { name: 'Phiếu tự đánh giá', exact: true }).waitFor(); return actor;
}
async function classPage(c, ballotId, actor = leader(c), tab) {
  await actor.page.goto(`${manifest.origin}/lop/drl?roundLifecycle=ACTIVE&classRoundId=${c.classRoundId}${ballotId ? `&ballotId=${ballotId}` : ''}`);
  await actor.page.getByRole('heading', { name: ballotId ? 'Phiếu chấm điểm lớp' : 'Tổng quan lớp–đợt', exact: true }).waitFor();
  if (tab) { await actor.page.getByRole('tab', { name: tab, exact: true }).click(); await actor.page.getByRole('heading', { name: tab === 'Họp lớp' ? 'Thông tin cuộc họp' : 'Hồ sơ lớp', exact: true }).waitFor(); }
  return actor;
}
const sameTime = (a, b) => a === null || b === null ? a === b : Date.parse(a) === Date.parse(b);
function sameMeeting(a, b) { return ['startedAt', 'endedAt'].every(k => sameTime(a[k], b[k])) && ['location', 'content', 'recommendations'].every(k => a[k] === b[k]); }
async function schedule(id, value) {
  if (!marker.schedules[id]) { marker.schedules[id] = value; await saveMarker(); }
  const expected = marker.schedules[id];
  await command(id, async () => {
    const current = await get(session(manifest.managerKey), roundApi);
    assert.ok(current.scheduleTag);
    const r = await api(session(manifest.managerKey), `${roundApi}/lich`, 'PATCH', { schedule: expected, reason: `DRL-111: chuyển pha ${id} để nghiệm thu M2 trên các lớp đại diện; giữ đợt OPEN` }, { 'If-Match': current.scheduleTag }); assert.equal(r.status, 200);
  }, async () => { const actual = (await get(session(manifest.managerKey), roundApi)).schedule; return Object.keys(expected).every(k => sameTime(actual[k], expected[k])); });
}
async function immutableScope() {
  const manager = session(manifest.managerKey), round = await get(manager, roundApi);
  const assignments = await get(manager, `${roundApi}/phan-cong`);
  const roster = await get(manager, `${roundApi}/danh-sach-xet/tong-hop`);
  const protectedRounds = [];
  for (const id of manifest.protectedRoundIds ?? []) {
    const root = `/api/ctsv/drl/quan-ly/dot/${id}`;
    protectedRounds.push({ round: await get(manager, root), assignments: await get(manager, `${root}/phan-cong`), roster: await get(manager, `${root}/danh-sach-xet/tong-hop`) });
  }
  // Exclude computed actions, progress, rowversion, serverTime and scheduleTag.
  return digest({ status: round.status, scope: round.scope, formVersionId: round.formVersionId,
    roster: roster.groups.map(r => [r.evaluationClassId, r.facultyId, r.studentIds, r.ballotIds]),
    assignments: assignments.classScopes.map(c => [c.classRoundId, c.leader.assigned?.id, c.advisor.assigned?.id]),
    faculties: assignments.facultyScopes.map(f => [f.facultyRoundId, f.representative.assigned?.id]),
    protected: protectedRounds.map(r => ({ status: r.round.status, schedule: r.round.schedule, scope: r.round.scope,
      roster: r.roster.groups.map(g => [g.evaluationClassId, g.studentIds, g.ballotIds]),
      assignments: r.assignments.classScopes.map(c => [c.classRoundId, c.leader.assigned?.id, c.advisor.assigned?.id]) })) });
}
async function rejected(id, actor, resource, method, body, status, code) {
  await command(id, async () => problem(await api(actor, resource, method, body), status, code));
}
async function bytes(actor, fileId) {
  return actor.page.evaluate(async ({ fileId, token }) => {
    const response = await fetch(`/api/ctsv/tep/${fileId}/noi-dung`, { cache: 'no-store', credentials: 'include', redirect: 'error', headers: { Authorization: 'Bearer ' + token } });
    return { status: response.status, bytes: Array.from(new Uint8Array(await response.arrayBuffer())), headers: Object.fromEntries(['content-type', 'content-disposition', 'cache-control', 'vary', 'x-content-type-options', 'content-security-policy'].map(k => [k, response.headers.get(k)])) };
  }, { fileId, token: actor.token });
}
async function verifyFileDenied(actor, fileId) {
  const denied = await bytes(actor, fileId);
  assert.equal(denied.status, 404);
  const json = JSON.parse(Buffer.from(denied.bytes).toString());
  assert.equal(json.errorCode ?? json.code, 'NOT_FOUND');
}
async function verifyRegularFaculty(c, documents) {
  if (c.hasCombinedStudents) return;
  if (!manifest.regularFacultyKey) {
    report.observations.push({ classRoundId: c.classRoundId, sameFacultyBeforeHandover: 'NOT_VERIFIED' });
    return;
  }
  const faculty = session(manifest.regularFacultyKey);
  assert.notEqual(faculty.persona.profileId, advisor(c).persona.profileId);
  for (const d of documents) await verifyFileDenied(faculty, d.file.fileId);
  report.observations.push({ classRoundId: c.classRoundId, sameFacultyBeforeHandover: 'BOTH_FILES_DENIED' });
}
async function verifyPair(c, detail, expectedMeetingContent) {
  assert.ok(detail.classLockedAt && detail.dossierCreatedAt); assert.equal(detail.readiness, null);
  assert.match(detail.dataSnapshotSha256, /^[a-f0-9]{64}$/); assert.deepEqual(detail.documents.map(d => d.documentType), ['BIEN_BAN', 'BANG_TONG_HOP']);
  let meeting;
  const expectedScores = await all(leader(c), cp(c, '/phieu'));
  for (const d of detail.documents) {
    const summary = d.documentType === 'BANG_TONG_HOP'; assert.equal(d.layoutVersion, 'drl-dossier-5');
    assert.equal(d.signingSlots.length, summary ? 3 : 2); assert.deepEqual(d.allowedActions, ['viewAttachment', 'downloadPdf']);
    const file = await bytes(leader(c), d.file.fileId); assert.equal(file.status, 200); const data = Buffer.from(file.bytes);
    assert.equal(digest(data), d.file.sha256); assert.equal(data.length, Number(d.file.size)); assert.ok(data.length > 0 && data.length <= 10000000);
    assert.equal(data.subarray(0, 5).toString(), '%PDF-'); assert.match(file.headers['content-type'], /^application\/pdf/);
    assert.match(file.headers['content-disposition'], /^attachment;/); assert.match(file.headers['cache-control'], /no-store/); assert.match(file.headers['cache-control'], /private/);
    assert.match(file.headers.vary, /Authorization/i); assert.equal(file.headers['x-content-type-options'], 'nosniff'); assert.equal(file.headers['content-security-policy'], 'sandbox');
    const loading = getDocument({ data: Uint8Array.from(data), useSystemFonts: false, isEvalSupported: false });
    const pdf = await loading.promise; let text = ''; const textByPage = new Map();
    try {
      assert.equal(pdf.numPages, d.file.pageCount); assert.equal((await pdf.getMetadata()).info.Subject, 'drl-dossier-5');
      for (let i = 1; i <= pdf.numPages; i++) {
        const page = await pdf.getPage(i); assert.equal(page.rotate, 0);
        assert.ok(Math.abs(page.view[2] - 595.28) < .02 && Math.abs(page.view[3] - 841.89) < .02);
        const items = (await page.getTextContent()).items; textByPage.set(i, items);
        text += items.map(item => item.str ?? '').join(' ') + '\n';
      }
      assert.ok(!/Thư ký|THƯ KÝ/.test(text));
      const slots = d.signingSlots;
      assert.deepEqual(slots.map(s => s.signerRole), summary ? ['khoa', 'gvcn', 'lop_truong'] : ['gvcn', 'lop_truong']);
      const signerLabels = { khoa: 'TRƯỞNG KHOA', gvcn: 'GIÁO VIÊN CHỦ NHIỆM', lop_truong: 'LỚP TRƯỞNG' };
      for (const slot of slots) {
        assert.equal(slot.state, 'PREPARED'); assert.deepEqual(slot.allowedActions, []); assert.equal(slot.page, pdf.numPages);
        assert.equal(slot.width, summary ? 150 : 200); assert.equal(slot.height, summary ? 60 : 80);
        assert.ok(slot.x >= 56.67 && slot.y >= 28.33 && slot.x + slot.width <= 566.95 && slot.y + slot.height < 813.56);
        const expectedBaseline = slot.y + slot.height + 12;
        const anchors = textByPage.get(slot.page).filter(item => item.str?.trim() === signerLabels[slot.signerRole]
          && Math.abs(item.transform[5] - expectedBaseline) < .1);
        assert.equal(anchors.length, 1, 'The reserved region must have exactly one matching printed role label on its page and signature baseline.');
        assert.ok(Math.abs(anchors[0].transform[5] - expectedBaseline) < .1, 'Signature label baseline differs from the saved region.');
        assert.ok(Math.abs(anchors[0].transform[4] + anchors[0].width / 2 - (slot.x + slot.width / 2)) < .1,
          'The printed role label must be centered above its corresponding saved signature region.');
        for (const item of textByPage.get(slot.page)) {
          if (!item.str?.trim()) continue;
          const x = item.transform[4], y = item.transform[5];
          assert.ok(x + item.width <= slot.x + .1 || x >= slot.x + slot.width - .1 || y + item.height <= slot.y + .1 || y >= slot.y + slot.height - .1, 'A reserved signature region intersects PDF text.');
        }
      }
      assert.equal(new Set(slots.map(s => s.y)).size, 1);
      assert.ok(summary ? slots[2].x < slots[1].x && slots[1].x < slots[0].x : slots[0].x < slots[1].x);
      for (let i = 0; i < slots.length; i++) for (let j = i + 1; j < slots.length; j++) assert.ok(Math.abs(slots[i].x - slots[j].x) >= slots[i].width);
      if (summary) verifySummary(text, c.roster, extension.ballotId);
      else {
        meeting = text.replace(/\s+/g, ' ');
        verifyAttendance(meeting, textByPage, c.roster);
      }
    } finally { await loading.destroy(); }
    const advisorFile = await bytes(advisor(c), d.file.fileId); assert.equal(advisorFile.status, 200); assert.equal(digest(Buffer.from(advisorFile.bytes)), d.file.sha256);
  }
  await verifyRegularFaculty(c, detail.documents);
  assert.ok(meeting.includes(`N = ${c.roster.length}`));
  assert.ok(meeting.includes('Khung điểm')); assert.ok(meeting.includes(expectedMeetingContent));
  const presentCount = c.roster.filter((r, i) => i % 3 === 0).length;
  assert.ok(meeting.includes(`Tổng số: ${c.roster.length} - Số có mặt: ${presentCount} - Số vắng mặt: ${c.roster.length - presentCount}`));
  const start = meeting.indexOf('2. Số sinh viên không đánh giá'), end = meeting.indexOf('3. Tổng hợp kết quả', start + 3);
  assert.ok(start >= 0 && end > start); const nonAssessment = meeting.slice(start, end);
  for (const row of expectedScores) assert.equal(nonAssessment.includes(row.studentCode), row.lockedClassScoreSource === 'KHONG_TU_DANH_GIA', 'III.2 must use score source, including the distinction from LT_CHAM zero.');
  const confirmedCount = c.roster.filter(r => [direct.ballotId, extension.ballotId].includes(r.ballotId)).length;
  assert.ok(meeting.includes(`1. Số sinh viên đánh giá kết quả rèn luyện: ${confirmedCount} / ${c.roster.length}`));
  assert.ok(nonAssessment.includes(`(điểm lớp chốt 0): ${c.roster.length - confirmedCount},`));
  const distribution = meeting.slice(end, meeting.indexOf('Mẫu số N =', end));
  const labels = ['Xuất sắc', 'Tốt', 'Khá', 'Trung bình', 'Yếu', 'Kém'];
  for (const [index, label] of labels.entries()) {
    const from = distribution.indexOf(label), to = labels[index + 1] ? distribution.indexOf(labels[index + 1], from + label.length) : distribution.length;
    assert.ok(from >= 0 && to > from, 'Minutes omitted an RL2120 distribution bucket.');
    const printed = distribution.slice(from, to);
    assert.match(printed, index === labels.length - 1 ? new RegExp(`\\b${c.roster.length}\\s+100,0%`) : /\b0\s+0,0%/);
  }
  report.observations.push({ classRoundId: c.classRoundId, studentCount: c.roster.length, snapshotSha256: detail.dataSnapshotSha256,
    documents: detail.documents.map(d => ({ documentId: d.documentId, versionId: d.documentVersionId, fileId: d.file.fileId, sha256: d.file.sha256, pageCount: d.file.pageCount, signingSlots: d.signingSlots })) });
}

try {
  browser = await chromium.launch({ channel: 'chrome', headless: true }); report.browser = browser.version();
  for (const persona of manifest.personas) await login(persona);
  const scope = digest({ roundId: manifest.roundId, classes: manifest.classes, students: manifest.students });
  if (verifyId) {
    writable = true;
    const history = JSON.parse(await readFile(historyPath, 'utf8'));
    const owner = session(draft.key);
    const before = await get(owner, op(draft));
    checkM2Verification(history, manifest, scope, before);
    assert.equal(await immutableScope(), history.immutableScope);
    marker = { commands: [], steps: [], pending: null, sourceHead: manifest.sourceHead, runnerHash };
    await check('M2-VERIFY-pinned-scores', async () => {
      assert.ok(matchesScores(before, 'selfScore', '2.4', null));
      for (const s of [direct, extension]) {
        const first = s === direct ? '0.0' : '2.4';
        const own = await get(session(s.key), op(s));
        const scored = await get(leader(cls(s)), bp(s));
        assert.ok(own.selfConfirmed && scored.classScored);
        assert.ok(matchesScores(own, 'selfScore', first, '0.0'));
        assert.ok(matchesScores(scored, 'classScore', first, '0.0'));
        assert.equal(own.lockedClassTotal, first);
        assert.equal(scored.lockedClassTotal, first);
      }
    });
    for (const c of manifest.classes) {
      await check('M2-VERIFY-documents-' + c.classRoundId, async () => {
        const detail = await get(leader(c), cp(c, '/ho-so'));
        const original = history.observations.find(item => item.classRoundId === c.classRoundId && item.documents);
        assert.equal(detail.dataSnapshotSha256, original.snapshotSha256);
        assert.deepEqual(detail.documents.map(d => d.file.sha256), original.documents.map(d => d.sha256));
        await verifyPair(c, detail, history.meeting.content);
      });
    }
    await check('M2-VERIFY-locked-confirmation', async () => {
      await rejected('confirm-after-lock', owner, op(draft, '/xac-nhan'), 'POST', {}, 409, 'DRL_CLASS_RESULT_LOCKED');
      const after = await get(owner, op(draft));
      checkM2Verification(history, manifest, scope, after);
      assert.equal(digest(after.scores), digest(before.scores));
      assert.equal(after.selfConfirmedAt, null);
      assert.equal(after.classLockedAt, before.classLockedAt);
    });
  } else if (manifest.action === 'Check') {
    writable = true;
    await check('M2-CHECK-identities-current-source-and-full-selected-rosters', async () => {
      const school = await get(session(manifest.managerKey), roundApi); assert.equal(school.status, 'OPEN');
      assert.deepEqual([school.scope.studentCount, school.scope.classCount, school.scope.facultyCount], [14287, 396, 9]);
      for (const c of manifest.classes) {
        const actual = await all(leader(c), cp(c, '/phieu'));
        assert.deepEqual(actual.map(r => r.ballotId).sort(), c.roster.map(r => r.ballotId).sort());
      }
      report.observations.push({ immutableScope: await immutableScope() });
    });
  } else {
    if (manifest.resume) {
      marker = JSON.parse(await readFile(markerPath, 'utf8'));
      checkM2Resume(marker, manifest, scope, runnerHash);
      try { await writeFile(path.join(output, `browser-result-before-resume-${randomUUID()}.json`), await readFile(reportPath), { flag: 'wx' }); } catch (e) { if (e.code !== 'ENOENT') throw e; }
      report.previousPasses = marker.cases.length;
      report.cases = [...marker.cases]; report.observations = [...marker.observations];
      assert.equal(await immutableScope(), marker.immutableScope);
    } else {
      const now = Date.parse((await get(session(draft.key), op(draft))).serverTime);
      const meetingAt = Math.floor(now / 60000) * 60000;
      marker = { version: 1, root: manifest.root, databaseGuid: manifest.databaseGuid, roundId: manifest.roundId,
        manifestScope: scope, sourceHead: manifest.sourceHead, applicationHash: manifest.applicationHash, runnerHash,
        immutableScope: await immutableScope(), phase: 'STARTED', pending: null, commands: [], steps: [], cases: [], observations: [], schedules: {},
        meeting: { startedAt: new Date(meetingAt).toISOString(), endedAt: new Date(meetingAt + 3600000).toISOString(), location: 'Phòng sinh hoạt lớp — nghiệm thu DRL-111', content: 'Lớp đối chiếu kết quả rèn luyện đã chốt.', recommendations: null } };
      await writeFile(markerPath, JSON.stringify(marker, null, 2), { flag: 'wx' });
    }
    writable = true;
    await check('M2-01-before-class-roster-only-and-cross-object-denials', async () => {
      for (const c of manifest.classes) {
        const context = await get(leader(c), cp(c)); assert.equal(context.scoreVisible, false); assert.equal(context.classLockedAt, null);
        assert.equal(context.studentCount, c.roster.length);
        for (const actor of [leader(c), advisor(c)]) {
          const roster = await all(actor, cp(c, '/phieu')); assert.ok(roster.every(r => r.selfTotal === null && r.classTotal === null));
          problem(await api(actor, bp({ ...c, ...c.roster[0] })), 403, 'ACTION_FORBIDDEN_IN_STATE');
        }
        await classPage(c);
        await leader(c).page.getByRole('row').filter({ hasText: c.roster[0].studentCode }).waitFor();
        assert.equal(await button(leader(c).page, 'Chốt điểm lớp').count(), 0);
        assert.equal(await leader(c).page.getByRole('link', { name: 'Mở phiếu', exact: true }).count(), 0);
      }
      const first = manifest.classes[0], other = manifest.classes[1];
      problem(await api(leader(first), cp(other)), 404, 'RESOURCE_NOT_FOUND');
      problem(await api(session(direct.key), op(extension)), 404, 'RESOURCE_NOT_FOUND');
      for (const key of [manifest.adminKey, manifest.deniedKey]) assert.equal((await api(session(key), rootApi)).status, 403);
      await shot(leader(first).page, 'before-class-1920.png');
    });
    await check('M2-02-open-self-window-through-audited-schedule-api', async () => {
      const current = await get(session(manifest.managerKey), roundApi);
      const now = Date.parse((await get(session(draft.key), op(draft))).serverTime), at = delta => new Date(now + delta).toISOString();
      await schedule('self-window', { selfStartAt: at(-86400000), commonSelfDeadline: at(7200000), classStartAt: at(10800000), classDeadline: current.schedule.classDeadline });
    });
    await check('M2-03-private-saved-drafts-including-class-leader-own-ballot', async () => {
      for (const s of [draft, extension]) {
        await command(`draft-${s.ballotId}`, async () => {
          const actor = await ownPage(s); const fields = actor.page.getByRole('textbox', { name: /^Tự chấm tiêu chí / });
          await fields.first().fill('2,35');
          const response = actor.page.waitForResponse(r => r.request().method() === 'PUT' && new URL(r.url()).pathname === op(s, '/nhap'));
          await button(actor.page, 'Lưu nháp').click(); assert.equal((await response).status(), 204);
          await actor.page.getByText('Đã lưu nháp.', { exact: true }).waitFor();
        }, async () => {
          const d = await get(session(s.key), op(s));
          return !d.selfConfirmed && d.draftState === 'SAVED' && d.draftTotal === '2.4' && matchesScores(d, 'selfScore', '2.4', null);
        });
      }
      for (const c of manifest.classes) for (const actor of [leader(c), advisor(c)]) {
        assert.ok((await all(actor, cp(c, '/phieu'))).every(r => r.selfTotal === null));
      }
    });
    await check('M2-04-direct-confirmation-without-saving-and-blank-to-zero', async () => {
      await command(`confirm-${direct.ballotId}`, async () => {
        assert.equal((await get(session(direct.key), op(direct))).draftState, 'NOT_SAVED');
        const actor = await ownPage(direct); await button(actor.page, 'Xác nhận').click();
        const dialog = actor.page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?', exact: true });
        const response = actor.page.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === op(direct, '/xac-nhan'));
        await button(dialog, 'Xác nhận').click(); assert.equal((await response).status(), 204);
        await actor.page.getByText('Đã xác nhận tự đánh giá.', { exact: true }).waitFor();
      }, async () => {
        const d = await get(session(direct.key), op(direct));
        return d.selfConfirmed && d.selfTotal === '0.0' && matchesScores(d, 'selfScore', '0.0', '0.0');
      });
      problem(await api(advisor(cls(direct)), bp(direct)), 403, 'ACTION_FORBIDDEN_IN_STATE');
    });
    await check('M2-05-open-class-window-and-keep-expired-draft-private', async () => {
      const current = await get(session(manifest.managerKey), roundApi);
      const now = Date.parse((await get(session(draft.key), op(draft))).serverTime);
      await schedule('class-window', { ...current.schedule, commonSelfDeadline: new Date(now - 120000).toISOString(), classStartAt: new Date(now - 60000).toISOString() });
      for (const s of [draft, extension]) {
        const own = await get(session(s.key), op(s)); assert.equal(own.selfTotal, '0.0'); assert.equal(own.draftTotal, '2.4'); assert.equal(own.selfConfirmed, false);
        const read = await get(leader(cls(s)), bp(s)); assert.equal(read.selfTotal, '0.0'); assert.ok(read.scores.every(r => r.selfScore === null));
      }
      await rejected('expired-draft-denied', session(draft.key), op(draft, '/nhap'), 'PUT', {}, 403, 'ACTION_FORBIDDEN_IN_STATE');
    });
    await check('M2-06-extension-overlaps-class-and-blocks-lock', async () => {
      if (!marker.extendedUntil) { marker.extendedUntil = new Date(Date.parse((await get(session(extension.key), op(extension))).serverTime) + 86400000).toISOString(); await saveMarker(); }
      const resource = `${roundApi}/phieu/${extension.ballotId}/han-tu-danh-gia`;
      await command('grant-extension', async () => {
        const r = await api(session(manifest.managerKey), resource, 'PATCH', { extendedSelfDeadline: marker.extendedUntil, reason: 'DRL-111: kiểm hạn bổ sung kéo sang khung lớp trước chốt' }); assert.equal(r.status, 200);
      }, async () => sameTime((await get(session(manifest.managerKey), resource)).extendedSelfDeadline, marker.extendedUntil));
      const own = await get(session(extension.key), op(extension)); assert.equal(own.selfTotal, null); assert.equal(own.draftTotal, '2.4'); assert.equal(own.extendedDeadline, true);
      const read = await get(leader(cls(extension)), bp(extension)); assert.equal(read.selfTotal, null); assert.ok(read.scores.every(r => r.selfScore === null));
      assert.ok(read.blockingReasons.includes('SELF_DEADLINE_ACTIVE'));
      await rejected('active-deadline-blocks-lock', leader(cls(extension)), cp(extension, '/chot-diem'), 'POST', {}, 409, 'DRL_CLASS_LOCK_NOT_READY');
      await classPage(cls(extension)); await button(leader(cls(extension)).page, 'Chốt điểm lớp').click();
      const dialog = leader(cls(extension)).page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true }); await dialog.waitFor();
      assert.equal(await button(dialog, 'Chốt điểm lớp').isDisabled(), true); await button(dialog, 'Quay lại').click();
    });
    await check('M2-07-continue-extended-draft-confirm-and-require-class-score', async () => {
      await command(`confirm-${extension.ballotId}`, async () => {
        const actor = await ownPage(extension); await button(actor.page, 'Xác nhận').click();
        const dialog = actor.page.getByRole('dialog', { name: 'Xác nhận tự đánh giá?', exact: true });
        const response = actor.page.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === op(extension, '/xac-nhan'));
        await button(dialog, 'Xác nhận').click(); assert.equal((await response).status(), 204);
      }, async () => {
        const d = await get(session(extension.key), op(extension));
        return d.selfConfirmed && d.selfTotal === '2.4' && matchesScores(d, 'selfScore', '2.4', '0.0');
      });
      assert.ok((await get(leader(cls(extension)), bp(extension))).blockingReasons.includes('CLASS_SCORE_MISSING'));
      await rejected('missing-class-score-blocks-lock', leader(cls(extension)), cp(extension, '/chot-diem'), 'POST', {}, 409, 'DRL_CLASS_LOCK_NOT_READY');
    });
    for (const c of manifest.classes) await check(`M2-08-${c.classRoundId}-save-partial-meeting-before-class-lock`, async () => {
      await command(`partial-${c.classRoundId}`, async () => {
        const actor = await classPage(c, null, leader(c), 'Họp lớp'); await actor.page.getByLabel('Địa điểm', { exact: true }).fill(marker.meeting.location);
        const response = actor.page.waitForResponse(r => r.request().method() === 'PATCH' && new URL(r.url()).pathname === cp(c, '/hop'));
        await button(actor.page, 'Lưu thông tin họp').click(); assert.equal((await response).status(), 204);
      }, async () => (await get(leader(c), cp(c, '/hop'))).meeting.location === marker.meeting.location);
      assert.equal((await get(leader(c), cp(c))).classLockedAt, null);
      assert.ok((await get(leader(c), cp(c, '/ho-so'))).readiness.blockingReasons.includes('CLASS_NOT_LOCKED'));
    });
    await check('M2-09-advisor-read-only-and-class-score-two-sources', async () => {
      for (const s of [direct, extension]) {
        const c = cls(s), expected = s.scenario === 'direct0' ? '0.0' : '2.4';
        assert.deepEqual((await get(advisor(c), bp(s))).allowedActions, []);
        await rejected(`advisor-cannot-score-${s.ballotId}`, advisor(c), bp(s, '/diem'), 'PUT', {}, 403, 'PERMISSION_DENIED');
        await command(`class-score-${s.ballotId}`, async () => {
          const actor = await classPage(c, s.ballotId);
          const fields = actor.page.getByRole('textbox', { name: /^Điểm lớp tiêu chí / });
          await fields.first().waitFor();
          if (s.scenario === 'direct0') {
            for (const viewport of [{ width: 1920, height: 1080 }, { width: 960, height: 540 }, { width: 390, height: 844 }]) {
              await actor.page.setViewportSize(viewport);
              assert.ok(await actor.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
              await fields.first().focus(); assert.equal(await fields.first().evaluate(e => document.activeElement === e), true);
              await actor.page.keyboard.press('Tab');
              await shot(actor.page, `class-form-${viewport.width}.png`);
            }
            await actor.page.setViewportSize({ width: 1920, height: 1080 });
          }
          for (let i = 0; i < await fields.count(); i++) await fields.nth(i).fill('');
          if (s.scenario === 'extension') await fields.first().fill('2,35');
          const response = actor.page.waitForResponse(r => r.request().method() === 'PUT' && new URL(r.url()).pathname === bp(s, '/diem'));
          await button(actor.page, 'Lưu điểm lớp').click(); assert.equal((await response).status(), 204);
          await actor.page.getByText('Đã lưu điểm lớp.', { exact: true }).waitFor();
        }, async () => {
          const d = await get(leader(c), bp(s));
          return d.classScored && d.classTotal === expected && matchesScores(d, 'classScore', expected, '0.0');
        });
        assert.equal((await get(session(s.key), op(s))).classTotal, expected);
      }
    });
    for (const c of manifest.classes) await check(`M2-10-${c.classRoundId}-lock-whole-roster-and-preserve-real-flags`, async () => {
      await command(`lock-${c.classRoundId}`, async () => {
        const context = await get(leader(c), cp(c)); assert.equal(context.blockerCount, 0);
        await classPage(c); await button(leader(c).page, 'Chốt điểm lớp').click();
        const dialog = leader(c).page.getByRole('dialog', { name: 'Chốt điểm lớp?', exact: true });
        await dialog.getByText('Đã đủ điều kiện chốt điểm lớp.', { exact: true }).waitFor();
        const response = leader(c).page.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === cp(c, '/chot-diem'));
        await button(dialog, 'Chốt điểm lớp').click(); assert.equal((await response).status(), 204);
      }, async () => Boolean((await get(leader(c), cp(c))).classLockedAt));
      const rows = await all(leader(c), cp(c, '/phieu')); assert.equal(rows.length, c.roster.length);
      assert.equal((await get(leader(c), cp(c))).completedCount, c.roster.length);
      for (const r of rows) {
        const scored = [direct.ballotId, extension.ballotId].includes(r.ballotId);
        assert.equal(r.lockedClassScoreSource, scored ? 'LT_CHAM' : 'KHONG_TU_DANH_GIA');
        assert.equal(r.lockedClassTotal, r.ballotId === extension.ballotId ? '2.4' : '0.0');
        assert.equal(r.selfConfirmed, scored); assert.equal(r.classScored, scored);
        if (!scored) { assert.equal(r.selfConfirmedAt, null); assert.equal(r.classScoredAt, null); }
      }
      assert.equal((await get(session(draft.key), op(draft))).draftTotal, '2.4');
      await rejected(`lock-replay-${c.classRoundId}`, leader(c), cp(c, '/chot-diem'), 'POST', {}, 409, 'DRL_CLASS_RESULT_LOCKED');
      await rejected(`locked-score-${c.classRoundId}`, leader(c), bp({ ...c, ...c.roster[0] }, '/diem'), 'PUT', {}, 409, 'DRL_CLASS_RESULT_LOCKED');
      report.observations.push({ classRoundId: c.classRoundId, fullRosterCount: rows.length, ltScored: rows.filter(r => r.classScored).length,
        notSelfAssessed: rows.filter(r => r.lockedClassScoreSource === 'KHONG_TU_DANH_GIA').length });
    });
    await check('M2-11-class-lock-closes-self-and-extension-with-draft-preserved', async () => {
      await rejected('self-after-lock', session(draft.key), op(draft, '/nhap'), 'PUT', {}, 409, 'DRL_CLASS_RESULT_LOCKED');
      await rejected('confirm-after-lock', session(draft.key), op(draft, '/xac-nhan'), 'POST', {}, 409, 'DRL_CLASS_RESULT_LOCKED');
      await rejected('deadline-after-lock', session(manifest.managerKey), `${roundApi}/phieu/${draft.ballotId}/han-tu-danh-gia`, 'PATCH', { extendedSelfDeadline: null, reason: 'DRL-111: kiểm khóa hạn sau chốt' }, 409, 'DRL_CLASS_RESULT_LOCKED');
    });
    for (const c of manifest.classes) {
      await check(`M2-12-${c.classRoundId}-complete-meeting-after-lock-and-attendance`, async () => {
        await command(`meeting-${c.classRoundId}`, async () => {
          const actor = await classPage(c, null, leader(c), 'Họp lớp');
          for (const field of ['startedAt', 'endedAt']) await actor.page.locator(`#drl-meeting-${field}`).fill(new Date(Date.parse(marker.meeting[field]) + 7 * 3600000).toISOString().slice(0, 16));
          await actor.page.getByLabel('Nội dung họp', { exact: true }).fill(marker.meeting.content);
          const response = actor.page.waitForResponse(r => r.request().method() === 'PATCH' && new URL(r.url()).pathname === cp(c, '/hop'));
          await button(actor.page, 'Lưu thông tin họp').click(); assert.equal((await response).status(), 204);
        }, async () => sameMeeting((await get(leader(c), cp(c, '/hop'))).meeting, marker.meeting));
        const expected = c.roster.map((r, i) => [r.ballotId, ['PRESENT', 'EXCUSED_ABSENCE', 'UNEXCUSED_ABSENCE'][i % 3]]).sort();
        await command(`attendance-${c.classRoundId}`, async () => {
          const actor = await classPage(c, null, leader(c), 'Họp lớp');
          await fillAttendance(actor.page, c.roster, expected);
          const response = actor.page.waitForResponse(r => r.request().method() === 'PATCH' && new URL(r.url()).pathname === cp(c, '/diem-danh'));
          await button(actor.page, 'Lưu điểm danh').click(); assert.equal((await response).status(), 204);
        }, async () => digest((await all(leader(c), cp(c, '/diem-danh'))).map(r => [r.ballotId, r.attendanceStatus]).sort()) === digest(expected));
        assert.equal((await get(leader(c), cp(c, '/ho-so'))).readiness.unmarkedCount, 0);
      });
      await check(`M2-13-${c.classRoundId}-generate-two-original-pdfs-and-five-empty-signing-regions`, async () => {
        await command(`generate-${c.classRoundId}`, async () => {
          const actor = await classPage(c, null, leader(c), 'Hồ sơ'); await button(actor.page, 'Lập hồ sơ').click();
          const dialog = actor.page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true });
          const response = actor.page.waitForResponse(r => r.request().method() === 'POST' && new URL(r.url()).pathname === cp(c, '/ho-so'), { timeout: 180000 });
          await button(dialog, 'Xác nhận lập hồ sơ').click(); assert.equal((await response).status(), 201);
        }, async () => Boolean((await get(leader(c), cp(c, '/ho-so'))).dossierCreatedAt));
        await verifyPair(c, await get(leader(c), cp(c, '/ho-so')), marker.meeting.content);
      });
      await check(`M2-14-${c.classRoundId}-replay-locks-and-file-permission-denials`, async () => {
        const before = await get(leader(c), cp(c, '/ho-so'));
        await command(`replay-${c.classRoundId}`, async () => {
          const replay = await api(leader(c), cp(c, '/ho-so'), 'POST', {});
          assert.equal(replay.status, 200);
          assert.deepEqual(replay.data.documents, before.documents);
          assert.deepEqual((await get(leader(c), cp(c, '/ho-so'))).documents, before.documents);
        });
        await rejected(`meeting-locked-${c.classRoundId}`, leader(c), cp(c, '/hop'), 'PATCH', { location: 'Không được ghi' }, 409, 'DRL_DOSSIER_STATE_CONFLICT');
        await rejected(`attendance-locked-${c.classRoundId}`, leader(c), cp(c, '/diem-danh'), 'PATCH', { items: [{ ballotId: c.roster[0].ballotId, attendanceStatus: null }] }, 409, 'DRL_DOSSIER_STATE_CONFLICT');
        assert.ok(sameMeeting((await get(leader(c), cp(c, '/hop'))).meeting, marker.meeting));
        const otherLeader = leader(manifest.classes.find(other => other.classRoundId !== c.classRoundId));
        // Faculty who also advises this exact class legitimately has the advisor read branch.
        const faculty = session(manifest.facultyKey);
        const actors = [session(direct.key), session(manifest.adminKey), session(manifest.managerKey), session(manifest.deniedKey), otherLeader];
        if (faculty.persona.profileId !== advisor(c).persona.profileId) actors.push(faculty);
        for (const d of before.documents) for (const actor of actors) {
          if (actor.persona.key === c.leaderKey || actor.persona.key === c.advisorKey) continue;
          await verifyFileDenied(actor, d.file.fileId);
        }
      });
      await check(`M2-15-${c.classRoundId}-viewer-download-keyboard-and-three-viewports`, async () => {
        const actor = await classPage(c, null, leader(c), 'Hồ sơ');
        const detail = await get(actor, cp(c, '/ho-so'));
        for (const d of detail.documents) {
          await button(actor.page, 'Xem ' + d.title).click();
          await actor.page.waitForFunction(() => [...document.querySelectorAll('canvas')].some(c => c.width > 100 && c.height > 100));
          const download = actor.page.waitForEvent('download'); await button(actor.page, 'Tải PDF đang xem').click();
          const stream = await (await download).createReadStream(); assert.ok(stream); const chunks = []; for await (const chunk of stream) chunks.push(chunk);
          assert.equal(digest(Buffer.concat(chunks)), d.file.sha256);
          await button(actor.page, 'Về danh sách văn bản').click();
        }
        for (const viewport of [{ width: 1920, height: 1080 }, { width: 960, height: 540 }, { width: 390, height: 844 }]) {
          await actor.page.setViewportSize(viewport); assert.ok(await actor.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth));
          const tab = actor.page.getByRole('tab', { name: 'Hồ sơ', exact: true }); await tab.focus(); assert.equal(await tab.evaluate(e => document.activeElement === e), true);
          await actor.page.keyboard.press('Tab'); assert.equal(await actor.page.evaluate(() => document.activeElement !== document.body), true);
          await shot(actor.page, `dossier-${c.classRoundId}-${viewport.width}.png`);
        }
        await actor.page.setViewportSize({ width: 1920, height: 1080 });
      });
    }
    await check('M2-16-preserve-whole-school-roster-other-round-and-open-handover', async () => {
      assert.equal(await immutableScope(), marker.immutableScope);
      assert.equal((await get(session(manifest.managerKey), roundApi)).status, 'OPEN');
      assert.equal((await get(session(draft.key), op(draft))).draftTotal, '2.4');
      for (const actor of sessions.values()) assert.deepEqual(actor.errors, []);
      marker.phase = 'FINISHED_PASS'; await saveMarker();
    });
  }
  report.status = 'PASS';
} catch (error) {
  report.status = 'FAIL'; report.error = safe(error.message); process.exitCode = 1;
  console.error('DRL-111 failed. Inspect the sanitized report and reconcile the private pending command before resuming.');
  console.error(safe(error.message));
  // Capture evidence while the authenticated contexts and current form state still exist.
  for (const [key, actor] of sessions) {
    await shot(actor.page, `${verifyId ? verifyId + '-' : ''}failure-${key}.png`).catch(() => { report.observations.push({ persona: key, failureScreenshot: 'UNAVAILABLE' }); });
    report.observations.push({ persona: key, visibleButtons: await actor.page.getByRole('button').allTextContents().then(v => v.map(safe)).catch(() => []),
      visibleHeadings: await actor.page.getByRole('heading').allTextContents().then(v => v.map(safe)).catch(() => []) });
  }
} finally {
  await saveReport();
  for (const actor of sessions.values()) { actor.token = null; await actor.context.close(); }
  await browser?.close(); passwords = null;
}
