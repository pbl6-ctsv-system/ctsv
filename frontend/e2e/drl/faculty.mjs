// From ctsv/frontend: node --test e2e/drl/faculty.mjs
// Real Chrome and Vite. HTTP API responses are synthetic, with the recovery contract exercised in-browser.
import assert from 'node:assert/strict';
import { after, before, test } from 'node:test';
import {
  VIEWPORTS, assertCleanViewport, assertNoA11yViolations, button,
  openDrlSession, problem, startDrlBrowser,
} from './drl-browser.mjs';
import { createHash } from 'node:crypto';

const output = '../target/drl-112-ui/faculty';
let harness;

function pdfBytes(label) {
  const objects = [
    '<< /Type /Catalog /Pages 2 0 R >>',
    '<< /Type /Pages /Kids [3 0 R] /Count 1 >>',
    '<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>',
    '<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>',
  ];
  const stream = 'BT /F1 18 Tf 40 500 Td (' + label + ') Tj ET';
  objects.push('<< /Length ' + Buffer.byteLength(stream) + ' >>\nstream\n' + stream + '\nendstream');
  let text = '%PDF-1.4\n';
  const offsets = [];
  for (const [index, object] of objects.entries()) {
    offsets.push(Buffer.byteLength(text));
    text += (index + 1) + ' 0 obj\n' + object + '\nendobj\n';
  }
  const xref = Buffer.byteLength(text);
  text += 'xref\n0 6\n0000000000 65535 f \n'
    + offsets.map(offset => String(offset).padStart(10, '0') + ' 00000 n \n').join('')
    + 'trailer\n<< /Size 6 /Root 1 0 R >>\nstartxref\n' + xref + '\n%%EOF\n';
  return Buffer.from(text);
}

function scenario() {
  const bytes = pdfBytes('DRL FACULTY SUMMARY');
  const sha = createHash('sha256').update(bytes).digest('hex');
  const state = { bytes, sha, postCount: 0, signed: false, lost: false };
  const row = {
    roundId: '2510', roundCode: 'DRL-2510-01', classRoundId: '190',
    classCode: '24CTT1', className: 'Công nghệ thông tin 1',
    submittedToFacultyAt: '2026-12-23T06:00:00Z', facultySignedAt: null,
    minutesDocumentId: '701', summaryDocumentId: '702', allowedActions: [],
  };
  const signing = () => ({
    classRoundId: row.classRoundId, documentId: row.summaryDocumentId, documentVersionId: '902',
    documentType: 'BANG_TONG_HOP', title: 'Bảng tổng hợp kết quả ĐRL', layoutVersion: 'drl-dossier-2',
    provider: 'STUB',
    file: { fileId: state.signed ? '802' : '801', fileName: 'bang-tong-hop.pdf',
      contentType: 'application/pdf', size: String(bytes.length), sha256: sha, pageCount: 1,
      allowedActions: ['viewAttachment', 'downloadPdf'] },
    signingSlots: [{ slotId: '911', signerRole: 'khoa', page: 1, x: 10, y: 10, width: 150, height: 40,
      state: state.signed ? 'SIGNED' : 'PREPARED',
      allowedActions: state.signed ? [] : ['sign'], assignedName: 'Đại diện Khoa', signedBy: state.signed ? 'Đại diện Khoa' : null,
      signedAt: state.signed ? '2026-12-23T06:02:00Z' : null }],
    allowedActions: ['viewAttachment', 'downloadPdf'], activeAttempt: null,
  });
  const minutes = () => ({ ...signing(), documentId: '701', documentType: 'BIEN_BAN', title: 'Biên bản họp lớp', file: { ...signing().file, fileId: '800', fileName: 'bien-ban.pdf' }, signingSlots: [] });
  state.handleApi = async (route, url) => {
    const method = route.request().method();
    if (url.pathname === '/api/ctsv/drl/don-vi/lop-dot' && method === 'GET') {
      return route.fulfill({ json: { items: [row], allowedActions: [], page: { number: 0, size: 20, totalElements: 1, totalPages: 1 }, meta: {} } });
    }
    if (url.pathname === '/api/ctsv/drl/van-ban/701' && method === 'GET') {
      return route.fulfill({ headers: { ETag: '"minutes-tag"' }, json: minutes() });
    }
    if (url.pathname === '/api/ctsv/drl/van-ban/702' && method === 'GET') {
      return route.fulfill({ headers: { ETag: state.signed ? '"signed-tag"' : '"original-tag"' }, json: signing() });
    }
    if (['800', state.signed ? '802' : '801'].includes(url.pathname.split('/')[4]) && url.pathname.endsWith('/noi-dung') && method === 'GET') {
      return route.fulfill({ contentType: 'application/pdf', headers: { 'Content-Disposition': 'inline', 'Cache-Control': 'no-store, private' }, body: bytes });
    }
    if (url.pathname === '/api/ctsv/drl/van-ban/702/vi-tri/911/ky' && method === 'POST') {
      state.postCount += 1;
      if (state.postCount === 1) {
        state.signed = true;
        state.lost = true;
        return problem(route, 503, 'RESULT_UNKNOWN', 'Không xác định được kết quả.');
      }
      return route.fulfill({ status: 200, headers: { 'Idempotency-Replayed': 'true' }, json: { attemptId: '991', documentId: '702', slotId: '911', state: 'SIGNED' } });
    }
    return false;
  };
  return { state, row };
}

