import { pdfBytes } from './pdf-fixture.mjs';
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { openDrlSession, drlSuite, button, VIEWPORTS, assertCleanViewport, assertPinnedReader, assertNoA11yViolations, collection, problem } from './drl-browser.mjs';
import { loginToOverview } from '../admin-browser.mjs';
import { classEndpoint, classFixture } from './class-fixtures.mjs';
import { createHash } from 'node:crypto';
async function fillAttendance(page, roster, expected) {
  const table = page.getByRole('table', { name: 'Danh sách điểm danh', exact: true });
  const statuses = new Map(expected);
  await table.waitFor();
  const pageSize = await table.locator('tbody tr').count();
  assert.ok(pageSize > 0);
  for (const [index, row] of roster.entries()) {
    if (index && index % pageSize === 0) await page.getByRole('button', { name: 'Trang sau', exact: true }).click();
    const tr = table.getByRole('row').filter({ has: page.getByRole('cell', { name: row.studentCode, exact: true }) });
    const choice = {PRESENT:'Có mặt',EXCUSED_ABSENCE:'Vắng có phép',UNEXCUSED_ABSENCE:'Vắng không phép'}[statuses.get(row.ballotId)];
    await tr.getByRole('button',{name:choice+' · '+row.studentName,exact:true}).click();
  }
}
const output = '../target/drl-ui-leader/dossier';
const harness = drlSuite(output);
async function session(t, options = {}) {
  const fixture = classFixture({ readOnly: options.readOnly, context: { classLockedAt: options.incomplete ? null : '2026-12-20T00:00:00Z', ...(options.faculty ? {handover:{leaderMinutes:'SIGNED',leaderSummary:'SIGNED',advisorMinutes:'SIGNED',advisorSummary:'SIGNED',submittedAt:'2026-12-21T01:00:00Z',dossierCreatedAt:'2026-12-21T00:00:00Z',facultySignedAt:null}} : {}), lockOverviewAvailable: false, ...(options.beforeWindow ? { scoreVisible: false } : {}) } });
  const profile = { username: 'lt.demo', accountId: '301', displayName: 'Người dùng thử', functions: [] };
  const writes = [];
  let readOnly = !!options.readOnly;
  let failRead = false;
  let created = !!options.created;
  const fileReads = [];
  const reads = [];
  let savePending = !!options.pendingSave;
  let saved = false;
  const completed = new Set();
  const meeting = { startedAt: '2026-12-20T01:00:00Z', endedAt: '2026-12-20T02:00:00Z', location: 'Phòng A', content: 'Đối chiếu kết quả.', recommendations: null };
  const attendance = fixture.rows.map((row, index) => ({ ballotId: row.ballotId, studentId: row.studentId, studentCode: row.studentCode, studentName: row.studentName, attendanceStatus: index ? 'EXCUSED_ABSENCE' : 'PRESENT', allowedActions: options.readOnly ? [] : ['update'] }));
  if (options.manyAttendance) attendance.push(...Array.from({ length: 23 }, (_, index) => ({ ...attendance[0], ballotId: String(800 + index), studentId: String(900 + index), studentCode: String(20000 + index), studentName: 'Sinh viên có họ tên dài để kiểm tra bố cục điểm danh số ' + (index + 1) })));
  if(options.unmarked) for (const row of attendance.slice(1)) row.attendanceStatus=null;
  const assigned = { slotId: '401', signerRole: options.readOnly ? 'gvcn' : 'lop_truong',
    page: 2, x: 15, y: 20, width: 40, height: 25, state: 'PREPARED', allowedActions: [] };
  const documents = ['BIEN_BAN', 'BANG_TONG_HOP'].map((type, index) => {
    const bytes = pdfBytes('SYNTHETIC DRL ' + type, options.signing);
    return { documentId: String(1001 + index), documentVersionId: String(2001 + index), documentType: type, title: type === 'BIEN_BAN' ? 'Biên bản họp lớp' : 'Bảng tổng hợp kết quả ĐRL', layoutVersion: 'drl-dossier-2',
      file: { fileId: String(3001 + index), fileName: type + '.pdf', contentType: 'application/pdf', size: String(bytes.length), sha256: createHash('sha256').update(bytes).digest('hex'), pageCount: options.signing ? 2 : 1, allowedActions: ['viewAttachment', 'downloadPdf'] }, signingSlots: options.signing ? [assigned] : [], allowedActions: ['viewAttachment', 'downloadPdf'] };
  });
  const actions = () => readOnly || created ? [] : ['update'];
  const dossier = () => ({ classRoundId: '801', classLockedAt: fixture.context.classLockedAt, dossierCreatedAt: created ? '2026-12-21T00:00:00Z' : null, serverTime: new Date().toISOString(), dataSnapshotSha256: created ? 'a'.repeat(64) : null, documents: created ? documents : [], readiness: created ? null : options.incomplete ? { blockingReasons: ['CLASS_NOT_LOCKED', 'MEETING_INCOMPLETE', 'ATTENDANCE_INCOMPLETE'], missingMeetingFields: ['location', 'content'], unmarkedCount: 2 } : { blockingReasons: [], missingMeetingFields: [], unmarkedCount: 0 }, allowedActions: options.readOnly || created || options.incomplete ? [] : ['generateDossier'] });
  const { page } = await openDrlSession(t, { ...harness, output, profile, permissions: [], viewport: options.viewport, handleApi: async (route, url) => {
    const signingDocument = documents.find(document => url.pathname === '/api/ctsv/drl/van-ban/' + document.documentId);
    if (options.signing && signingDocument) {
      reads.push({ kind: 'signing' });
      const summary = signingDocument.documentType === 'BANG_TONG_HOP';
      const savedHere = saved || completed.has(signingDocument.documentId);
      const readonly = options.historical || options.noAction || (options.faculty && !summary) || savedHere;
      if (saved && options.failReadAfterWrite) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      return route.fulfill({ headers: { ETag: savePending ? '"save-pdf"' : '"class-pdf"' }, json: {
        ...signingDocument, classRoundId: '801', provider: options.historical ? 'STUB' : 'REAL',
        signingEmail: readonly || savePending || options.missingEmail ? null : 'signer@example.test',
        activeAttempt: savePending ? { attemptId: '99', slotId: '401', phase: 'SAVE', state: 'PENDING_SAVE' } : null,
        signingSlots: [{ ...assigned, signerRole: summary && options.faculty ? 'khoa' : assigned.signerRole,
          state: savedHere ? 'SIGNED' : savePending ? 'PENDING_SAVE' : 'PREPARED',
          allowedActions: readonly ? [] : savePending ? ['retrySave'] : ['sign'], assignedName: 'Người được giao',
          signedBy: savedHere ? 'Tên trên chứng thư' : null, signedAt: savedHere ? '2026-12-25T00:00:00Z' : null }],
      } });
    }
    if (options.signing && url.pathname === '/api/ctsv/drl/van-ban/1001/luot-ky/99/thu-luu-lai') {
      writes.push({ kind: 'retrySave', headers: route.request().headers(), body: route.request().postDataJSON() });
      if (options.holdWrite) await options.holdWrite;
      savePending = !!options.stillPending && writes.length === 1;
      saved = !savePending;
      return route.fulfill({ status: saved ? 200 : 202, headers: { 'Idempotency-Replayed': 'false' },
        json: { attemptId: '99', documentId: '1001', slotId: '401', state: saved ? 'SIGNED' : 'PENDING_SAVE' } });
    }
    if (options.complete && url.pathname.endsWith('/vi-tri/401/ky')) {
      const documentId=url.pathname.split('/').at(-4);
      completed.add(documentId);
      writes.push({documentId,headers:route.request().headers()});
      if (completed.size===2 && options.advisorFirst) {
        const now=new Date().toISOString();
        fixture.context={...fixture.context,advisorConfirmed:true,advisorConfirmedAt:now,
          handover:{leaderMinutes:'SIGNED',leaderSummary:'SIGNED',advisorMinutes:'SIGNED',advisorSummary:'SIGNED',
            dossierCreatedAt:'2026-12-21T00:00:00Z',submittedAt:now,facultySignedAt:null}};
      }
      if (completed.size===2 && options.readOnly) fixture.context={...fixture.context,advisorConfirmed:true,advisorConfirmedAt:new Date().toISOString()};
      return route.fulfill({status:200,headers:{'Idempotency-Replayed':'false'},
        json:{attemptId:'99',documentId,slotId:'401',state:'SIGNED'}});
    }
    if (options.signing && url.pathname === '/api/ctsv/drl/van-ban/1001/vi-tri/401/ky') {
      writes.push(route.request().headers());
      if (options.unknown && writes.length === 1) return problem(route, 503, 'RESULT_UNKNOWN');
      return problem(route, 412, 'ETAG_MISMATCH');
    }
    const fileIndex = documents.findIndex(document => url.pathname === '/api/ctsv/tep/' + document.file.fileId + '/noi-dung');
    if (fileIndex >= 0) { fileReads.push(documents[fileIndex].file.fileId); return route.fulfill({ contentType: 'application/pdf', headers: { 'Content-Disposition': 'attachment', 'Cache-Control': 'no-store, private' }, body: pdfBytes('SYNTHETIC DRL ' + documents[fileIndex].documentType, options.signing) }); }
    if (failRead && options.failClassContext && url.pathname === classEndpoint + '/801') return problem(route, 500, 'INTERNAL_ERROR');
    if (!url.pathname.match(/\/801\/(hop|diem-danh|ho-so)$/)) return fixture.respond(route, url);
    const method = route.request().method();
    const kind = url.pathname.split('/').at(-1);
    if (options.denied) return problem(route, 403, 'PERMISSION_DENIED');
    if (method === 'GET') {
      reads.push({ kind, query: url.search });
      if (failRead) return problem(route, 500, 'INTERNAL_ERROR');
      if (kind === 'hop') return route.fulfill({ json: { classRoundId: '801', classLockedAt: fixture.context.classLockedAt, dossierCreatedAt: created ? '2026-12-21T00:00:00Z' : null, serverTime: new Date().toISOString(), meeting, participants: { classLeaderName: 'Nguyễn Minh An', advisorName: 'Trần Ngọc Bảo' }, attendanceSummary: { studentCount: attendance.length, presentCount: attendance.filter(r=>r.attendanceStatus==='PRESENT').length,
        excusedAbsentCount: attendance.filter(r=>r.attendanceStatus==='EXCUSED_ABSENCE').length,
        unexcusedAbsentCount: attendance.filter(r=>r.attendanceStatus==='UNEXCUSED_ABSENCE').length,
        unmarkedCount: attendance.filter(r=>r.attendanceStatus===null).length }, allowedActions: actions() } });
      if (kind === 'diem-danh') {
        const status = url.searchParams.get('status');
        const keyword = url.searchParams.get('keyword')?.toLowerCase() ?? '';
        const filtered = attendance.filter(row => (status === 'ALL' || (status === 'UNMARKED' ? row.attendanceStatus === null : row.attendanceStatus === status)) && (!keyword || (row.studentCode + ' ' + row.studentName).toLowerCase().includes(keyword)));
        return route.fulfill({ json: collection(url, filtered, actions(), { scope: 'LOP' }) });
      }
      if (options.hideFiles) {
        const data=dossier();
        return route.fulfill({json:{...data,documents:data.documents.map(doc=>({...doc,allowedActions:[]}))}});
      }
      return route.fulfill({ json: dossier() });
    }
    writes.push({ kind, method, body: route.request().postDataJSON(), headers: route.request().headers() });
    if (kind === 'hop' && options.meetingError) return problem(route, 400, 'VALIDATION_ERROR', 'Địa điểm cần điều chỉnh.', { errors: [{ field: 'location', scope: 'FIELD', code: 'VALIDATION_ERROR', message: 'Địa điểm cần điều chỉnh.' }] });
    if (kind === 'hop') Object.assign(meeting, route.request().postDataJSON());
    if (kind === 'diem-danh') for (const item of route.request().postDataJSON().items) Object.assign(attendance.find(row => row.ballotId === item.ballotId), item);
    if (options.holdWrite) await options.holdWrite;
    if (options.failReadAfterWrite) failRead = true;
    if (kind === 'ho-so') {
      if (options.uncertainGeneration) { if (options.committedBeforeTimeout) created = true; return problem(route, 504, 'INTERNAL_ERROR'); }
      created = true;
      return route.fulfill({ status: 201, json: dossier() });
    }
    return route.fulfill({ status: 204 });
  } });
  await page.route('**/api/ctsv/nen-tang/toi/quyen-han', route => route.fulfill({ json: { authzRevision: 'c3-u1', identity: { userId: '301', studentId: '501', staffId: null }, authFunctions: ['ctsv.access'], platformPermissions: [], managementPermissions: {}, degradedModules: [], contextualAreas: { DRL: { LOP: { mode: 'ACTIVE', roleAccess: [{ roleCode: options.readOnly ? 'gvcn' : 'lop_truong', mode: 'ACTIVE' }], navPermissions: ['drl.class.read', ...(options.readOnly ? [] : ['drl.class.manage'])] } } } } }));
  await loginToOverview(page, harness.origin, profile);
  await page.goto(harness.origin + '/lop/drl?classRoundId=801' + (options.section ? '&classSection=' + options.section : ''));
  await page.getByRole('tab',{name:'Sinh viên'}).waitFor();
  return { page, writes, reads, meeting, attendance, fileReads, recover() { failRead = false; }, revokeWrite() { readOnly = true; } };
}

