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
  const state = { bytes, sha, postCount: 0, signed: false, lost: false, posts: [] };
  const row = {
    roundId: '2510', roundCode: 'DRL-2510-01', classRoundId: '190',
    classCode: '24CTT1', className: 'Công nghệ thông tin 1',
    submittedToFacultyAt: '2026-12-23T06:00:00Z', facultySignedAt: null,
    minutesDocumentId: '701', summaryDocumentId: '702', allowedActions: [],
  };
  const signing = () => ({
    classRoundId: row.classRoundId, documentId: row.summaryDocumentId, documentVersionId: '902',
    documentType: 'BANG_TONG_HOP', title: 'Bảng tổng hợp kết quả ĐRL', layoutVersion: 'drl-dossier-2',
    provider: 'REAL', signingEmail: state.signed || state.pending ? null : 'faculty@example.test',
    file: { fileId: state.signed ? '802' : '801', fileName: 'bang-tong-hop.pdf',
      contentType: 'application/pdf', size: String(bytes.length), sha256: sha, pageCount: 1,
      allowedActions: ['viewAttachment', 'downloadPdf'] },
    signingSlots: [{ slotId: '911', signerRole: 'khoa', page: 1, x: 10, y: 10, width: 150, height: 40,
      state: state.signed ? 'SIGNED' : state.pending ?? 'PREPARED',
      allowedActions: state.signed || state.pending ? [] : ['sign'], assignedName: 'Đại diện Khoa', signedBy: state.signed ? 'Đại diện Khoa' : null,
      signedAt: state.signed ? '2026-12-23T06:02:00Z' : null }],
    allowedActions: ['viewAttachment', 'downloadPdf'],
    activeAttempt: state.pending ? { attemptId: '991', slotId: '911', phase: state.pending === 'PENDING_SAVE' ? 'SAVE' : 'SIGN', state: state.pending } : null,
  });
  const minutes = () => ({ ...signing(), signingEmail: null, documentId: '701', documentType: 'BIEN_BAN', title: 'Biên bản họp lớp', file: { ...signing().file, fileId: '800', fileName: 'bien-ban.pdf' }, signingSlots: [], activeAttempt: null });
  state.handleApi = async (route, url) => {
    const method = route.request().method();
    if (url.pathname === '/api/ctsv/drl/don-vi/tien-do' && method === 'GET') {
      const totals = { studentCount: 2, selfConfirmedCount: 1, classScoredCount: 1, signedCount: 4, confirmedClassCount: 0 };
      return route.fulfill({ json: { items: state.revoked ? [] : [{
        ...totals, classRoundId: row.classRoundId, roundId: row.roundId, roundCode: row.roundCode,
        facultyRoundId: '4', facultyName: 'Khoa thử nghiệm', classCode: row.classCode, className: row.className,
        locked: true, submittedAt: row.submittedToFacultyAt, facultySignedAt: null, confirmedAt: null, advisorConfirmedAt: row.submittedToFacultyAt, advisorConfirmed: true, allowedActions: [],
      }], allowedActions: [], page: { number: 0, size: 50, totalElements: state.revoked ? 0 : 1,
        totalPages: state.revoked ? 0 : 1 }, meta: { ...totals, moduleCode: 'DRL', scope: 'DON_VI' } } });
    }
    if (url.pathname === '/api/ctsv/drl/don-vi/lop-dot/190/phieu') {
      return route.fulfill({ json: { items: [{
        ballotId: '99', classRoundId: '190', studentId: '12', roundId: '2510', studentName: 'Demo', studentCode: 'SV01',
        classCode: '23A', selfTotal: null, classTotal: '80.0', lockedClassScoreSource: 'LT_CHAM', lockedClassTotal: '80.0', officeTotal: null, finalScore: '80.0', finalRating: 'Tốt',
        classRating: 'Tốt', published: false, allowedActions: [],
      }], page: { number: 0, size: 50, totalElements: 1, totalPages: 1 },
      allowedActions: [], meta: { moduleCode: 'DRL', scope: 'DON_VI' } } });
    }
    if (url.pathname === '/api/ctsv/drl/don-vi/lop-dot/190/phieu/99') {
      state.revoked = true;
      return route.fulfill({ status: 404, json: { errorCode: 'NOT_FOUND' } });
    }
    if (url.pathname === '/api/ctsv/drl/don-vi/lop-dot' && method === 'GET') {
      if (state.revoked) return route.fulfill({ status: 404, json: { errorCode: 'NOT_FOUND' } });
      const number = Number(url.searchParams.get('page')), size = Number(url.searchParams.get('size'));
      return route.fulfill({ json: { items: [row], allowedActions: [], page: { number, size, totalElements: number * size + 1, totalPages: number + 1 }, meta: {} } });
    }
    if (url.pathname === '/api/ctsv/drl/van-ban/701' && method === 'GET') {
      return route.fulfill({ headers: { ETag: state.minutesTag ?? '"minutes-tag"' }, json: { ...minutes(), ...state.minutes } });
    }
    if (url.pathname === '/api/ctsv/drl/van-ban/702' && method === 'GET') {
      return route.fulfill({ headers: { ETag: state.signed ? '"signed-tag"' : state.lost ? '"refreshed-tag"' : '"original-tag"' }, json: signing() });
    }
    if (['800', state.signed ? '802' : '801'].includes(url.pathname.split('/')[4]) && url.pathname.endsWith('/noi-dung') && method === 'GET') {
      return route.fulfill({ contentType: 'application/pdf', headers: { 'Content-Disposition': 'inline', 'Cache-Control': 'no-store, private' }, body: bytes });
    }
    if (url.pathname === '/api/ctsv/drl/van-ban/702/vi-tri/911/ky' && method === 'POST') {
      state.postCount += 1;
      state.posts.push(route.request().headers());
      if (state.onPost) return state.onPost(route);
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

async function facultyPage(t, state, viewport = VIEWPORTS[0]) {
  const { page } = await openDrlSession(t, {
    ...harness, output, viewport, login: true, permissions: ['drl.unit.read'], handleApi: state.handleApi,
    contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }], navPermissions: ['drl.unit.read'] } } },
  });
  return page;
}

