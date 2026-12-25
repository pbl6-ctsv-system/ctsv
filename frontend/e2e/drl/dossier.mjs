import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import { openDrlSession, startDrlBrowser, button, VIEWPORTS, assertCleanViewport, assertNoA11yViolations, collection, problem } from './drl-browser.mjs';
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
    await tr.getByRole('combobox').selectOption(statuses.get(row.ballotId));
  }
}
const output = '../target/drl-ui-q1-q10/dossier';
let harness;
function pdfBytes(label, twoPages = false) {
  const objects = ['<< /Type /Catalog /Pages 2 0 R >>', '<< /Type /Pages /Kids [3 0 R] /Count 1 >>', '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>', '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>'];
  const stream = 'BT /F1 18 Tf 40 500 Td (' + label + ') Tj ET';
  objects.push('<< /Length ' + Buffer.byteLength(stream) + ' >>\nstream\n' + stream + '\nendstream');
  if (twoPages) {
    objects[1] = '<< /Type /Pages /Kids [3 0 R 6 0 R] /Count 2 >>';
    objects.push(objects[2]);
  }
  let text = '%PDF-1.4\n';
  const offsets = [];
  for (const [index, object] of objects.entries()) { offsets.push(Buffer.byteLength(text)); text += (index + 1) + ' 0 obj\n' + object + '\nendobj\n'; }
  const xref = Buffer.byteLength(text);
  text += 'xref\n0 ' + (objects.length + 1) + '\n0000000000 65535 f \n' + offsets.map(offset => String(offset).padStart(10, '0') + ' 00000 n \n').join('') + 'trailer\n<< /Size ' + (objects.length + 1) + ' /Root 1 0 R >>\nstartxref\n' + xref + '\n%%EOF\n';
  return Buffer.from(text);
}
before(async () => { harness = await startDrlBrowser(output); });
after(async () => { await harness?.close(); });
async function session(t, options = {}) {
  const fixture = classFixture({ readOnly: options.readOnly, context: { classLockedAt: options.incomplete ? null : '2026-12-20T00:00:00Z', lockOverviewAvailable: false, ...(options.beforeWindow ? { scoreVisible: false } : {}) } });
  const profile = { username: 'lt.demo', accountId: '301', displayName: 'Người dùng thử', functions: [] };
  const writes = [];
  let readOnly = !!options.readOnly;
  let failRead = false;
  let created = !!options.created;
  const fileReads = [];
  const reads = [];
  let savePending = !!options.pendingSave;
  let saved = false;
  const meeting = { startedAt: '2026-12-20T01:00:00Z', endedAt: '2026-12-20T02:00:00Z', location: 'Phòng A', content: 'Đối chiếu kết quả.', recommendations: null };
  const attendance = fixture.rows.map((row, index) => ({ ballotId: row.ballotId, studentId: row.studentId, studentCode: row.studentCode, studentName: row.studentName, attendanceStatus: index ? 'EXCUSED_ABSENCE' : 'PRESENT', allowedActions: options.readOnly ? [] : ['update'] }));
  if (options.manyAttendance) attendance.push(...Array.from({ length: 23 }, (_, index) => ({ ...attendance[0], ballotId: String(800 + index), studentId: String(900 + index), studentCode: String(20000 + index), studentName: 'Sinh viên có họ tên dài để kiểm tra bố cục điểm danh số ' + (index + 1) })));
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
      const readonly = options.historical || options.noAction || (options.faculty && !summary) || saved;
      if (saved && options.failReadAfterWrite) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      return route.fulfill({ headers: { ETag: savePending ? '"save-pdf"' : '"class-pdf"' }, json: {
        ...signingDocument, classRoundId: '801', provider: options.historical ? 'STUB' : 'REAL',
        signingEmail: readonly || savePending || options.missingEmail ? null : 'signer@example.test',
        activeAttempt: savePending ? { attemptId: '99', slotId: '401', phase: 'SAVE', state: 'PENDING_SAVE' } : null,
        signingSlots: [{ ...assigned, signerRole: summary && options.faculty ? 'khoa' : assigned.signerRole,
          state: saved ? 'SIGNED' : savePending ? 'PENDING_SAVE' : 'PREPARED',
          allowedActions: readonly ? [] : savePending ? ['retrySave'] : ['sign'], assignedName: 'Người được giao',
          signedBy: saved ? 'Tên trên chứng thư' : null, signedAt: saved ? '2026-12-25T00:00:00Z' : null }],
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
      if (kind === 'hop') return route.fulfill({ json: { classRoundId: '801', classLockedAt: fixture.context.classLockedAt, dossierCreatedAt: created ? '2026-12-21T00:00:00Z' : null, serverTime: new Date().toISOString(), meeting, participants: { classLeaderName: 'Nguyễn Minh An', advisorName: 'Trần Ngọc Bảo' }, attendanceSummary: { studentCount: 2, presentCount: 1, excusedAbsentCount: 1, unexcusedAbsentCount: 0, unmarkedCount: 0 }, allowedActions: actions() } });
      if (kind === 'diem-danh') {
        const status = url.searchParams.get('status');
        const keyword = url.searchParams.get('keyword')?.toLowerCase() ?? '';
        const filtered = attendance.filter(row => (status === 'ALL' || (status === 'UNMARKED' ? row.attendanceStatus === null : row.attendanceStatus === status)) && (!keyword || (row.studentCode + ' ' + row.studentName).toLowerCase().includes(keyword)));
        return route.fulfill({ json: collection(url, filtered, actions(), { scope: 'LOP' }) });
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
  await page.getByRole('heading', { name: 'Tổng quan lớp–đợt', exact: true }).waitFor();
  return { page, writes, reads, meeting, attendance, fileReads, recover() { failRead = false; }, revokeWrite() { readOnly = true; } };
}

test('generation requires explicit confirmation and replaces the document table only when a PDF is opened', async t => {
  let finish;
  const held = new Promise(resolve => { finish = resolve; });
  const { page, writes, fileReads } = await session(t, { holdWrite: held });
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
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
  await page.getByText(/Đã lập hồ sơ lúc/).waitFor();
  assert.equal(writes.filter(row => row.method === 'POST').length, 1);
  assert.deepEqual(fileReads, []);
  const documents = page.getByRole('table', { name: 'Văn bản hồ sơ lớp', exact: true });
  assert.deepEqual(await documents.locator('thead th').allTextContents(), ['Tên văn bản', 'Số trang', 'Xem']);
  await assertCleanViewport(page, 'document-list', output + '/document-list-1920.png');
  await button(page, 'Xem Biên bản họp lớp').click();
  await button(page, 'Tải PDF đang xem').waitFor();
  assert.equal(await documents.count(), 0);
  assert.equal(await page.getByRole('tab', { name: 'Chấm điểm', exact: true }).count(), 1);
  await button(page, 'Về danh sách văn bản').click();
  await documents.waitFor();
  assert.equal(await page.locator('canvas').count(), 0);
  assert.ok(fileReads.length > 0);
  assert.ok(fileReads.every(id => id === '3001'));
  await page.getByRole('tab', { name: 'Chấm điểm', exact: true }).click();
  await page.getByRole('region', { name: 'Ngữ cảnh lớp–đợt', exact: true }).getByText('Đã lập', { exact: true }).waitFor();
});

test('three server readiness groups lead to the missing field or unmarked attendance', async t => {
  const { page, writes } = await session(t, { incomplete: true });
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  const table = page.getByRole('table', { name: 'Điều kiện lập hồ sơ', exact: true });
  await table.waitFor();
  for (const group of ['Chốt điểm lớp', 'Thông tin họp', 'Điểm danh']) {
    const row = table.locator('tbody tr').filter({ hasText: group });
    assert.match(await row.innerText(), /Còn thiếu/);
  }
  await assertCleanViewport(page, 'readiness', output + '/readiness-1920.png');
  await assertNoA11yViolations(page, 'readiness');
  await button(page, 'Bổ sung thông tin họp').click();
  await page.getByLabel('Địa điểm', { exact: true }).waitFor();
  await page.waitForFunction(() => document.activeElement?.id === 'drl-meeting-location');
  assert.equal(await page.getByLabel('Địa điểm', { exact: true }).evaluate(node => node === document.activeElement), true);
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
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
  await page.getByRole('combobox', { name: 'Điểm danh Trần Minh Bình', exact: true }).selectOption('');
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
  await page.waitForLoadState('networkidle');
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
  await page.getByLabel('Địa điểm', { exact: true }).waitFor();
  await page.waitForLoadState('networkidle');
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
  await location.waitFor();
  await page.waitForLoadState('networkidle');
  assert.equal(await location.inputValue(), 'Phòng mới');
  assert.deepEqual(writes.map(row => row.method), ['PATCH']);
});
test('back and sidebar cancellation preserve both drafts and confirmed departure prompts only once', async t => {
  const { page, writes } = await session(t);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  const meetingUrl = page.url();
  const location = page.getByLabel('Địa điểm', { exact: true });
  const attendance = page.getByRole('combobox', { name: 'Điểm danh Nguyễn Minh An', exact: true });
  await location.fill('Phòng đang nhập');
  await attendance.selectOption('UNEXCUSED_ABSENCE');
  const prompts = [];
  page.on('dialog', async dialog => { prompts.push(dialog.type()); await dialog.dismiss(); });
  await page.goBack();
  await page.waitForURL(meetingUrl);
  assert.deepEqual(prompts, ['confirm']);
  await page.getByRole('link', { name: 'DUT · Trang chủ', exact: true }).click();
  assert.deepEqual(prompts, ['confirm', 'confirm']);
  assert.equal(page.url(), meetingUrl);
  assert.equal(await location.inputValue(), 'Phòng đang nhập');
  assert.equal(await attendance.inputValue(), 'UNEXCUSED_ABSENCE');
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  await page.getByText(/Còn thay đổi chưa lưu/).waitFor();
  await page.getByRole('tab', { name: 'Chấm điểm', exact: true }).click();
  await button(page.getByRole('dialog', { name: 'Rời phần họp lớp?', exact: true }), 'Bỏ thay đổi và rời').click();
  await page.getByRole('tab', { name: 'Chấm điểm', selected: true }).waitFor();
  assert.deepEqual(prompts, ['confirm', 'confirm']);
  assert.equal(writes.length, 0);
});
test('dirty meeting input blocks dossier generation until explicitly saved or discarded', async t => {
  const { page, writes } = await session(t);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByLabel('Nội dung họp', { exact: true }).fill('Chưa lưu');
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  await page.getByText(/Còn thay đổi chưa lưu/).waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').isDisabled(), true);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  assert.equal(await page.getByLabel('Nội dung họp', { exact: true }).inputValue(), 'Chưa lưu');
  await button(page, 'Bỏ thay đổi thông tin họp').click();
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  await button(page, 'Lập hồ sơ').waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').isEnabled(), true);
  assert.equal(writes.length, 0);
});
test('an uncertain dossier request is followed by GET and requires explicit action before a second POST', async t => {
  const { page, writes } = await session(t, { uncertainGeneration: true, failReadAfterWrite: true });
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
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
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  await page.getByText(/Lập biên bản và bảng tổng hợp/).waitFor();
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  assert.equal(writes.length, 0);
});
test('losing meeting write permission keeps unsaved values as text without write commands', async t => {
  const { page, writes, revokeWrite } = await session(t, { section: 'meeting' });
  await page.getByLabel('Địa điểm', { exact: true }).fill('Địa điểm đang sửa chưa lưu');
  await page.getByRole('combobox', { name: 'Điểm danh Nguyễn Minh An', exact: true }).selectOption('UNEXCUSED_ABSENCE');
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
  await page.waitForLoadState('networkidle');
  assert.equal(reads.filter(row => row.kind === 'ho-so').length, previous + 1);
  assert.equal(await page.getByText('Hồ sơ đã được lập. Đã đối chiếu bộ văn bản trên máy chủ.', { exact: true }).isVisible(), true);
  assert.equal(await button(page, 'Thử đọc lại').count(), 0);
  assert.deepEqual(writes.map(row => row.method), ['POST']);
});
test('a committed dossier with a lost response is recovered by GET without another POST', async t => {
  const { page, writes, fileReads } = await session(t, { section: 'dossier', uncertainGeneration: true, committedBeforeTimeout: true });
  await button(page, 'Lập hồ sơ').click();
  await button(page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true }), 'Xác nhận lập hồ sơ').click();
  await page.getByText(/Đã lập hồ sơ lúc/).waitFor();
  await page.getByText('Hồ sơ đã được lập. Đã đối chiếu bộ văn bản trên máy chủ.', { exact: true }).waitFor();
  assert.equal(writes.filter(row => row.method === 'POST').length, 1);
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  assert.deepEqual(fileReads, []);
});

test('the assessment readiness link guards unsaved meeting edits and cancel preserves them', async t => {
  const { page, writes } = await session(t, { section: 'meeting' });
  await page.getByLabel('Địa điểm', { exact: true }).fill('Nội dung chưa lưu');
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  const readiness = page.getByRole('table', { name: 'Điều kiện lập hồ sơ', exact: true });
  await readiness.waitFor();
  assert.equal(await readiness.getByText('Đã đủ', { exact: true }).count(), 3);
  await button(page, 'Kiểm tra chấm điểm').click();
  const guard = page.getByRole('dialog', { name: 'Rời phần họp lớp?', exact: true });
  await guard.waitFor();
  await button(guard, 'Tiếp tục chỉnh sửa').click();
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  assert.equal(await page.getByLabel('Địa điểm', { exact: true }).inputValue(), 'Nội dung chưa lưu');
  assert.equal(writes.length, 0);
});

test('direct dossier access for an advisor is lazy and keeps the two document rows readable', async t => {
  const { page, reads, writes, fileReads } = await session(t, { section: 'dossier', readOnly: true, created: true });
  const documents = page.getByRole('table', { name: 'Văn bản hồ sơ lớp', exact: true });
  await documents.waitFor();
  assert.equal(await documents.locator('tbody tr').count(), 2);
  assert.deepEqual(reads.map(read => read.kind), ['ho-so']);
  assert.deepEqual(fileReads, []);
  assert.equal(await button(page, 'Lập hồ sơ').count(), 0);
  await page.getByRole('tab', { name: 'Họp lớp', exact: true }).click();
  await page.getByText('Phòng A', { exact: true }).waitFor();
  assert.equal(await page.locator('#drl-meeting-title').locator('..').locator('input, textarea, select').count(), 0);
  assert.equal(writes.length, 0);
});

test('direct meeting or dossier access before the class window never reads their protected data', async t => {
  const { page, reads, writes, fileReads } = await session(t, { section: 'meeting', beforeWindow: true });
  await page.getByText('Chưa đến khung lớp', { exact: true }).waitFor();
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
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
  await page.getByRole('combobox', { name: 'Điểm danh Nguyễn Minh An', exact: true }).selectOption('UNEXCUSED_ABSENCE');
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
  await page.getByRole('tab', { name: 'Hồ sơ', exact: true }).click();
  await button(page, 'Lập hồ sơ').click();
  await button(page.getByRole('dialog', { name: 'Xác nhận lập hồ sơ', exact: true }), 'Xác nhận lập hồ sơ').click();
  await page.getByText(/Đã lập hồ sơ lúc/).waitFor();
  assert.equal(writes.filter(write => write.method === 'POST').length, 1);
  await button(page, 'Xem Biên bản họp lớp').click();
  await button(page, 'Tải PDF đang xem').waitFor();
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
    if (readOnly) {
      await button(page, 'Xem Biên bản họp lớp').click();
      await button(page, 'Mở ký').click();
    } else {
      await button(page, 'Mở ký Biên bản họp lớp').click();
    }
    await page.locator('[data-rendered-file="3001"][data-rendered-page="2"]').waitFor();
    const sidebar = page.getByRole('complementary', { name: 'Thông tin ký số' });
    await sidebar.getByText(readOnly ? 'Giáo viên chủ nhiệm' : 'Lớp trưởng', { exact: true }).waitFor();
    await assertCleanViewport(page, 'class-signing-' + viewport.width, output + '/class-signing-' + viewport.width + '.png');
    await assertNoA11yViolations(page, 'class-signing-' + viewport.width);
    await button(page, 'Ký').click();
    const dialog = page.getByRole('dialog', { name: 'Xác nhận ký văn bản' });
    assert.equal(await dialog.evaluate(node => node.matches('dialog:modal')), true);
    assert.equal(await dialog.getByText('signer@example.test', { exact: true }).count(), 1);
    assert.equal(await dialog.getByRole('checkbox').count(), 0);
    await page.keyboard.press('Escape');
    await dialog.waitFor({ state: 'detached' });
    assert.equal(writes.length, 0);
    assert.equal(await page.getByText('signer@example.test', { exact: true }).count(), 0);
    await button(page, 'Ký').click();
    await button(dialog, 'Xác nhận ký').click();
    await page.getByRole('alert').getByText(/Văn bản đã thay đổi/).waitFor();
    await button(page, 'Ký').waitFor();
    assert.equal(await button(page, 'Đối chiếu lệnh đã gửi').count(), 0);
    assert.equal(writes.length, 1);
    assert.equal(writes[0]['if-match'], '"class-pdf"');
    assert.equal(reads.filter(read => read.kind === 'signing').length, 2);
  });
}

test('DRL-119 · thiếu email ký vẫn đọc được PDF và biết cách xử lý khi nút ký bị khóa', async t => {
  const { page, writes } = await session(t, { created: true, signing: true, section: 'dossier', missingEmail: true });
  await button(page, 'Mở ký Biên bản họp lớp').click();
  await page.locator('[data-rendered-file="3001"][data-rendered-page="2"]').waitFor();
  const sidebar = page.getByRole('complementary', { name: 'Thông tin ký số' });
  assert.equal(await button(sidebar, 'Ký').isDisabled(), true);
  assert.equal(await sidebar.getByText(/email ký số.*liên hệ quản trị CTSV/i).isVisible(), true);
  assert.equal(await page.getByRole('dialog').count(), 0);
  assert.equal(writes.length, 0);
});

for (const options of [{ historical: true }, { noAction: true }, { noAction: true, pendingSave: true }]) {
  test('DRL-119 · chỉ đọc khi không có quyền ' + JSON.stringify(options), async t => {
    const { page, writes } = await session(t, { created: true, signing: true, section: 'dossier', ...options });
    await button(page, 'Mở ký Biên bản họp lớp').click();
    await page.locator('[data-rendered-file="3001"]').waitFor();
    assert.equal(await button(page, 'Ký mô phỏng').count(), 0);
    assert.equal(await button(page, 'Ký').count(), 0);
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
  await button(page, 'Mở ký Biên bản họp lớp').click();
  await page.locator('[data-rendered-file="3001"]').waitFor();
  const retry = button(page, 'Thử lưu lại');
  assert.equal(await page.getByText(/email ký số.*liên hệ quản trị CTSV/i).count(), 0);
  assert.equal(await retry.count(), 1);
  assert.equal(await button(page, 'Ký').count(), 0);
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
  await button(page, 'Mở ký Biên bản họp lớp').click();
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

test('DRL-112 · GVCN kiêm Khoa mở từ Lớp phải xem biên bản trước khi ký bảng tổng hợp', async t => {
  const { page } = await session(t, { created: true, signing: true, readOnly: true, faculty: true, section: 'dossier' });
  await button(page, 'Mở ký Bảng tổng hợp kết quả ĐRL').click();
  await page.locator('[data-rendered-file="3002"]').waitFor();
  await button(page, 'Ký').waitFor();
  assert.equal(await button(page, 'Ký').isEnabled(), false);
  await button(page, 'Xem biên bản').click();
  await page.locator('[data-rendered-file="3001"]').waitFor();
  await button(page, 'Xem bảng tổng hợp').click();
  await button(page, 'Ký').click();
  await page.getByRole('dialog').getByText(/Đại diện Khoa/).waitFor();
});

test('DRL-112 · trở lại tab lớp sau mất phản hồi vẫn đối chiếu đúng lệnh', async t => {
  const { page, writes } = await session(t, { created: true, signing: true, unknown: true, section: 'dossier' });
  await button(page, 'Mở ký Biên bản họp lớp').click();
  await button(page, 'Ký').click();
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