test('generation requires explicit confirmation and replaces the document table only when a PDF is opened', async t => {
  let finish;
  const held = new Promise(resolve => { finish = resolve; });
  const { page, writes, fileReads } = await session(t, { holdWrite: held });
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await button(page, 'Lập hồ sơ').click();
  const dialog = page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true });
  await dialog.waitFor();
  assert.equal(writes.length, 0);
  await dialog.getByText('Biên bản họp lớp', { exact: true }).waitFor();
  await dialog.getByText('Bảng tổng hợp kết quả ĐRL', { exact: true }).waitFor();
  assert.match(await dialog.innerText(), /khóa.*thông tin họp.*điểm danh/);
  await page.screenshot({ path: output + '/generation-confirmation-1920.png' });
  await button(dialog, 'Quay lại').click();
  assert.equal(writes.length, 0);
  await button(page, 'Lập hồ sơ').click();
  await button(dialog, 'Xác nhận lập hồ sơ').click();
  await page.waitForFunction(() => document.querySelector('dialog button[disabled]'));
  await page.keyboard.press('Escape');
  assert.equal(await dialog.isVisible(), true);
  assert.equal(await button(dialog, 'Đang lập hồ sơ…').isDisabled(), true);
  finish();
  await page.locator('[data-rendered-file="3001"]').first().waitFor();
  assert.equal(writes.filter(row=>row.method==='POST').length,1);
  const documents=page.getByRole('group',{name:'Văn bản trong hồ sơ'});
  await documents.waitFor();
  assert.equal(await documents.getByRole('button').count(),2);
  await assertCleanViewport(page,'document-list',output+'/document-list-1920.png');
  await button(page,'Tải PDF đang xem').waitFor();
  assert.ok(fileReads.length > 0);
  assert.ok(fileReads.every(id => id === '3001'));
  await page.getByRole('tab', { name: 'Sinh viên', exact: true }).click();
  await page.getByRole('tab',{name:'Sinh viên',selected:true}).waitFor();
});