for (const [reason, minutes] of [['khác lớp', { classRoundId: '191' }], ['sai loại', { documentType: 'BANG_TONG_HOP' }]]) {
  test('DRL-112 · từ chối biên bản ' + reason + ' trước khi tải PDF', async t => {
    const { state } = scenario();
    state.minutes = minutes;
    const page = await facultyPage(t, state);
    await page.goto(harness.origin + '/don-vi/drl?classRoundId=190&minutesDocumentId=701&summaryDocumentId=702');
    await button(page, 'Xem biên bản').click();
    const invalid = page.getByRole('alert');
    await invalid.or(page.locator('[data-rendered-file="800"]')).first().waitFor();
    assert.equal(await invalid.count(), 1);
    assert.equal(await page.locator('[data-rendered-file="800"]').count(), 0);
    await button(page, 'Xem bảng tổng hợp').click();
    await button(page, 'Ký').waitFor();
    assert.equal(await button(page, 'Ký').isEnabled(), false);
    assert.equal(state.postCount, 0);
  });
}

test('DRL-112 · biên bản đổi thẻ khi chuyển về bảng tổng hợp thì Khoa phải mở lại', async t => {
  const { state } = scenario();
  const page = await facultyPage(t, state);
  await page.goto(harness.origin + '/don-vi/drl');
  await button(page, 'Xem hồ sơ').click();
  await button(page, 'Xem biên bản').click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  state.minutesTag = '"updated-minutes"';
  await button(page, 'Xem bảng tổng hợp').click();
  const sign = button(page, 'Ký');
  await sign.waitFor();
  assert.equal(await sign.isEnabled(), false);
  await button(page, 'Xem biên bản').click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await button(page, 'Xem bảng tổng hợp').click();
  await sign.click();
  await button(page.getByRole('dialog'), 'Xác nhận ký').waitFor();
  assert.equal(state.postCount, 0);
});

