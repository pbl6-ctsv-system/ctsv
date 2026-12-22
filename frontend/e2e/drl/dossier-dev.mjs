// REAL DRL-110 journey. Run through Drl.Dossier.Smoke.ps1; no routes, stubs or TLS bypass.
import assert from 'node:assert/strict';
import { createHash, randomUUID } from 'node:crypto';
import { readFile, writeFile, mkdir } from 'node:fs/promises';
import path from 'node:path';
import { chromium } from 'playwright-core';
import { getDocument } from 'pdfjs-dist/legacy/build/pdf.mjs';

const manifestPath = process.env.CTSV_DRL_DOSSIER_DEV_MANIFEST;
const passwordText = process.env.CTSV_DRL_DOSSIER_DEV_PASSWORDS;
delete process.env.CTSV_DRL_DOSSIER_DEV_PASSWORDS;
if (!manifestPath || !passwordText) throw new Error('Use the approved private DEV runner.');
const manifest = JSON.parse((await readFile(manifestPath, 'utf8')).replace(/^\uFEFF/, ''));
let passwords = JSON.parse(passwordText);
assert.equal(manifest.version, 1);
assert.equal(manifest.origin, 'https://127.0.0.1:5173');
assert.equal(manifest.backendOrigin, 'https://127.0.0.1:8443');
assert.deepEqual(manifest.verifiedDatabase, { instance: 'DEV2022', database: 'ctsv_dev' });
assert.equal(manifest.roundId, '10003');
assert.equal(manifest.roundCode, 'DRL-2520-M2');
assert.deepEqual(manifest.classes.map(row => row.classRoundId).sort(), ['10471', '10472', '10473']);
assert.deepEqual(manifest.leaders.map(row => row.classRoundId).sort(), ['10471', '10472']);
assert.deepEqual(manifest.ballots.map(row => row.ballotId).sort(), ['28217', '28218', '28219', '28220', '28221']);
assert.ok(['Check', 'Browser'].includes(manifest.action));
const output = path.resolve(manifest.outputDir);
assert.equal(output, path.resolve('../target/drl-110-dev-real'));
await mkdir(output, { recursive: true });
const markerPath = path.join(path.dirname(manifestPath), 'drl-dossier-smoke-state.json');
const reportPath = path.join(output, manifest.action === 'Check' ? 'check.json' : 'browser-result.json');
const origin = manifest.origin;
const rootApi = '/api/ctsv/drl/lop/lop-dot';
const personas = [...manifest.leaders, manifest.advisor, manifest.manager, manifest.admin, manifest.student];
const sessions = [];
const redactions = [...Object.values(passwords), ...personas.map(row => row.username)];
const report = { status: 'RUNNING', startedAt: new Date().toISOString(), database: 'DEV2022/ctsv_dev', profile: 'dev',
  roundId: manifest.roundId, integration: manifest.action === 'Browser'
    ? 'REAL Chrome/Auth/Foundation/DRL/SQL Server/ManagedFiles/Cloudinary; verified live SYNC source'
    : 'REAL Chrome/Auth/Foundation/DRL/SQL Server; verified live SYNC source; Cloudinary configured, no upload',
  stubs: false, tlsBypass: false, screenshotsHavePrivacyMasks: true, targetedResume: manifest.resume, cases: [], observations: [] };
let browser, advisor, manager, admin, student, marker;
let reportWritable = manifest.action === 'Check';
const leaders = [];
const button = (page, name) => page.getByRole('button', { name, exact: true });
const endpoint = (entry, suffix = '') => `${rootApi}/${entry.persona.classRoundId}${suffix}`;
const digest = value => createHash('sha256').update(typeof value === 'string' || Buffer.isBuffer(value) ? value : JSON.stringify(value)).digest('hex');
const meeting = { startedAt: '2026-12-22T02:00:00.0000000Z', endedAt: '2026-12-22T03:00:00.0000000Z',
  location: 'Phòng sinh hoạt lớp - kiểm chứng DRL-110', content: 'Lớp đối chiếu kết quả rèn luyện đã chốt.\nThống nhất nội dung biên bản và bảng tổng hợp.', recommendations: null };