test('three server readiness groups lead to the missing field or unmarked attendance', async t => {
  const { page, writes } = await session(t, { incomplete: true });
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  for(const label of ['Cần chốt điểm lớp','Cần bổ sung Địa điểm','Còn 2 sinh viên chưa điểm danh.']) {
    await page.getByText(label).waitFor();
  }
  await assertCleanViewport(page, 'readiness', output + '/readiness-1920.png');
  await assertNoA11yViolations(page, 'readiness');
  await button(page, 'Bổ sung thông tin họp').click();
  await page.getByLabel('Địa điểm', { exact: true }).waitFor();
  await page.waitForFunction(() => document.activeElement?.id === 'drl-meeting-location');
  assert.equal(await page.getByLabel('Địa điểm', { exact: true }).evaluate(node => node === document.activeElement), true);
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await button(page, 'Kiểm tra điểm danh').click();
  assert.equal(await page.getByRole('combobox', { name: 'Điểm danh', exact: true }).inputValue(), 'UNMARKED');
  assert.equal(writes.length, 0);
});
test('leader enters meeting from class context and saves only changed meeting fields', async t => {
  const { page, writes } = await session(t);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByLabel('Địa điểm', { exact: true }).fill('Phòng mới');
  await button(page, 'Lưu thông tin họp').click();
  await page.getByText('Đã lưu thông tin họp.', { exact: true }).waitFor();
  assert.deepEqual(writes.map(write => [write.method, write.kind, write.body]), [['PATCH', 'hop', { location: 'Phòng mới' }]]);
});
test('attendance saves explicit changed IDs and preserves unmarked null without changing meeting data', async t => {
  const { page, writes } = await session(t);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await button(page,'Vắng có phép · Trần Minh Bình').click();
  await button(page, 'Lưu điểm danh').click();
  await page.getByText('Đã lưu điểm danh.', { exact: true }).waitFor();
  assert.deepEqual(writes.map(write => [write.method, write.kind, write.body]), [['PATCH', 'diem-danh', { items: [{ ballotId: '702', attendanceStatus: null }] }]]);
});
test('a validation failure keeps edited meeting content after rereading state', async t => {
  const { page, writes } = await session(t, { meetingError: true });
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  const input = page.getByLabel('Địa điểm', { exact: true });
  await input.fill('Địa điểm cần giữ lại');
  await button(page, 'Lưu thông tin họp').click();
  await page.getByText('Địa điểm cần điều chỉnh.', { exact: true }).last().waitFor();
  await button(page, 'Lưu thông tin họp').waitFor();
  assert.equal(await input.inputValue(), 'Địa điểm cần giữ lại');
  assert.equal(writes.length, 1);
});
test('a saved meeting followed by a read failure offers only reread and never writes again', async t => {
  const { page, writes, recover } = await session(t, { failReadAfterWrite: true });
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByLabel('Địa điểm', { exact: true }).fill('Đã lưu');
  await button(page, 'Lưu thông tin họp').click();
  await page.getByText('Đã lưu thông tin họp.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Lưu thông tin họp').isDisabled(), true);
  recover();
  await button(page, 'Thử đọc lại').click();
  await button(page, 'Thử đọc lại').waitFor({ state: 'hidden' });
  await page.getByLabel('Địa điểm', { exact: true }).waitFor();
  assert.equal(writes.length, 1);
  assert.equal(await page.getByLabel('Địa điểm', { exact: true }).inputValue(), 'Đã lưu');
});
test('meeting success stays visible when class context fails after PATCH', async t => {
  const { page, writes, recover } = await session(t, { section: 'meeting', failReadAfterWrite: true, failClassContext: true });
  const location = page.getByLabel('Địa điểm', { exact: true });
  await location.fill('Phòng mới');
  await button(page, 'Lưu thông tin họp').click();
  const retry = button(page, 'Thử đọc lại lớp');
  await retry.waitFor();
  assert.equal(await page.getByText('Đã lưu thông tin họp.', { exact: true }).isVisible(), true);
  recover();
  await retry.click();
  await retry.waitFor({ state: 'hidden' });
  await location.waitFor();
  assert.equal(await location.inputValue(), 'Phòng mới');
  assert.deepEqual(writes.map(row => row.method), ['PATCH']);
});
test('back and sidebar cancellation preserve both drafts and confirmed departure prompts only once', async t => {
  const { page, writes } = await session(t);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  const meetingUrl = page.url();
  const location = page.getByLabel('Địa điểm', { exact: true });
  const attendance=button(page,'Vắng không phép · Nguyễn Minh An');
  await location.fill('Phòng đang nhập');
  await attendance.click();
  const prompts = [];
  page.on('dialog', async dialog => { prompts.push(dialog.type()); await dialog.dismiss(); });
  await page.goBack();
  await page.waitForURL(meetingUrl);
  assert.deepEqual(prompts, ['confirm']);
  await page.getByRole('link', { name: 'DUT · Trang chủ', exact: true }).click();
  assert.deepEqual(prompts, ['confirm', 'confirm']);
  assert.equal(page.url(), meetingUrl);
  assert.equal(await location.inputValue(), 'Phòng đang nhập');
  assert.equal(await attendance.getAttribute('aria-pressed'), 'true');
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await page.getByText(/Còn thay đổi chưa lưu/).waitFor();
  await page.getByRole('tab', { name: 'Sinh viên', exact: true }).click();
  await button(page.getByRole('dialog', { name: 'Rời phần họp lớp?', exact: true }), 'Bỏ thay đổi và rời').click();
  await page.getByRole('tab', { name: 'Sinh viên', selected: true }).waitFor();
  assert.deepEqual(prompts, ['confirm', 'confirm']);
  assert.equal(writes.length, 0);
});
test('dirty meeting input blocks dossier generation until explicitly saved or discarded', async t => {
  const { page, writes } = await session(t);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByLabel('Nội dung họp', { exact: true }).fill('Chưa lưu');
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await page.getByText(/Còn thay đổi chưa lưu/).waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').isDisabled(), true);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  assert.equal(await page.getByLabel('Nội dung họp', { exact: true }).inputValue(), 'Chưa lưu');
  await button(page, 'Bỏ thay đổi thông tin họp').click();
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await button(page, 'Lập hồ sơ').waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').isEnabled(), true);
  assert.equal(writes.length, 0);
});
test('an uncertain dossier request is followed by GET and requires explicit action before a second POST', async t => {
  const { page, writes } = await session(t, { uncertainGeneration: true, failReadAfterWrite: true });
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await button(page, 'Lập hồ sơ').click();
  await button(page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true }), 'Xác nhận lập hồ sơ').click();
  await page.getByText('Chưa xác định được kết quả. Hãy đọc lại trước khi quyết định gửi tiếp.', { exact: true }).waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  assert.equal(writes.filter(write => write.method === 'POST').length, 1);
});
test('GVCN reads the same meeting with no write or generate command', async t => {
  const { page, writes } = await session(t, { readOnly: true });
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByRole('heading', { name: 'Thông tin cuộc họp', exact: true }).waitFor();
  await page.getByText('Phòng A', { exact: true }).waitFor();
  assert.equal(await page.locator('#drl-meeting-location').evaluate(node => node.tagName), 'DD');
  assert.equal(await page.locator('#drl-meeting-title').locator('..').locator('input, textarea, select').count(), 0);
  assert.equal(await page.getByRole('table', { name: 'Danh sách điểm danh', exact: true }).locator('select').count(), 0);
  assert.equal(await button(page, 'Lưu thông tin họp').count(), 0);
  assert.equal(await button(page, 'Lưu điểm danh').count(), 0);
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await page.getByText(/Đang chờ Lớp trưởng lập/).waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  assert.equal(writes.length, 0);
});
test('losing meeting write permission keeps unsaved values as text without write commands', async t => {
  const { page, writes, revokeWrite } = await session(t, { section: 'meeting' });
  await page.getByLabel('Địa điểm', { exact: true }).fill('Địa điểm đang sửa chưa lưu');
  await button(page,'Vắng không phép · Nguyễn Minh An').click();
  revokeWrite();
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await page.locator('#drl-meeting-location').filter({ hasText: 'Địa điểm đang sửa chưa lưu' }).waitFor();
  assert.equal(await page.locator('#drl-meeting-location').evaluate(node => node.tagName), 'DD');
  const attendanceRow = page.getByRole('table', { name: 'Danh sách điểm danh', exact: true }).getByRole('row').filter({ hasText: '00010001' });
  assert.match(await attendanceRow.innerText(), /Vắng không phép/);
  assert.match(await attendanceRow.innerText(), /Chưa lưu/);
  assert.equal(await attendanceRow.locator('select').count(), 0);
  assert.equal(await button(page, 'Lưu thông tin họp').count(), 0);
  assert.equal(await button(page, 'Lưu điểm danh').count(), 0);
  assert.equal(writes.length, 0);
});