test('DRL-112 · trở về đúng trang và số dòng sau khi xem hồ sơ Khoa', async t => {
  const { state } = scenario();
  const page = await facultyPage(t, state);
  await page.goto(harness.origin + '/don-vi/drl?page=2&size=50');
  await button(page, 'Xem hồ sơ').click();
  await button(page, 'Về danh sách văn bản').click();
  await button(page, 'Xem hồ sơ').waitFor();
  assert.equal(new URL(page.url()).search, '?page=2&size=50');
});

test('DRL-112 · POST mất phản hồi được phục hồi bằng GET, không gửi lặp mù', async t => {
  const { state } = scenario();
  const { page } = await openDrlSession(t, {
    ...harness, output, viewport: { width: 1920, height: 1080 }, login: true,
    permissions: ['drl.unit.read'], contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }], navPermissions: ['drl.unit.read'] } } }, handleApi: state.handleApi,
  });
  await page.goto(harness.origin + '/don-vi/drl?page=0&size=20');
  await page.getByRole('button', { name: 'Xem hồ sơ', exact: true }).click();
  await page.getByRole('heading', { name: 'Bảng tổng hợp kết quả ĐRL', exact: true }).waitFor();
  await page.getByRole('button', { name: 'Xem biên bản', exact: true }).click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await page.getByRole('button', { name: 'Xem bảng tổng hợp', exact: true }).click();
  await page.locator('[data-rendered-file="801"]').waitFor();
  await page.getByRole('button', { name: 'Ký', exact: true }).waitFor();
  await page.getByRole('button', { name: 'Ký', exact: true }).click();
  await page.getByRole('dialog', { name: 'Xác nhận ký văn bản', exact: true }).getByRole('button', { name: 'Xác nhận ký', exact: true }).click();
  await page.getByRole('alert').getByText(/Chưa xác định được kết quả/).waitFor();
  assert.equal(state.postCount, 1);
  await page.getByRole('alert').getByRole('button', { name: 'Đọc lại văn bản', exact: true }).click();
  await page.getByRole('complementary', { name: 'Thông tin ký số' }).getByText('Đã ký', { exact: true }).waitFor();
  await page.getByText(/13:02/).waitFor();
  assert.equal(await button(page, 'Đối chiếu lệnh đã gửi').count(), 0);
  assert.equal(await page.getByText(/Chưa xác định được kết quả/).count(), 0);
  assert.equal(state.postCount, 1);
  await assertCleanViewport(page, 'faculty-recovery', output + '/faculty-recovery.png');
  await assertNoA11yViolations(page, 'faculty-recovery');
});

test('DRL-117 · đổi đại diện Khoa khi đang mở phiếu phải ẩn dữ liệu cũ', async t => {
  const { state } = scenario();
  const { page } = await openDrlSession(t, {
    ...harness, output, viewport: VIEWPORTS[0], login: true, permissions: ['drl.unit.read'], handleApi: state.handleApi,
    contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }],
      navPermissions: ['drl.unit.read'] } } },
  });
  await page.goto(harness.origin + '/don-vi/drl');
  await page.getByRole('button', { name: 'Xem điểm', exact: true }).click();
  await page.getByText('SV01 · Demo').waitFor();
  await page.getByRole('button', { name: 'Xem phiếu', exact: true }).click();
  await page.getByText('Chưa có lớp trong phạm vi này.').waitFor();
  await page.getByText('SV01 · Demo').waitFor({ state: 'detached' });
  await page.getByRole('button', { name: 'Xem hồ sơ', exact: true }).waitFor({ state: 'detached' });
});

async function readyForSignature(t, state, viewport) {
  const page = await facultyPage(t, state, viewport);
  await page.goto(harness.origin + '/don-vi/drl');
  await button(page, 'Xem hồ sơ').click();
  await button(page, 'Xem biên bản').click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await button(page, 'Xem bảng tổng hợp').click();
  await page.locator('[data-rendered-file="801"]').waitFor();
  await button(page, 'Ký').click();
  await button(page.getByRole('dialog'), 'Xác nhận ký').click();
  return page;
}