before(async () => { harness = await startDrlBrowser(output); });
after(async () => { await harness?.close(); });

for (const viewport of VIEWPORTS) {
  test(`DRL-112 · danh sách Khoa không tràn ở ${viewport.width}×${viewport.height}`, async t => {
    const { state } = scenario();
    const { page } = await openDrlSession(t, {
      ...harness, output, viewport, login: true, permissions: ['drl.unit.read'], handleApi: state.handleApi,
      contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }], navPermissions: ['drl.unit.read'] } } },
    });
    await page.goto(harness.origin + '/don-vi/drl?page=0&size=20');
    await page.getByRole('heading', { name: 'Hồ sơ lớp đã gửi Khoa', exact: true }).waitFor();
    await page.getByRole('button', { name: 'Xem hồ sơ', exact: true }).waitFor();
    await assertCleanViewport(page, 'faculty-list-' + viewport.width, output + '/faculty-list-' + viewport.width + '.png');
    await assertNoA11yViolations(page, 'faculty-list-' + viewport.width);
  });
}

test('DRL-112 · POST mất phản hồi được phục hồi bằng GET, không gửi lặp mù', async t => {
  const { state } = scenario();
  const { page } = await openDrlSession(t, {
    ...harness, output, viewport: { width: 1920, height: 1080 }, login: true,
    permissions: ['drl.unit.read'], contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }], navPermissions: ['drl.unit.read'] } } }, handleApi: state.handleApi,
  });
  await page.goto(harness.origin + '/don-vi/drl?page=0&size=20');
  await page.getByRole('button', { name: 'Xem hồ sơ', exact: true }).click();
  await page.getByRole('heading', { name: 'Ký mô phỏng', exact: true }).waitFor();
  await page.getByRole('button', { name: 'Xem biên bản', exact: true }).click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await page.getByRole('button', { name: 'Xem bảng tổng hợp', exact: true }).click();
  await page.locator('[data-rendered-file="801"]').waitFor();
  await page.getByRole('button', { name: 'Ký mô phỏng', exact: true }).waitFor();
  await page.getByRole('button', { name: 'Ký mô phỏng', exact: true }).click();
  await page.getByRole('dialog', { name: 'Xác nhận ký văn bản', exact: true }).getByRole('button', { name: 'Xác nhận ký', exact: true }).click();
  await page.getByRole('alert').getByText(/Chưa xác định được kết quả/).waitFor();
  assert.equal(state.postCount, 1);
  await page.getByRole('alert').getByRole('button', { name: 'Đọc lại văn bản', exact: true }).click();
  await page.getByText('SIGNED', { exact: true }).waitFor();
  assert.equal(state.postCount, 1);
  await assertCleanViewport(page, 'faculty-recovery', output + '/faculty-recovery.png');
  await assertNoA11yViolations(page, 'faculty-recovery');
});