test('meeting tab retry checks the pending dossier without a second POST', async t => {
  const { page, writes, reads, recover } = await session(t, { section: 'dossier', uncertainGeneration: true, committedBeforeTimeout: true, failReadAfterWrite: true });
  await button(page, 'Lập hồ sơ').click();
  await button(page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ' }), 'Xác nhận lập hồ sơ').click();
  await button(page, 'Thử đọc lại hồ sơ').waitFor();
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await button(page, 'Thử đọc lại thông tin họp').waitFor();
  const previous = reads.filter(row => row.kind === 'ho-so').length;
  recover();
  await button(page, 'Thử đọc lại').click();
  await page.getByText('Hồ sơ đã lập. Thông tin họp và điểm danh đã khóa.', { exact: true }).waitFor();
  await button(page, 'Thử đọc lại').waitFor({ state: 'hidden' });
  assert.equal(reads.filter(row => row.kind === 'ho-so').length, previous + 1);
  assert.equal(await page.getByText('Hồ sơ đã được lập. Đã đối chiếu bộ văn bản trên máy chủ.', { exact: true }).isVisible(), true);
  assert.equal(await button(page, 'Thử đọc lại').count(), 0);
  assert.deepEqual(writes.map(row => row.method), ['POST']);
});
test('a committed dossier with a lost response is recovered by GET without another POST', async t => {
  const { page, writes, fileReads } = await session(t, { section: 'dossier', uncertainGeneration: true, committedBeforeTimeout: true });
  await button(page, 'Lập hồ sơ').click();
  await button(page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true }), 'Xác nhận lập hồ sơ').click();
  await page.locator('[data-rendered-file="3001"]').first().waitFor();
  await page.getByText('Hồ sơ đã được lập. Đã đối chiếu bộ văn bản trên máy chủ.', { exact: true }).waitFor();
  assert.equal(writes.filter(row => row.method === 'POST').length, 1);
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  assert.ok(fileReads.length>0 && fileReads.every(id=>id==='3001'));
});