function safe(message) {
  let result = String(message).replace(/eyJ[A-Za-z0-9_.-]+/g, '<JWT>').replace(/https?:\/\/\S+/g, '<URL>');
  for (const value of redactions) if (typeof value === 'string' && value) result = result.replaceAll(value, '<REDACTED>');
  return result;
}
function remember(value) {
  if (!value || typeof value !== 'object') return;
  for (const [key, item] of Object.entries(value)) {
    if (typeof item === 'string' && /(?:Name|Code)$/.test(key)) redactions.push(item);
    else if (item && typeof item === 'object') remember(item);
  }
}
async function saveReport() {
  if (!reportWritable) return;
  report.finishedAt = new Date().toISOString();
  report.counts = { run: report.cases.length, pass: report.cases.filter(row => row.status === 'PASS').length,
    fail: report.cases.filter(row => row.status === 'FAIL').length, error: 0, skip: 0 };
  await writeFile(reportPath, JSON.stringify(report, null, 2));
}
async function check(id, run) {
  try { await run(); report.cases.push({ id, status: 'PASS' }); console.log(`PASS ${id}`); }
  catch (error) { report.cases.push({ id, status: 'FAIL', error: safe(error.message) }); throw error; }
  finally { await saveReport(); }
}
async function saveMarker() { marker.updatedAt = new Date().toISOString(); await writeFile(markerPath, JSON.stringify(marker, null, 2)); }
async function pending(id) { marker.pending = id; await saveMarker(); }
async function done(id) { marker.completed = [...new Set([...marker.completed, id])]; marker.pending = null; await saveMarker(); }
async function api(session, resource, method = 'GET', body) {
  assert.ok(resource.startsWith('/api/'));
  if (method !== 'GET') assert.ok(leaders.some(entry => ['hop', 'diem-danh', 'ho-so'].some(kind => endpoint(entry, '/' + kind) === resource)), 'Write escaped the two approved closed classes.');
  const result = await session.page.evaluate(async ({ resource, method, body, token }) => {
    const response = await fetch(resource, { method, credentials: 'include', cache: 'no-store', redirect: 'error',
      signal: AbortSignal.timeout(90000), headers: { Authorization: 'Bearer ' + token, Accept: 'application/json',
        ...(method === 'GET' ? {} : { 'X-CSRF-Protection': '1' }), ...(body === undefined ? {} : { 'Content-Type': 'application/json' }) },
      ...(body === undefined ? {} : { body: JSON.stringify(body) }) });
    const text = await response.text();
    return { status: response.status, data: text ? JSON.parse(text) : null };
  }, { resource, method, body, token: session.token });
  remember(result.data);
  return result;
}
async function get(session, resource) { const result = await api(session, resource); assert.equal(result.status, 200); return result.data; }
function problem(result, status, code) { assert.equal(result.status, status); assert.equal(result.data.errorCode ?? result.data.code, code); }
async function login(persona) {
  assert.equal(typeof passwords[persona.key], 'string');
  const context = await browser.newContext({ ignoreHTTPSErrors: false, viewport: { width: 1920, height: 1080 } });
  const page = await context.newPage(); page.setDefaultTimeout(20000);
  const session = { context, page, persona, token: null, errors: [] }; sessions.push(session);
  page.on('pageerror', error => session.errors.push(safe(error.message)));
  await page.goto(origin);
  await page.getByLabel('Tên đăng nhập', { exact: true }).fill(persona.username);
  await page.getByLabel('Mật khẩu', { exact: true }).fill(passwords[persona.key]);
  const responsePromise = page.waitForResponse(response => new URL(response.url()).pathname === '/api/xac-thuc/dang-nhap');
  await button(page, 'Đăng nhập').click();
  const response = await responsePromise; assert.equal(response.status(), 200);
  const issue = await response.json(); session.token = issue.accessToken; assert.equal(typeof session.token, 'string');
  redactions.push(session.token);
  await button(page, 'Đăng xuất').waitFor();
  const permissions = await get(session, '/api/ctsv/nen-tang/toi/quyen-han');
  assert.ok(!permissions.degradedModules?.includes('DRL'));
  return session;
}
async function protectedState() {
  const rounds = [];
  for (const id of ['10002', '3', '10003']) {
    const value = await get(manager, `/api/ctsv/drl/quan-ly/dot/${id}`);
    const assignments = await get(manager, `/api/ctsv/drl/quan-ly/dot/${id}/phan-cong`);
    const roster = await get(manager, `/api/ctsv/drl/quan-ly/dot/${id}/danh-sach-xet/tong-hop`);
    assert.equal(value.status, 'OPEN');
    if (id === '10002') assert.deepEqual([value.roundCode, value.scope.studentCount, value.scope.classCount, value.scope.facultyCount], ['DRL-2510-01', 14287, 396, 9]);
    rounds.push({ id, hash: digest({ status: value.status, schedule: value.schedule, scope: value.scope,
      formVersionId: value.formVersionId,
      assignments: { classes: assignments.classScopes.map(row => ({ classRoundId: row.classRoundId, evaluationClassId: row.evaluationClassId,
        facultyRoundId: row.facultyRoundId, ballotCount: row.ballotCount, advisorConfirmed: row.advisorConfirmed,
        advisorConfirmedAt: row.advisorConfirmedAt, leaderId: row.leader.assigned?.id ?? null, advisorId: row.advisor.assigned?.id ?? null })),
      faculties: assignments.facultyScopes.map(row => ({ facultyRoundId: row.facultyRoundId, facultyId: row.facultyId,
        representativeId: row.representative.assigned?.id ?? null })) },
      roster: roster.groups.map(row => ({ evaluationClassId: row.evaluationClassId, facultyId: row.facultyId,
        studentIds: row.studentIds, ballotIds: row.ballotIds })) }) });
  }
  const frozen = [];
  for (const id of ['10471', '10472', '10473']) {
    const context = await get(advisor, `${rootApi}/${id}`);
    assert.equal(Boolean(context.classLockedAt), id !== '10473');
    const roster = await get(advisor, `${rootApi}/${id}/phieu?status=ALL&page=0&size=20`);
    frozen.push({ classRoundId: id, classLockedAt: context.classLockedAt,
      snapshots: roster.items.map(row => ({ ballotId: row.ballotId, selfConfirmed: row.selfConfirmed,
        classScored: row.classScored, classTotal: row.classTotal, lockedClassTotal: row.lockedClassTotal, lockedClassScoreSource: row.lockedClassScoreSource })) });
    if (id === '10473') {
      const detail = await get(advisor, `${rootApi}/${id}/ho-so`);
      assert.equal(detail.dossierCreatedAt, null); assert.ok(detail.readiness.blockingReasons.includes('CLASS_NOT_LOCKED'));
      assert.deepEqual(detail.allowedActions, []);
      frozen.at(-1).meeting = (await get(advisor, `${rootApi}/${id}/hop`)).meeting;
      frozen.at(-1).attendance = (await get(advisor, `${rootApi}/${id}/diem-danh`)).items.map(row => [row.ballotId, row.attendanceStatus]);
    }
  }
  return { rounds, frozenHash: digest(frozen) };
}
async function open(entry, tab) {
  await entry.page.goto(`${origin}/lop/drl?roundLifecycle=ACTIVE&classRoundId=${entry.persona.classRoundId}`);
  await entry.page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
  await entry.page.getByRole('tab', { name: tab, exact: true }).click();
  await entry.page.getByRole('heading', { name: tab === 'Họp lớp' ? 'Thông tin cuộc họp' : 'Hồ sơ lớp', exact: true }).waitFor();
}
async function screenshot(page, name, failure = false) {
  const masks = [page.locator('[aria-label="Tài khoản và đăng xuất"]'), page.locator('p[class*="context"]'),
    page.getByText(/^GVCN:/), page.locator('tbody td:nth-child(-n+2)'), page.locator('canvas'),
    page.getByLabel('Tên đăng nhập', { exact: true }), page.getByLabel('Mật khẩu', { exact: true })];
  if (failure) masks.push(page.locator('main'));
  await page.screenshot({ path: path.join(output, name), fullPage: false, mask: masks });
}
async function saveUi(entry, kind, label, expected, readActual) {
  const id = `${entry.persona.classRoundId}:${kind}`;
  const actual = await readActual();
  if (marker.completed.includes(id)) { assert.deepEqual(actual, expected); return; }
  if (marker.pending === id) { assert.deepEqual(actual, expected, 'Uncertain write is not proven committed; inspect state before another write.'); await done(id); return; }
  assert.equal(marker.pending, null);
  await pending(id);
  const response = entry.page.waitForResponse(response => response.request().method() === 'PATCH' && new URL(response.url()).pathname === endpoint(entry, kind === 'attendance' ? '/diem-danh' : '/hop'));
  await button(entry.page, label).click(); assert.equal((await response).status(), 204);
  await entry.page.getByText(kind === 'attendance' ? 'Đã lưu điểm danh.' : 'Đã lưu thông tin họp.', { exact: true }).waitFor();
  assert.deepEqual(await readActual(), expected); await done(id);
}
async function fileBytes(session, fileId) {
  return session.page.evaluate(async ({ id, token }) => {
    const response = await fetch('/api/ctsv/tep/' + id + '/noi-dung', { cache: 'no-store', credentials: 'include', redirect: 'error', headers: { Authorization: 'Bearer ' + token } });
    return { status: response.status, bytes: Array.from(new Uint8Array(await response.arrayBuffer())),
      headers: Object.fromEntries(['content-type', 'content-disposition', 'cache-control', 'vary', 'x-content-type-options', 'content-security-policy'].map(name => [name, response.headers.get(name)])) };
  }, { id: fileId, token: session.token });
}
async function verifyPair(entry, detail) {
  assert.ok(detail.classLockedAt); assert.ok(detail.dossierCreatedAt); assert.equal(detail.readiness, null);
  assert.match(detail.dataSnapshotSha256, /^[a-f0-9]{64}$/); assert.deepEqual(detail.allowedActions, []);
  assert.deepEqual(detail.documents.map(row => row.documentType), ['BIEN_BAN', 'BANG_TONG_HOP']);
  const texts = [];
  for (const document of detail.documents) {
    const summary = document.documentType === 'BANG_TONG_HOP';
    assert.equal(document.layoutVersion, 'drl-dossier-5'); assert.deepEqual(document.allowedActions, ['viewAttachment', 'downloadPdf']);
    assert.deepEqual(document.file.allowedActions, document.allowedActions);
    assert.equal(document.file.contentType, 'application/pdf'); assert.ok(Number(document.file.size) > 0 && Number(document.file.size) <= 10000000);
    assert.deepEqual(document.signingSlots.map(row => row.signerRole), summary ? ['khoa', 'gvcn', 'lop_truong'] : ['gvcn', 'lop_truong']);
    const bytes = await fileBytes(entry, document.file.fileId);
    assert.equal(bytes.status, 200); const data = Buffer.from(bytes.bytes);
    assert.equal(digest(data), document.file.sha256); assert.equal(data.length, Number(document.file.size));
    assert.equal(data.subarray(0, 5).toString(), '%PDF-');
    assert.match(bytes.headers['content-type'], /^application\/pdf/); assert.match(bytes.headers['content-disposition'], /^attachment;/);
    assert.match(bytes.headers['cache-control'], /no-store/); assert.match(bytes.headers['cache-control'], /private/);
    assert.match(bytes.headers.vary, /Authorization/i); assert.equal(bytes.headers['x-content-type-options'], 'nosniff'); assert.equal(bytes.headers['content-security-policy'], 'sandbox');
    const loading = getDocument({ data: Uint8Array.from(data), useSystemFonts: false, isEvalSupported: false });
    const pdf = await loading.promise;
    try {
      assert.equal(pdf.numPages, document.file.pageCount);
      const metadata = await pdf.getMetadata(); assert.equal(metadata.info.Subject, 'drl-dossier-5');
      let text = '';
      for (let page = 1; page <= pdf.numPages; page++) {
        const value = await pdf.getPage(page); assert.equal(value.rotate, 0);
        assert.ok(Math.abs(value.view[2] - 595.28) < .02 && Math.abs(value.view[3] - 841.89) < .02);
        text += (await value.getTextContent()).items.map(item => item.str ?? '').join(' ') + '\n';
      }
      assert.ok(!/Thư ký|THƯ KÝ/.test(text)); texts.push(text);
      for (const slot of document.signingSlots) {
        assert.equal(slot.state, 'PREPARED'); assert.deepEqual(slot.allowedActions, []);
        assert.equal(slot.page, pdf.numPages); assert.equal(slot.width, summary ? 150 : 200); assert.equal(slot.height, summary ? 60 : 80);
        assert.ok(slot.x >= 56.69 - .02 && slot.x + slot.width <= 566.93 + .02 && slot.y >= 28.35);
        assert.ok(slot.y + slot.height < 841.89 - 28.35);
      }
      assert.equal(new Set(document.signingSlots.map(slot => slot.y)).size, 1);
      if (summary) assert.ok(document.signingSlots[2].x < document.signingSlots[1].x && document.signingSlots[1].x < document.signingSlots[0].x);
      else assert.ok(document.signingSlots[0].x < document.signingSlots[1].x);
    } finally { await loading.destroy(); }
  }
  const rows = (await get(entry, endpoint(entry, '/diem-danh'))).items;
  for (const row of rows) assert.ok(texts[1].includes(row.studentCode), 'Summary preserves source student codes.');
  assert.ok(texts[0].includes('Khung điểm') && texts[0].includes('N = 2'));
  assert.ok(texts[0].includes('Lớp đối chiếu kết quả rèn luyện đã chốt.'));
  assert.ok(texts[1].includes('0,0'), 'The real zero and non-assessment rows keep their locked score.');
  report.observations.push({ classRoundId: entry.persona.classRoundId, snapshotSha256: detail.dataSnapshotSha256,
    documents: detail.documents.map(row => ({ documentId: row.documentId, versionId: row.documentVersionId, fileId: row.file.fileId,
      sha256: row.file.sha256, pageCount: row.file.pageCount, layoutVersion: row.layoutVersion, signingSlots: row.signingSlots })) });
}

