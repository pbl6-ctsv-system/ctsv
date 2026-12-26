// From ctsv/frontend: node --test e2e/drl/faculty.mjs
// Real Chrome and Vite. HTTP API responses are synthetic, with the recovery contract exercised in-browser.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  VIEWPORTS, assertCleanViewport, assertPinnedReader, assertNoA11yViolations, button,
  openDrlSession, problem, drlSuite,
} from './drl-browser.mjs';
import { pdfBytes } from './pdf-fixture.mjs';
import { createHash } from 'node:crypto';

const output = '../target/drl-112-ui/faculty';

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
    classRoundId: state.many ? '290' : row.classRoundId, documentId: row.summaryDocumentId, documentVersionId: '902',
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
    if (url.pathname === '/api/ctsv/drl/don-vi/dot') {
      const items = state.revoked ? [] : [{roundId:'2510',roundCode:row.roundCode,title:'Đánh giá học kỳ I',
        semesterCode:'2510',semesterName:'Học kỳ I',semesterId:'31',roundStatus:state.archive?'PUBLISHED':'OPEN',
        facultyRoundId:'4',facultyName:'Khoa thử nghiệm',studentCount:2,classCount:1,pendingCount:state.archive?0:1}];
      if (state.multiple) items.push({...items[0],roundId:"2410",facultyRoundId:"5",title:"Đợt cũ",semesterCode:"2410",roundStatus:"PUBLISHED",pendingCount:0});
      return route.fulfill({json:{items,allowedActions:[],page:{totalElements:items.length},meta:{moduleCode:'DRL',scope:'DON_VI'}}});
    }
    if (url.pathname === '/api/ctsv/drl/don-vi/tien-do' && method === 'GET') {
      const size=Number(url.searchParams.get('size')), number=Number(url.searchParams.get('page'));
      if (state.multiple) state.archive=url.searchParams.get("roundId")==="2410";
      const total=state.many?101:1;
      const rows=Array.from({length:total},(_,i)=>({
        ...row,classRoundId:String(190+i),className:i?'Lớp '+i:row.className,
        roundStatus:state.archive?'PUBLISHED':'OPEN',studentCount:2,selfConfirmedCount:1,classScoredCount:1,
        signedCount:state.archive?5:4,...(state.multiple && state.archive ? {roundId:'2410',facultyRoundId:'5'} : {facultyRoundId:'4'}),facultyName:'Khoa thử nghiệm',locked:true,
        submittedAt:row.submittedToFacultyAt,facultySignedAt:state.archive?row.submittedToFacultyAt:null,
        confirmedAt:state.archive?row.submittedToFacultyAt:null,advisorConfirmedAt:row.submittedToFacultyAt,advisorConfirmed:true
      }));
      return route.fulfill({ json: { items:rows.slice(number*size,(number+1)*size),allowedActions:[],
        page:{number,size,totalElements:total,totalPages:Math.ceil(total/size)},meta:{studentCount:2*total,selfConfirmedCount:total,
          classScoredCount:total,signedCount:4*total,submittedClassCount:total,facultySignedClassCount:state.archive?total:0,
          confirmedClassCount:state.archive?total:0,lockedClassCount:total,moduleCode:'DRL',scope:'DON_VI'} } });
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

const harness = drlSuite(output);

for (const viewport of VIEWPORTS) {
  test(`DRL-112 · danh sách Khoa không tràn ở ${viewport.width}×${viewport.height}`, async t => {
    const { state } = scenario();
    const { page } = await openDrlSession(t, {
      ...harness, output, viewport, login: true, permissions: ['drl.unit.read'], handleApi: state.handleApi,
      contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }], navPermissions: ['drl.unit.read'] } } },
    });
    await page.goto(harness.origin + '/don-vi/drl?page=0&size=20');
    await button(page,'Công nghệ thông tin 1').waitFor();
    assert.equal(await button(page,'24CTT1').count(),0);
    await assertCleanViewport(page,'faculty-progress-'+viewport.width,output+'/faculty-progress-'+viewport.width+'.png');
    await assertNoA11yViolations(page,'faculty-progress-'+viewport.width);
    await button(page,'Xem hồ sơ lớp').click();
    await page.getByRole('button', { name: 'Kiểm tra và ký', exact: true }).waitFor();
    const table=page.getByRole('table',{name:'Hồ sơ lớp'});
    assert.ok(await table.evaluate(el=>el.tHead.getBoundingClientRect().bottom <= el.tBodies[0].getBoundingClientRect().top+1));
    await assertCleanViewport(page, 'faculty-list-' + viewport.width, output + '/faculty-list-' + viewport.width + '.png');
    await assertNoA11yViolations(page, 'faculty-list-' + viewport.width);
    await button(page,'Kiểm tra và ký').click();
    await page.locator('[data-rendered-file="800"]').waitFor();
    await assertPinnedReader(page);
    await assertCleanViewport(page,'faculty-reader-'+viewport.width,output+'/faculty-reader-'+viewport.width+'.png');
    await assertNoA11yViolations(page,'faculty-reader-'+viewport.width);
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
    const invalid = page.getByRole('alert');
    await invalid.or(page.locator('[data-rendered-file="800"]')).first().waitFor();
    assert.equal(await invalid.count(), 1);
    assert.equal(await page.locator('[data-rendered-file="800"]').count(), 0);
    await page.getByRole('button',{name:/^Bảng tổng hợp/}).click();
    await button(page, 'Ký bảng tổng hợp').waitFor();
    assert.equal(await button(page, 'Ký bảng tổng hợp').isEnabled(), false);
    assert.equal(state.postCount, 0);
  });
}