test('the assessment readiness link guards unsaved meeting edits and cancel preserves them', async t => {
  const { page, writes } = await session(t, { section: 'meeting' });
  await page.getByLabel('Địa điểm', { exact: true }).fill('Nội dung chưa lưu');
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  const viewScores = button(page, 'Xem điểm');
  await viewScores.waitFor();
  assert.equal(await page.getByText(/^✓ /).count(), 3);
  await viewScores.click();
  const guard = page.getByRole('dialog', { name: 'Rời phần họp lớp?', exact: true });
  await guard.waitFor();
  await button(guard, 'Tiếp tục chỉnh sửa').click();
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  assert.equal(await page.getByLabel('Địa điểm', { exact: true }).inputValue(), 'Nội dung chưa lưu');
  assert.equal(writes.length, 0);
});

test('GVCN · mở thẳng tài liệu đầu tiên, không tải trước tài liệu thứ hai', async t => {
  const { page, reads, writes, fileReads } = await session(t, { section: 'dossier', readOnly: true, created: true, signing:true });
  const documents = page.getByRole('group', { name: 'Văn bản trong hồ sơ' });
  await documents.waitFor();
  await page.locator('[data-rendered-file="3001"]').first().waitFor();
  assert.equal(await documents.getByRole('button').count(),2);
  assert.deepEqual(reads.map(read => read.kind), ['ho-so','signing']);
  assert.deepEqual([...new Set(fileReads)], ['3001']);
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByText('Phòng A', { exact: true }).waitFor();
  assert.equal(await page.locator('#drl-meeting-title').locator('..').locator('input, textarea, select').count(), 0);
  assert.equal(writes.length, 0);
});

test('direct meeting or dossier access before the class window never reads their protected data', async t => {
  const { page, reads, writes, fileReads } = await session(t, { section: 'meeting', beforeWindow: true });
  await page.getByText('Chưa đến khung lớp', { exact: true }).waitFor();
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await page.getByText('Chưa đến khung lớp', { exact: true }).waitFor();
  assert.deepEqual(reads, []);
  assert.deepEqual(writes, []);
  assert.deepEqual(fileReads, []);
});

test('M2 selects attendance across all pages before one explicit save', async t => {
  const { page, writes, attendance } = await session(t, { section: 'meeting', manyAttendance: true });
  const expected = attendance.map(row => [row.ballotId, 'UNEXCUSED_ABSENCE']);
  await fillAttendance(page, attendance, expected);
  assert.equal(writes.length, 0);
  await button(page, 'Lưu điểm danh').click();
  await page.getByText('Đã lưu điểm danh.', { exact: true }).waitFor();
  assert.equal(writes.length, 1);
  assert.deepEqual(writes[0].body.items.map(row => [row.ballotId, row.attendanceStatus]).sort(), expected.sort());
});