try {
  browser = await chromium.launch({ channel: 'chrome', headless: true }); report.browser = browser.version();
  await check('DEV110-01-real-personas-closed-fixture-and-protected-rounds', async () => {
    manager = await login(manifest.manager); advisor = await login(manifest.advisor); admin = await login(manifest.admin); student = await login(manifest.student);
    for (const persona of manifest.leaders) leaders.push(await login(persona));
    const protectedBefore = await protectedState();
    for (const entry of leaders) {
      const context = await get(entry, endpoint(entry)); assert.equal(context.roundId, manifest.roundId); assert.ok(context.classLockedAt);
      const detail = await get(entry, endpoint(entry, '/ho-so')); assert.ok(detail.classLockedAt);
    }
    if (manifest.action === 'Browser') {
      if (manifest.resume) {
        marker = JSON.parse(await readFile(markerPath, 'utf8')); assert.equal(marker.version, 1); assert.equal(marker.root, manifest.root); assert.equal(marker.roundId, manifest.roundId);
        assert.notEqual(marker.phase, 'FINISHED_PASS'); assert.deepEqual(protectedBefore, marker.protectedBefore);
        const old = await readFile(reportPath, 'utf8');
        await writeFile(path.join(output, `browser-result-before-resume-${randomUUID()}.json`), old, { flag: 'wx' });
        reportWritable = true;
      } else {
        for (const entry of leaders) {
          const detail = await get(entry, endpoint(entry, '/ho-so')); assert.equal(detail.dossierCreatedAt, null);
          assert.deepEqual((await get(entry, endpoint(entry, '/hop'))).meeting, { startedAt: null, endedAt: null, location: null, content: null, recommendations: null });
          assert.ok((await get(entry, endpoint(entry, '/diem-danh'))).items.every(row => row.attendanceStatus === null));
        }
        marker = { version: 1, root: manifest.root, roundId: manifest.roundId, phase: 'STARTED', pending: null, completed: [], protectedBefore };
        await writeFile(markerPath, JSON.stringify(marker, null, 2), { flag: 'wx' });
        reportWritable = true;
      }
    } else report.observations.push({ protectedState: protectedBefore });
  });
  await check('DEV110-02-cross-class-admin-and-student-dossier-denials', async () => {
    for (const entry of leaders) {
      const other = leaders.find(row => row !== entry);
      for (const kind of ['hop', 'diem-danh', 'ho-so']) problem(await api(entry, endpoint(other, '/' + kind)), 404, 'RESOURCE_NOT_FOUND');
      for (const actor of [admin, student]) problem(await api(actor, endpoint(entry, '/ho-so')), 404, 'RESOURCE_NOT_FOUND');
      assert.deepEqual((await get(advisor, endpoint(entry, '/hop'))).allowedActions, []);
    }
  });
  if (manifest.action === 'Browser') {
    for (const entry of leaders) {
      const id = entry.persona.classRoundId;
      await check(`DEV110-03-${id}-partial-meeting-persists-and-keeps-readiness-blocked`, async () => {
        if (marker.completed.includes(`${id}:meeting`) || marker.pending === `${id}:meeting`) {
          assert.deepEqual((await get(entry, endpoint(entry, '/hop'))).meeting, meeting);
          return;
        }
        await open(entry, 'Họp lớp');
        await entry.page.getByLabel('Địa điểm', { exact: true }).fill(meeting.location);
        await saveUi(entry, 'partial', 'Lưu thông tin họp', { startedAt: null, endedAt: null, location: meeting.location, content: null, recommendations: null }, async () => (await get(entry, endpoint(entry, '/hop'))).meeting);
        await open(entry, 'Họp lớp'); assert.equal(await entry.page.getByLabel('Địa điểm', { exact: true }).inputValue(), meeting.location);
        const detail = await get(entry, endpoint(entry, '/ho-so')); assert.deepEqual(detail.allowedActions, []);
        assert.deepEqual(detail.readiness.blockingReasons, ['MEETING_INCOMPLETE', 'ATTENDANCE_INCOMPLETE']);
      });
      await check(`DEV110-04-${id}-complete-meeting-and-all-three-attendance-states`, async () => {
        if (!marker.completed.includes(`${id}:meeting`)) {
          await open(entry, 'Họp lớp');
          await entry.page.getByLabel('Bắt đầu họp', { exact: true }).fill('2026-12-22T09:00');
          await entry.page.getByLabel('Kết thúc họp', { exact: true }).fill('2026-12-22T10:00');
          await entry.page.getByLabel('Nội dung họp', { exact: true }).fill(meeting.content);
          await saveUi(entry, 'meeting', 'Lưu thông tin họp', meeting, async () => (await get(entry, endpoint(entry, '/hop'))).meeting);
        }
        const roster = (await get(entry, endpoint(entry, '/diem-danh'))).items;
        assert.equal(roster.length, 2);
        const expected = roster.map((row, index) => [row.ballotId, index === 0 ? 'PRESENT' : id === '10471' ? 'EXCUSED_ABSENCE' : 'UNEXCUSED_ABSENCE']);
        if (!marker.completed.includes(`${id}:attendance`)) {
          await open(entry, 'Họp lớp');
          for (const [index, row] of roster.entries()) await entry.page.getByRole('combobox', { name: 'Điểm danh ' + (row.studentName ?? row.studentCode ?? 'sinh viên'), exact: true }).selectOption(expected[index][1]);
          await saveUi(entry, 'attendance', 'Lưu điểm danh', expected, async () => (await get(entry, endpoint(entry, '/diem-danh'))).items.map(row => [row.ballotId, row.attendanceStatus]));
        }
        assert.deepEqual((await get(entry, endpoint(entry, '/diem-danh'))).items.map(row => [row.ballotId, row.attendanceStatus]), expected);
        assert.deepEqual((await get(entry, endpoint(entry, '/hop'))).meeting, meeting);
        const detail = await get(entry, endpoint(entry, '/ho-so'));
        if (!detail.dossierCreatedAt) { assert.deepEqual(detail.readiness, { blockingReasons: [], missingMeetingFields: [], unmarkedCount: 0 }); assert.deepEqual(detail.allowedActions, ['generateDossier']); }
        await open(entry, 'Họp lớp'); await screenshot(entry.page, `meeting-${id}-1920.png`);
      });
      await check(`DEV110-05-${id}-generate-real-private-pair-and-five-slots`, async () => {
        let detail = await get(entry, endpoint(entry, '/ho-so'));
        const operation = `${id}:generate`;
        if (!detail.dossierCreatedAt) {
          assert.notEqual(marker.pending, operation, 'Previous generation is unresolved. Inspect its committed state before an explicit new attempt.');
          assert.equal(marker.pending, null); await open(entry, 'Hồ sơ'); await pending(operation);
          const response = entry.page.waitForResponse(response => response.request().method() === 'POST' && new URL(response.url()).pathname === endpoint(entry, '/ho-so'), { timeout: 120000 });
          await button(entry.page, 'Lập hồ sơ').click(); assert.equal((await response).status(), 201);
          await entry.page.getByText(/Đã lập hồ sơ lúc/).waitFor(); detail = await get(entry, endpoint(entry, '/ho-so'));
        }
        await verifyPair(entry, detail); await done(operation);
      });
      await check(`DEV110-06-${id}-replay-stable-locks-and-file-denials`, async () => {
        const before = await get(entry, endpoint(entry, '/ho-so'));
        const meetingBefore = (await get(entry, endpoint(entry, '/hop'))).meeting;
        const attendanceBefore = (await get(entry, endpoint(entry, '/diem-danh'))).items.map(row => [row.ballotId, row.attendanceStatus]);
        const replay = await api(entry, endpoint(entry, '/ho-so'), 'POST', {}); assert.equal(replay.status, 200);
        assert.deepEqual(replay.data.documents, before.documents); assert.equal(replay.data.dataSnapshotSha256, before.dataSnapshotSha256);
        problem(await api(entry, endpoint(entry, '/hop'), 'PATCH', { location: 'Không được ghi' }), 409, 'DRL_DOSSIER_STATE_CONFLICT');
        const row = (await get(entry, endpoint(entry, '/diem-danh'))).items[0];
        problem(await api(entry, endpoint(entry, '/diem-danh'), 'PATCH', { items: [{ ballotId: row.ballotId, attendanceStatus: null }] }), 409, 'DRL_DOSSIER_STATE_CONFLICT');
        assert.deepEqual((await get(entry, endpoint(entry, '/hop'))).meeting, meetingBefore);
        assert.deepEqual((await get(entry, endpoint(entry, '/diem-danh'))).items.map(row => [row.ballotId, row.attendanceStatus]), attendanceBefore);
        assert.deepEqual((await get(entry, endpoint(entry, '/hop'))).allowedActions, []);
        const advisorDetail = await get(advisor, endpoint(entry, '/ho-so')); assert.deepEqual(advisorDetail.documents, before.documents);
        for (const document of before.documents) {
          const advisorFile = await fileBytes(advisor, document.file.fileId);
          assert.equal(advisorFile.status, 200);
          assert.equal(digest(Buffer.from(advisorFile.bytes)), document.file.sha256, 'The assigned advisor can read the same original bytes.');
          const resource = `/api/ctsv/tep/${document.file.fileId}/noi-dung`;
          for (const actor of [leaders.find(row => row !== entry), student, admin]) {
            const denied = await api(actor, resource); problem(denied, 404, 'NOT_FOUND');
            assert.ok(!JSON.stringify(denied.data).includes('https://res.cloudinary.com'));
          }
        }
        await open(entry, 'Họp lớp'); assert.equal(await button(entry.page, 'Lưu thông tin họp').count(), 0);
      });
      await check(`DEV110-07-${id}-shared-viewer-and-download-original-bytes`, async () => {
        await open(entry, 'Hồ sơ');
        for (const [index, name] of ['Xem Biên bản họp lớp', 'Xem Bảng tổng hợp'].entries()) {
          await button(entry.page, name).click();
          await entry.page.waitForFunction(() => [...document.querySelectorAll('canvas')].some(canvas => {
            if (canvas.hidden || canvas.width < 100) return false;
            const data = canvas.getContext('2d')?.getImageData(0, 0, canvas.width, canvas.height).data;
            if (!data) return false; let dark = 0, white = 0;
            for (let i = 0; i < data.length; i += 4) { if (data[i + 3] !== 255) continue; if (data[i] < 100 && data[i + 1] < 100 && data[i + 2] < 100) dark++; if (data[i] > 240 && data[i + 1] > 240 && data[i + 2] > 240) white++; }
            return dark > 20 && white > 1000;
          }));
          const downloadPromise = entry.page.waitForEvent('download'); await button(entry.page, 'Tải PDF đang xem').click();
          const download = await downloadPromise; const stream = await download.createReadStream(); assert.ok(stream);
          const chunks = []; for await (const chunk of stream) chunks.push(chunk);
          const detail = await get(entry, endpoint(entry, '/ho-so')); assert.equal(digest(Buffer.concat(chunks)), detail.documents[index].file.sha256);
        }
        for (const viewport of [{ width: 1920, height: 1080 }, { width: 960, height: 540 }, { width: 390, height: 844 }]) {
          await entry.page.setViewportSize(viewport);
          assert.ok(await entry.page.evaluate(() => document.documentElement.scrollWidth <= window.innerWidth + 1));
          await screenshot(entry.page, `dossier-${id}-${viewport.width}.png`);
        }
        await entry.page.setViewportSize({ width: 1920, height: 1080 });
      });
    }
    await check('DEV110-08-frozen-scores-third-class-and-preserved-rounds-unchanged', async () => {
      assert.deepEqual(await protectedState(), marker.protectedBefore);
      for (const session of sessions) assert.deepEqual(session.errors, []);
      marker.phase = 'FINISHED_PASS'; await saveMarker();
      report.observations.push({ preservedSchoolAndOldRound: true, frozenScoreSnapshotsUnchanged: true, untouchedClassRoundId: '10473' });
    });
  }
  report.status = 'PASS';
} catch (error) {
  report.status = 'FAIL'; report.error = safe(error.message); process.exitCode = 1;
  console.error('DEV DRL-110 smoke failed. Inspect sanitized report and private state before any further write.');
  console.error(safe(error.message));
  for (const [index, session] of sessions.entries()) await screenshot(session.page, `failure-persona-${index + 1}.png`, true).catch(() => { report.observations.push({ failedScreenshotPersona: index + 1 }); });
} finally {
  await saveReport();
  for (const session of sessions) { session.token = null; await session.context.close(); }
  await browser?.close(); passwords = null;
}