test('DRL-112 · đối chiếu gặp 409 đang xử lý vẫn giữ lệnh gốc và buộc đọc lại', async t => {
  const { state } = scenario();
  state.onPost = route => {
    state.lost = true;
    if (state.postCount === 1) return problem(route, 503, 'RESULT_UNKNOWN');
    if (state.postCount === 2) return problem(route, 409, 'IDEMPOTENCY_IN_PROGRESS');
    state.signed = true;
    return route.fulfill({ status: 200, headers: { 'Idempotency-Replayed': 'true' },
      json: { attemptId: '991', documentId: '702', slotId: '911', state: 'SIGNED' } });
  };
  const page = await readyForSignature(t, state, VIEWPORTS[0]);
  const replay = button(page, 'Đối chiếu lệnh đã gửi');
  for (const sent of [1, 2]) {
    await button(page, 'Đọc lại văn bản').waitFor();
    assert.equal(state.postCount, sent);
    assert.equal(await replay.count(), 1);
    assert.equal(await replay.isEnabled(), false);
    await button(page, 'Đọc lại văn bản').click();
    await replay.click();
    await button(page.getByRole('dialog'), 'Xác nhận ký').click();
  }
  await page.getByRole('complementary', { name: 'Thông tin ký số' }).getByText('Đã ký', { exact: true }).waitFor();
  assert.equal(state.postCount, 3);
  assert.ok(state.posts[0]['idempotency-key']);
  for (const headers of state.posts) {
    assert.equal(headers['idempotency-key'], state.posts[0]['idempotency-key']);
    assert.equal(headers['if-match'], '"original-tag"');
  }
});

for (const [index, viewport] of VIEWPORTS.entries()) {
  test('DRL-112 · GET trước khi đối chiếu, giữ khóa và thẻ gốc ' + viewport.width, async t => {
    const { state } = scenario();
    const pending = index === 1 ? 'PENDING_RECONCILIATION' : 'PENDING_SAVE';
    state.onPost = route => {
      if (state.postCount === 1) {
        state.lost = true;
        state.pending = index === 2 ? 'IN_PROGRESS' : pending;
        return problem(route, 503, 'RESULT_UNKNOWN');
      }
      state.pending = pending;
      return route.fulfill({ status: 202, headers: { 'Idempotency-Replayed': 'true' },
        json: { attemptId: '991', documentId: '702', slotId: '911', state: pending } });
    };
    const page = await readyForSignature(t, state, viewport);
    const reload = button(page, 'Đọc lại văn bản');
    const replay = button(page, 'Đối chiếu lệnh đã gửi');
    await reload.waitFor();
    assert.equal(await replay.isEnabled(), false);
    await reload.click();
    if (index === 2) {
      await page.getByRole('complementary', { name: 'Thông tin ký số' }).getByText('Đang xử lý', { exact: true }).waitFor();
      assert.equal(await replay.isEnabled(), false);
      state.pending = null;
      await reload.click();
    }
    if (index === 0) {
      await page.getByRole('complementary', { name: 'Thông tin ký số' }).getByText('Chờ lưu bản ký', { exact: true }).waitFor();
      await button(page, 'Xem biên bản').click();
      await page.locator('[data-rendered-file="800"]').waitFor();
      assert.equal(await replay.count(), 0);
      await button(page, 'Xem bảng tổng hợp').click();
      await page.locator('[data-rendered-file="801"]').waitFor();
    }
    await replay.click();
    assert.equal(state.postCount, 1);
    await button(page.getByRole('dialog'), 'Xác nhận ký').click();
    await page.getByText(pending === 'PENDING_SAVE' ? /Lượt ký đang chờ lưu bản ký/ : /Lượt ký đang chờ đối soát/).waitFor();
    await page.getByRole('complementary', { name: 'Thông tin ký số' }).getByText(pending === 'PENDING_SAVE' ? 'Chờ lưu bản ký' : 'Chờ đối soát', { exact: true }).waitFor();
    assert.equal(state.postCount, 2);
    assert.ok(state.posts[0]['idempotency-key']);
    assert.equal(state.posts[0]['idempotency-key'], state.posts[1]['idempotency-key']);
    assert.equal(state.posts[1]['if-match'], '"original-tag"');
    await assertCleanViewport(page, 'faculty-signing-' + viewport.width, output + '/faculty-signing-' + viewport.width + '.png');
    await assertNoA11yViolations(page, 'faculty-signing-' + viewport.width);
  });
}