test('attendance uses server pagination, keeps edits across pages and distinguishes an empty filter', async t => {
  const { page, writes } = await session(t, { section: 'meeting', manyAttendance: true });
  const table = page.getByRole('table', { name: 'Danh sách điểm danh', exact: true });
  await table.waitFor();
  assert.equal(await table.locator('tbody tr').count(), 20);
  await button(page,'Vắng không phép · Nguyễn Minh An').click();
  await button(page, 'Trang sau').click();
  await page.waitForFunction(() => document.querySelector('table[aria-label="Danh sách điểm danh"] tbody')?.rows.length === 5);
  await button(page, 'Lưu điểm danh').click();
  await page.getByText('Đã lưu điểm danh.', { exact: true }).waitFor();
  assert.deepEqual(writes[0].body, { items: [{ ballotId: '701', attendanceStatus: 'UNEXCUSED_ABSENCE' }] });
  await page.getByLabel('Tìm sinh viên điểm danh', { exact: true }).fill('không tồn tại');
  await button(page, 'Tìm kiếm').click();
  await page.getByText('Không có sinh viên phù hợp', { exact: true }).waitFor();
  await button(page, 'Xóa lọc').click();
  await table.waitFor();
  assert.equal(await table.locator('tbody tr').count(), 20);
  assert.equal(writes.length, 1);
});

for (const viewport of VIEWPORTS) test('meeting and created dossier fit ' + viewport.width + 'x' + viewport.height + ' and use the shared PDF viewer', async t => {
  const { page, writes } = await session(t, { viewport });
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByLabel('Nội dung họp', { exact: true }).waitFor();
  await assertCleanViewport(page, 'meeting', output + '/meeting-' + viewport.width + '.png');
  await assertNoA11yViolations(page, 'meeting');
  await page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true }).click();
  await button(page, 'Lập hồ sơ').click();
  await button(page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true }), 'Xác nhận lập hồ sơ').click();
  await page.locator('[data-rendered-file="3001"]').first().waitFor();
  assert.equal(writes.filter(write => write.method === 'POST').length, 1);
  await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
  await button(page, 'Tải PDF đang xem').waitFor();
  if (viewport.width===960) {
    await button(page,'Phóng to PDF').click();
    await button(page,'Phóng to PDF').click();
    await page.getByText('150%',{exact:true}).waitFor();
  }
  await page.waitForFunction(() => [...document.querySelectorAll('canvas')].some(canvas => {
    const data = canvas.getContext('2d')?.getImageData(0, 0, canvas.width, canvas.height).data;
    if (!data || canvas.width < 100 || canvas.height < 100) return false;
    let dark = 0, white = 0;
    for (let offset = 0; offset < data.length; offset += 4) {
      if (data[offset + 3] !== 255) continue;
      if (data[offset] < 100 && data[offset + 1] < 100 && data[offset + 2] < 100) dark++;
      if (data[offset] > 240 && data[offset + 1] > 240 && data[offset + 2] > 240) white++;
    }
    return dark > 20 && white > 1000;
  }));
  assert.equal(await button(page, 'Tải PDF đang xem').isEnabled(), true);
  const pdfScroll = page.getByRole('region', { name: 'Nội dung PDF, có thể cuộn', exact: true });
  await button(page, 'Tải PDF đang xem').focus();
  await page.keyboard.press('Tab');
  assert.equal(await pdfScroll.evaluate(element => element === document.activeElement), true);
  if (await pdfScroll.evaluate(element => element.scrollHeight > element.clientHeight + 5)) {
    await page.keyboard.press('PageDown');
    await page.waitForFunction(() => {
      const region = document.querySelector('[role="region"][aria-label="Nội dung PDF, có thể cuộn"]');
      return region && region.scrollTop > 0;
    });
  }
  await assertCleanViewport(page, 'dossier', output + '/dossier-' + viewport.width + '.png');
  await assertNoA11yViolations(page, 'dossier');
  const download = page.waitForEvent('download');
  await button(page, 'Tải PDF đang xem').click();
  assert.equal((await download).suggestedFilename(), 'BIEN_BAN.pdf');
});

for (const [index, viewport] of VIEWPORTS.entries()) {
  test('DRL-112 · mở vị trí ký lớp từ hồ sơ, thẻ cũ phải đọc lại ' + viewport.width, async t => {
    const readOnly = index === 1;
    const { page, writes, reads } = await session(t, { viewport, created: true, signing: true, readOnly, section: 'dossier' });
    if (!readOnly) {
      await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
    }
    await page.locator('[data-rendered-file="3001"][data-rendered-page="2"]').waitFor();
    const sidebar = page.getByRole('complementary', { name: 'Thông tin ký số' });
    await sidebar.getByText(readOnly ? 'Giáo viên chủ nhiệm' : 'Lớp trưởng', { exact: true }).waitFor();
    await assertPinnedReader(page);
    await assertCleanViewport(page, 'class-signing-' + viewport.width, output + '/class-signing-' + viewport.width + '.png');
    await assertNoA11yViolations(page, 'class-signing-' + viewport.width);
    await button(page, 'Ký biên bản').click();
    const dialog = page.getByRole('dialog', { name: 'Xác nhận ký văn bản' });
    assert.equal(await dialog.evaluate(node => node.matches('dialog:modal')), true);
    assert.equal(await dialog.getByText('signer@example.test', { exact: true }).count(), 1);
    assert.equal(await dialog.getByRole('checkbox').count(), 0);
    await page.keyboard.press('Escape');
    await dialog.waitFor({ state: 'detached' });
    assert.equal(writes.length, 0);
    assert.equal(await page.getByText('signer@example.test', { exact: true }).count(), 0);
    await button(page, 'Ký biên bản').click();
    await button(dialog, 'Xác nhận ký').click();
    await page.getByRole('alert').getByText(/Văn bản đã thay đổi/).waitFor();
    await button(page, 'Ký biên bản').waitFor();
    assert.equal(await button(page, 'Đối chiếu lệnh đã gửi').count(), 0);
    assert.equal(writes.length, 1);
    assert.equal(writes[0]['if-match'], '"class-pdf"');
    assert.equal(reads.filter(read => read.kind === 'signing').length, 2);
  });
}