test('DRL-112 · biên bản đổi thẻ khi chuyển về bảng tổng hợp thì Khoa phải mở lại', async t => {
  const { state } = scenario();
  const page = await facultyPage(t, state);
  await page.goto(harness.origin + '/don-vi/drl');
  await button(page,'Xem hồ sơ lớp').click();
  await button(page, 'Kiểm tra và ký').click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  state.minutesTag = '"updated-minutes"';
  await button(page, 'Xem bảng tổng hợp').click();
  const sign = button(page, 'Ký bảng tổng hợp');
  await sign.waitFor();
  assert.equal(await sign.isEnabled(), false);
  await page.getByRole('button',{name:/^Biên bản/}).click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await button(page, 'Xem bảng tổng hợp').click();
  await sign.click();
  await button(page.getByRole('dialog'), 'Xác nhận ký').waitFor();
  assert.equal(state.postCount, 0);
});

test('DRL-112 · trở về đúng trang và số dòng sau khi xem hồ sơ Khoa', async t => {
  const { state } = scenario();
  const page = await facultyPage(t, state);
  state.many=true;
  await page.goto(harness.origin + '/don-vi/drl?tab=ho-so&page=2&size=50');
  await page.getByRole('rowheader',{name:/Lớp 100/}).waitFor();
  await button(page, 'Kiểm tra và ký').click();
  await button(page, 'Danh sách hồ sơ').click();
  await button(page, 'Kiểm tra và ký').waitFor();
  await page.getByRole('rowheader',{name:/Lớp 100/}).waitFor();
  assert.equal(await button(page,'Kiểm tra và ký').count(),1);
});

test('DRL-112 · POST mất phản hồi được phục hồi bằng GET, không gửi lặp mù', async t => {
  const { state } = scenario();
  const { page } = await openDrlSession(t, {
    ...harness, output, viewport: { width: 1920, height: 1080 }, login: true,
    permissions: ['drl.unit.read'], contextualAreas: { DRL: { DON_VI: { mode: 'ACTIVE', roleAccess: [{ roleCode: 'KHOA', mode: 'ACTIVE' }], navPermissions: ['drl.unit.read'] } } }, handleApi: state.handleApi,
  });
  await page.goto(harness.origin + '/don-vi/drl?page=0&size=20');
  await button(page,'Xem hồ sơ lớp').click();
  await button(page,'Kiểm tra và ký').click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await page.getByRole('button', { name: 'Xem bảng tổng hợp', exact: true }).click();
  await page.locator('[data-rendered-file="801"]').waitFor();
  await page.getByRole('button', { name: 'Ký bảng tổng hợp', exact: true }).waitFor();
  await page.getByRole('button', { name: 'Ký bảng tổng hợp', exact: true }).click();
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
  await button(page,'Công nghệ thông tin 1').click();
  await button(page,'Xem bảng điểm lớp').click();
  await page.getByText('SV01 · Demo').waitFor();
  await page.getByRole('button', { name: 'Xem phiếu', exact: true }).click();
  await page.getByText('Chưa có đợt đánh giá').waitFor();
  await page.getByText('SV01 · Demo').waitFor({ state: 'detached' });
  await page.getByRole('button', { name: 'Kiểm tra và ký', exact: true }).waitFor({ state: 'detached' });
});

async function readyForSignature(t, state, viewport) {
  const page = await facultyPage(t, state, viewport);
  await page.goto(harness.origin + '/don-vi/drl');
  await button(page,'Xem hồ sơ lớp').click();
  await button(page, 'Kiểm tra và ký').click();
  await page.locator('[data-rendered-file="800"]').waitFor();
  await button(page, 'Xem bảng tổng hợp').click();
  await page.locator('[data-rendered-file="801"]').waitFor();
  await button(page, 'Ký bảng tổng hợp').click();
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
      await page.getByRole('button',{name:/^Biên bản/}).click();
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

test('Khoa · đã công bố chỉ xem hồ sơ và kết quả',async t=>{
  const {state}=scenario();
  state.archive=true;
  state.signed=true;
  const page=await facultyPage(t,state);
  await page.goto(harness.origin+'/don-vi/drl');
  await button(page,'Xem bảng điểm').waitFor();
  await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
  await button(page,'Xem hồ sơ').click();
  await page.locator('[data-rendered-file="802"]').waitFor();
  assert.equal(await button(page,'Ký bảng tổng hợp').count(),0);
  assert.equal(state.postCount,0);
});

test('Khoa · đổi đợt từ tiến độ sang lịch sử', async t => {
  const {state} = scenario();
  state.multiple = true;
  const page = await facultyPage(t,state);
  await page.goto(harness.origin + '/don-vi/drl');
  await page.getByRole('button',{name:'Công nghệ thông tin 1'}).waitFor();
  await button(page,'Đổi đợt').click();
  await page.getByRole('dialog').getByRole('button',{name:/Đợt cũ/}).click();
  await button(page,'Xem bảng điểm').waitFor();
  assert.equal(new URL(page.url()).searchParams.get('roundId'),'2410');
  assert.equal(await button(page,'Kiểm tra và ký').count(),0);
});