test('DRL-119 · thiếu email ký vẫn đọc được PDF và biết cách xử lý khi nút ký bị khóa', async t => {
  const { page, writes } = await session(t, { created: true, signing: true, section: 'dossier', missingEmail: true });
  await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
  await page.locator('[data-rendered-file="3001"][data-rendered-page="2"]').waitFor();
  const sidebar = page.getByRole('complementary', { name: 'Thông tin ký số' });
  assert.equal(await button(sidebar, 'Ký biên bản').isDisabled(), true);
  assert.equal(await sidebar.getByText(/email ký số.*liên hệ quản trị CTSV/i).isVisible(), true);
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(writes.length, 0);
});

for (const options of [{ historical: true }, { noAction: true }, { noAction: true, pendingSave: true }]) {
  test('DRL-119 · chỉ đọc khi không có quyền ' + JSON.stringify(options), async t => {
    const { page, writes } = await session(t, { created: true, signing: true, section: 'dossier', ...options });
    await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
    await page.locator('[data-rendered-file="3001"][data-rendered-page="2"]').waitFor();
    assert.equal(await button(page, 'Ký mô phỏng').count(), 0);
    assert.equal(await button(page, 'Ký biên bản').count(), 0);
    assert.equal(await button(page, 'Thử lưu lại').count(), 0);
    assert.equal(await page.getByText(/email ký số.*liên hệ quản trị CTSV/i).count(), 0);
    assert.equal(await page.getByText('signer@example.test', { exact: true }).count(), 0);
    assert.equal(writes.length, 0);
  });
}

test('DRL-119 · thử lưu không ký lại, không hỏi lý do, chặn gửi lặp và giữ kết quả sau lỗi GET', async t => {
  const saving = Promise.withResolvers();
  const { page, writes } = await session(t, { created: true, signing: true, section: 'dossier', pendingSave: true,
    holdWrite: saving.promise, failReadAfterWrite: true });
  await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
  await page.locator('[data-rendered-file="3001"][data-rendered-page="2"]').waitFor();
  const retry = button(page, 'Thử lưu lại');
  assert.equal(await page.getByText(/email ký số.*liên hệ quản trị CTSV/i).count(), 0);
  assert.equal(await retry.count(), 1);
  assert.equal(await button(page, 'Ký biên bản').count(), 0);
  const request = page.waitForRequest(r => r.url().endsWith('/luot-ky/99/thu-luu-lai'));
  await retry.click();
  await request;
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(await button(page, 'Đang lưu…').isEnabled(), false);
  saving.resolve();
  await page.getByRole('alert').waitFor();
  await page.getByText(/Đã lưu bản ký/).waitFor();
  await button(page, 'Đọc lại văn bản').click();
  await page.getByRole('alert').waitFor();
  assert.equal(writes.length, 1);
  assert.equal(writes[0].kind, 'retrySave');
  assert.equal(writes[0].headers['if-match'], '"save-pdf"');
  assert.match(writes[0].headers['idempotency-key'], /^[a-f0-9-]{36}$/);
  assert.deepEqual(writes[0].body, {});
});

test('DRL-119 · sau 202 chỉ thử lưu lần nữa khi người ký bấm và dùng khóa mới', async t => {
  const { page, writes } = await session(t, { created: true, signing: true, section: 'dossier', pendingSave: true, stillPending: true });
  await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
  await button(page, 'Thử lưu lại').click();
  await page.getByText(/Lượt ký đang chờ lưu bản ký/).waitFor();
  await button(page, 'Thử lưu lại').waitFor();
  assert.equal(writes.length, 1);
  await button(page, 'Thử lưu lại').click();
  await page.getByText('Tên trên chứng thư').waitFor();
  assert.equal(writes.length, 2);
  assert.notEqual(writes[0].headers['idempotency-key'], writes[1].headers['idempotency-key']);
  assert.equal(await button(page, 'Thử lưu lại').count(), 0);
});

test('DRL-112 · GVCN kiêm Khoa không ký vị trí Khoa ở vùng Lớp', async t => {
  const { page,writes } = await session(t, { created: true, signing: true, readOnly: true, faculty: true, section: 'dossier' });
  await page.getByRole('button',{name:/^Bảng tổng hợp/}).click();
  await page.locator('[data-rendered-file="3002"]').first().waitFor();
  assert.equal(await page.getByRole('button',{name:/^Ký|^Thử lưu lại/}).count(),0);
  await page.getByRole('button',{name:/^Biên bản/}).click();
  await page.locator('[data-rendered-file="3001"]').first().waitFor();
  await page.getByRole('button',{name:/^Bảng tổng hợp/}).click();
  await page.locator('[data-rendered-file="3002"]').first().waitFor();
  assert.equal(await page.getByRole('button',{name:/^Ký|^Thử lưu lại/}).count(),0);
  await button(page,'Xem tại Đơn vị →').waitFor();
  assert.equal(writes.length,0);
});

test('DRL-112 · trở lại tab lớp sau mất phản hồi vẫn đối chiếu đúng lệnh', async t => {
  const { page, writes } = await session(t, { created: true, signing: true, unknown: true, section: 'dossier' });
  await page.getByRole('group',{name:'Văn bản trong hồ sơ'}).waitFor();
  await button(page, 'Ký biên bản').click();
  await button(page.getByRole('dialog'), 'Xác nhận ký').click();
  await page.getByText(/Chưa xác định được kết quả ký/).waitFor();
  const reread = page.waitForResponse(response => response.url().endsWith('/van-ban/1001'));
  await page.evaluate(() => window.dispatchEvent(new Event('focus')));
  await reread;
  await button(page, 'Đối chiếu lệnh đã gửi').click();
  await button(page.getByRole('dialog'), 'Xác nhận ký').click();
  await page.getByText(/Văn bản đã thay đổi/).waitFor();
  assert.equal(writes.length, 2);
  assert.equal(writes[1]['idempotency-key'], writes[0]['idempotency-key']);
  assert.equal(writes[1]['if-match'], writes[0]['if-match']);
});

for(const readOnly of [true,false]) for(const summary of [false,true]) test((readOnly?'GVCN':'LT')+' · ký độc lập hai tài liệu, bảng tổng hợp trước = '+summary,async t=>{
  const {page,writes}=await session(t,{readOnly,created:true,signing:true,complete:true,section:'dossier'});
  if(summary) await page.getByRole('button',{name:/^Bảng tổng hợp/}).click();
  for(const [index,first] of [summary,!summary].entries()){
    await button(page,first?'Ký bảng tổng hợp':'Ký biên bản').click();
    const modal=page.getByRole('dialog');
    await modal.getByText(readOnly?/Giáo viên chủ nhiệm/:/Lớp trưởng/).waitFor();
    await button(modal,'Xác nhận ký').click();
    await page.getByText('Bạn đã ký '+(index+1)+'/2 văn bản',{exact:true}).waitFor();
    assert.equal(writes.length,index+1);
    assert.equal(writes[index].documentId, first?'1002':'1001');
    if(index===0) await page.getByRole('button',{name:/Tiếp tục với/}).click();
  }
  await page.getByText(readOnly?/Đang chờ Lớp trưởng hoàn thành/:/Đang chờ GVCN ký/).waitFor();
  assert.notEqual(writes[0].headers['idempotency-key'],writes[1].headers['idempotency-key']);
  assert.equal(await page.getByText(/Đã chuyển đến Khoa/).count(),0);
});

test('GVCN · quay lại từ bảng điểm giữ tài liệu và bộ lọc điểm danh',async t=>{
  const {page}=await session(t,{created:true,signing:true,readOnly:true,section:'meeting'});
  const status=page.getByRole('combobox',{name:'Tình trạng tham dự'});
  await status.selectOption('PRESENT');
  await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
  await page.getByRole('button',{name:/^Bảng tổng hợp/}).click();
  await page.locator('[data-rendered-file="3002"]').first().waitFor();
  await button(page,'Xem bảng điểm →').click();
  await page.getByRole('link',{name:'Xem phiếu'}).first().waitFor();
  await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
  await page.locator('[data-rendered-file="3002"]').first().waitFor();
  for (const viewport of VIEWPORTS){
    await page.setViewportSize(viewport);
    await assertPinnedReader(page);
    await assertCleanViewport(page,'GVCN hồ sơ',output+'/gv-reader-'+viewport.width+'.png');
    await assertNoA11yViolations(page,'gv-reader-'+viewport.width);
  }
  await page.getByRole('tab',{name:'Họp lớp'}).click();
  assert.equal(await status.inputValue(),'PRESENT');
  assert.equal(await page.getByRole('rowheader').count(),1);
});

test('GVCN · không đọc tệp khi hồ sơ thiếu quyền xem',async t=>{
  const {page,writes,fileReads,reads}=await session(t,{created:true,signing:true,readOnly:true,section:'dossier',hideFiles:true});
  await page.getByText('Bạn chưa được phép xem tài liệu của lớp.').waitFor();
  assert.deepEqual(reads.map(r=>r.kind),['ho-so']);
  assert.deepEqual(fileReads,[]);
  assert.deepEqual(writes,[]);
});
test('GVCN · hồ sơ lưu trữ không có khung ký vẫn đọc PDF',async t=>{
  const {page,writes,fileReads,reads}=await session(t,{created:true,readOnly:true,section:'dossier'});
  await page.locator('[data-rendered-file="3001"]').first().waitFor();
  await page.getByRole('button',{name:/^Bảng tổng hợp/}).click();
  await page.locator('[data-rendered-file="3002"]').first().waitFor();
  assert.deepEqual(reads.map(r=>r.kind),['ho-so']);
  assert.deepEqual([...new Set(fileReads)],['3001','3002']);
  assert.equal(await page.getByRole('button',{name:/^Ký/}).count(),0);
  assert.deepEqual(writes,[]);
});

test('LT · đánh dấu có mặt toàn lớp giữ ngoại lệ, lọc ẩn thao tác và chỉ ghi khi lưu',async t=>{
  const {page,writes,attendance}=await session(t,{section:'meeting',manyAttendance:true,unmarked:true});
  const mark=page.getByRole('button',{name:/Đánh dấu có mặt/});
  await page.getByLabel('Tìm sinh viên điểm danh',{exact:true}).fill('00010002');
  assert.equal(await mark.count(),0);
  await page.getByLabel('Tìm sinh viên điểm danh',{exact:true}).fill('');
  await button(page,'Vắng có phép · Trần Minh Bình').click();
  await mark.click();
  await page.getByText(/24 thay đổi điểm danh/).waitFor();
  assert.equal(writes.length,0);
  await button(page,'Lưu điểm danh').click();
  await page.getByText('Đã lưu điểm danh.',{exact:true}).waitFor();
  assert.equal(writes.length,1);
  assert.equal(writes[0].body.items.length,24);
  assert.equal(attendance[1].attendanceStatus,'EXCUSED_ABSENCE');
  assert.equal(attendance.filter(r=>r.attendanceStatus==='PRESENT').length,24);
});

test('LT · chữ ký cuối cùng làm mới mốc bàn giao khi GVCN đã ký trước',async t=>{
  const {page,writes}=await session(t,{created:true,signing:true,complete:true,advisorFirst:true,section:'dossier'});
  for (const label of ['Ký biên bản','Ký bảng tổng hợp']) {
    await button(page,label).click();
    await button(page.getByRole('dialog'),'Xác nhận ký').click();
    if (label==='Ký biên bản') await page.getByRole('button',{name:/Tiếp tục với/}).click();
  }
  await page.getByText('Đã chuyển đến Khoa',{exact:true}).waitFor();
  assert.equal(await page.getByText(/Đang chờ GVCN ký/).count(),0);
  assert.equal(writes.length,2);
});
