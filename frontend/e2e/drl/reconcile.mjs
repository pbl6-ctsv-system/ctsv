// Real Chrome and ephemeral Vite. Synthetic HTTP responses, no provider or database.
import assert from 'node:assert/strict';
import { test } from 'node:test';
import {
  VIEWPORTS, checkViewports, assertCleanViewport, assertNoA11yViolations, button, openDrlSession, problem, drlSuite,
} from './drl-browser.mjs';

const output = '../target/drl-113-ui/reconcile';
const base = '/api/ctsv/drl/quan-ly/doi-soat';
const harness = drlSuite(output);

const context = { roundId:'3',roundName:'Học kỳ I',roundCode:'RL3',classCode:'102',className:'21TCLC_Nhat2',facultyCode:'IT',facultyName:'K. Công nghệ Thông tin',documentType:'BIEN_BAN',signingRole:'gvcn' };
const row = (id, phase = 'SAVE') => ({
  context, attemptId: String(id), phase, state: phase === 'SAVE' ? 'PENDING_SAVE' : 'PENDING_RECONCILIATION',
  startedAt: '2026-12-23T08:10:00Z', updatedAt: '2026-12-23T08:11:00Z', anomaly: false, allowedActions: [],
});

async function openQueue(t, viewport, rows) {
  const state = { rows, posts: [], reads: [], version: 1 };
  const handleApi = async (route, url) => {
    if (!(url.pathname === base || url.pathname.startsWith(base + '/'))) return false;
    const [id, action] = url.pathname.slice(base.length + 1).split('/');
    if (route.request().method() === 'POST') {
      const headers = route.request().headers();
      state.posts.push({ id, action, body: route.request().postDataJSON(), tag: headers['if-match'], key: headers['idempotency-key'] });
      return state.post(route);
    }
    state.reads.push(id || 'queue');
    if (state.denied) return problem(route, 403, 'PERMISSION_DENIED');
    if (!id) {
      if (state.queueError) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      const phase = url.searchParams.get('phase');
      const number = Number(url.searchParams.get('page'));
      const size = Number(url.searchParams.get('size'));
      const keyword=url.searchParams.get('keyword');
      state.params = url.searchParams;
      const items = state.rows.filter(item => (!phase || item.phase === phase) && (!keyword || item.attemptId === keyword)
        && (!state.params.has('roundId') || item.context.roundId === state.params.get('roundId'))
        && (!state.params.has('facultyCode') || item.context.facultyCode === state.params.get('facultyCode')));
      return route.fulfill({ json: {
        items: items.slice(number * size, (number + 1) * size), allowedActions: [], meta: {rounds: [...new Map(state.rows.map(({context:c})=>[c.roundId,{id:c.roundId,name:c.roundName}])).values()],
          faculties: [...new Map(state.rows.map(({context:c})=>[c.facultyCode,{code:c.facultyCode,name:c.facultyName}])).values()]},
        page: { number, size, totalElements: items.length, totalPages: Math.ceil(items.length / size) },
      } });
    }
    const item = state.rows.find(item => item.attemptId === id);
    if (!item) return problem(route, 404, 'RESOURCE_NOT_FOUND');
    if (id === state.delayedId) await state.delay;
    const actions = {
      SIGN: ['acceptSigningReceipt'], UPLOAD: ['recordUploadedDocument'],
      SAVE: ['retrySave'],
    };
    return route.fulfill({ headers: { ETag: '"v' + state.version + '"' }, json: {
      ...item, fence: state.version === 1 ? 'AAAAAAAAAAc' : 'AAAAAAAAAAg', allowedActions: state.waiting ? [] : state.close ? ['confirmNotExecuted'] : actions[item.phase],
      evidenceRef: state.waiting || item.phase === 'SAVE' ? null : `proof_${id}_${state.version}`,
      recoveryStatus: state.waiting && item.phase === 'SIGN' ? 'SUMMARY_ONLY' : null,
    } });
  };
  const { page } = await openDrlSession(t, { ...harness, output, viewport, login: true,
    permissions: ['drl.signing.reconcile'], handleApi });
  await page.goto(harness.origin + '/quan-ly/drl/doi-soat');
  await button(page, 'Kiểm tra lượt #' + rows[0].attemptId).waitFor();
  return { state, page };
}

const decision = (route, id, action, state, status = 200, replayed = false) => route.fulfill({
  status, headers: { 'Idempotency-Replayed': String(replayed) },
  json: { attemptId: id, action, state, decidedAt: '2026-12-23T08:20:00Z' },
});
const reason = page => page.getByLabel('Lý do quyết định');

test('DRL-119 · thiếu căn cứ thì chỉ được đọc, có căn cứ dùng đúng mã máy chủ', async t => {
  const { state, page } = await openQueue(t, VIEWPORTS[0], [row(90, 'SIGN')]);
  state.waiting = true;
  await button(page, 'Kiểm tra lượt #90').click();
  await page.getByRole('heading', { name: 'Kiểm tra lượt #90' }).waitFor();
  assert.equal(await reason(page).count(), 0);
  assert.equal(await button(page, 'Tiếp nhận biên nhận').count(), 0);
  assert.equal(await button(page, 'Xác nhận chưa thực hiện').count(), 0);
  assert.match(await page.locator('main').innerText(), /Chưa có đủ căn cứ/);
  assert.match(await page.locator('main').innerText(), /chỉ trả về lịch sử tóm tắt/);
  state.waiting = false;
  await button(page, 'Kiểm tra lại').click();
  await reason(page).fill('Đã đối chiếu kết quả');
  assert.equal(await page.getByLabel('Mã tham chiếu căn cứ').count(), 0);
  assert.equal(await button(page, 'Xác nhận chưa thực hiện').count(), 0);
  state.post = route => decision(route, '90', 'acceptSigningReceipt', 'PENDING_SAVE');
  await button(page, 'Tiếp nhận biên nhận').click();
  await page.getByText(/Đã tiếp nhận biên nhận/).waitFor();
  assert.equal(state.posts.length, 1);
  assert.equal(state.posts[0].body.evidenceRef, 'proof_90_1');
});

test('queue across viewports, pagination, filter, unsaved changes and revocation', async t => {
  const rows = Array.from({ length: 21 }, (_, i) => row(i + 1, i === 20 ? 'SIGN' : 'SAVE'));
  const { state, page } = await openQueue(t, VIEWPORTS[0], rows);
  await button(page, 'Trang sau').click();
  await button(page, 'Kiểm tra lượt #21').click();
  await page.getByRole('heading', { name: 'Kiểm tra lượt #21' }).waitFor();
  await page.getByText(/15:10/).last().waitFor();
  await checkViewports(page, async viewport => {
    await assertCleanViewport(page, 'reconcile ' + viewport.width, output + '/queue-' + viewport.width + '.png');
    await assertNoA11yViolations(page, 'reconcile ' + viewport.width);
  });
  await button(page,'Đóng').click();
  await button(page,'Lưu bản ký').click();
  await button(page, 'Kiểm tra lượt #1').waitFor();
  await checkViewports(page, async viewport => {
    await assertCleanViewport(page,'list '+viewport.width,output+'/list-'+viewport.width+'.png');
  });
  assert.equal(await reason(page).count(), 0);
  await button(page, 'Kiểm tra lượt #1').click();
  await reason(page).fill('Đã kiểm tra tệp');
  page.once('dialog', dialog=>dialog.dismiss());
  await button(page,'Đóng').click();
  assert.equal(await reason(page).inputValue(),'Đã kiểm tra tệp');
  page.once('dialog', dialog=>dialog.accept());
  await button(page,'Đóng').click();
  state.denied = true;
  await button(page, 'Tải lại').click();
  await page.getByRole('alert').waitFor();
  assert.equal(await page.getByRole('table').count(), 0);
  assert.equal(await reason(page).count(), 0);
  assert.deepEqual(state.posts, []);
});

test('a lost response triggers GET before manual replay, even when the attempt disappeared', async t => {
  const { state, page } = await openQueue(t, VIEWPORTS[0], [row(84, 'SIGN')]);
  state.post = async route => {
    if (state.posts.length === 1) {
      state.rows = [];
      state.reads.length = 0;
      return route.abort('connectionreset');
    }
    return decision(route, '84', 'acceptSigningReceipt', 'PENDING_SAVE', 200, true);
  };
  await button(page, 'Kiểm tra lượt #84').click();
  await reason(page).fill('  Đã kiểm tra biên nhận  ');
  assert.equal(await page.getByLabel('Mã tham chiếu căn cứ').count(), 0);
  await button(page, 'Tiếp nhận biên nhận').click();
  await button(page, 'Kiểm tra lại quyết định').waitFor();
  assert.equal(state.posts.length, 1);
  assert.ok(state.reads.includes('84'));
  assert.equal(await reason(page).count(), 0);
  await button(page, 'Kiểm tra lại quyết định').click();
  await page.getByText(/Đã tiếp nhận biên nhận/).waitFor();
  assert.equal(state.posts.length, 2);
  assert.deepEqual(state.posts[0], state.posts[1]);
  assert.match(state.posts[0].key, /^[a-f0-9-]{36}$/);
  assert.equal(state.posts[0].tag, '"v1"');
  assert.equal(state.posts[0].action, 'tiep-nhan-bien-nhan');
  assert.deepEqual(state.posts[0].body, {
    fence: 'AAAAAAAAAAc', reason: 'Đã kiểm tra biên nhận', evidenceRef: 'proof_84_1',
  });
});

test('committed retry stays visible after a failed refresh and requires fresh intent after 202', async t => {
  const { state, page } = await openQueue(t, VIEWPORTS[1], [row(85)]);
  state.post = async route => {
    if (state.posts.length === 1) {
      state.version++;
      state.queueError = true;
      return decision(route, '85', 'retrySave', 'PENDING_SAVE', 202);
    }
    state.rows = [];
    return decision(route, '85', 'retrySave', 'SIGNED');
  };
  await button(page, 'Kiểm tra lượt #85').click();
  await reason(page).fill('Thử lưu sau khi kiểm tra');
  await button(page, 'Thử lưu lại').click();
  await page.getByRole('alert').waitFor();
  await page.getByText(/Đã ghi nhận lần thử lưu/).waitFor();
  assert.equal(await button(page, 'Thử lưu lại').count(), 0);
  state.queueError = false;
  await button(page, 'Tải lại').click();
  await reason(page).fill('Thử lưu lần thứ hai');
  assert.equal(state.posts.length, 1);
  await button(page, 'Thử lưu lại').click();
  await page.getByText(/Đã lưu bản ký/).waitFor();
  assert.equal(state.posts.length, 2);
  assert.notEqual(state.posts[0].key, state.posts[1].key);
  assert.equal(state.posts[1].tag, '"v2"');
  assert.equal(state.posts[1].body.fence, 'AAAAAAAAAAg');
  assert.equal(state.posts[1].body.evidenceRef, undefined);
});

test('late detail cannot replace a newer selection and 403 during a decision clears the queue', async t => {
  const { state, page } = await openQueue(t, VIEWPORTS[2], [row(81, 'SIGN'), row(82, 'UPLOAD')]);
  const delayed = Promise.withResolvers();
  state.delayedId = '81';
  state.delay = delayed.promise;
  const request = page.waitForRequest(r => r.url().endsWith('/doi-soat/81'));
  await button(page, 'Kiểm tra lượt #81').click();
  await request;
  await button(page,"Đóng ngăn chi tiết").click();
  await button(page, 'Kiểm tra lượt #82').click();
  await page.getByRole('heading', { name: 'Kiểm tra lượt #82' }).waitFor();
  delayed.resolve();
  await reason(page).fill('Đã xác minh tài liệu');
  assert.equal(await page.getByLabel('Mã tham chiếu căn cứ').count(), 0);
  state.post = route => problem(route, 403, 'PERMISSION_DENIED');
  await button(page, 'Ghi nhận tệp đã tải').click();
  await page.getByRole('alert').waitFor();
  assert.equal(state.posts.length, 1);
  assert.equal(state.posts[0].id, '82');
  assert.equal(await page.getByRole('table').count(), 0);
  assert.equal(await reason(page).count(), 0);
});

test('a rejected command needs a new version and an explicit new decision', async t => {
  const { state, page } = await openQueue(t, VIEWPORTS[0], [row(91, 'UPLOAD')]);
  state.post = async route => {
    if (state.posts.length === 1) {
      state.version++;
      return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
    }
    state.rows = [];
    return decision(route, '91', 'recordUploadedDocument', 'UPLOAD_RESOLVED');
  };
  await button(page, 'Kiểm tra lượt #91').click();
  for (const version of [1, 2]) {
    await reason(page).fill('Đã kiểm tra căn cứ');
    assert.equal(await page.getByLabel('Mã tham chiếu căn cứ').count(), 0);
    await button(page, 'Ghi nhận tệp đã tải').click();
    if (version === 1) {
      await page.getByRole('alert').waitFor();
      assert.equal(state.posts.length, 1);
    }
  }
  await page.getByText(/Đã ghi nhận tệp tải lên/).waitFor();
  assert.equal(state.posts.length, 2);
  assert.notEqual(state.posts[0].key, state.posts[1].key);
  assert.equal(state.posts[1].tag, '"v2"');
  assert.equal(state.posts[0].body.evidenceRef, 'proof_91_1');
  assert.equal(state.posts[1].body.evidenceRef, 'proof_91_2');
});

test('search all pages and explicitly confirm non-execution',async t=>{
  const {page,state}=await openQueue(t,VIEWPORTS[0],[row(92,'SIGN'),row(93)]);
  const search=page.getByRole('searchbox');
  await search.fill('999');
  await search.press('Enter');
  await button(page,'Xóa bộ lọc').click();
  state.close=true;
  await button(page,'Kiểm tra lượt #92').click();
  await reason(page).fill('    1234 ');
  assert.ok(await button(page,'Xác nhận chưa thực hiện').isDisabled());
  await reason(page).fill('Đã đối chiếu căn cứ CA');
  await button(page,'Xác nhận chưa thực hiện').click();
  await button(page,'Quay lại').click();
  assert.equal(state.posts.length,0);
  state.post=route=>{state.rows=[];return decision(route,'92','confirmNotExecuted','FAILED')};
  await button(page,'Xác nhận chưa thực hiện').click();
  await button(page,'Xác nhận đóng lượt').click();
  await page.getByText(/đóng lượt cũ/).waitFor();
  await page.getByText('Không có lượt cần đối soát').waitFor();
  assert.equal(state.posts.length,1);
});

test('round and faculty filters survive SIGN to SAVE without an automatic second POST', async t => {
  const other = { ...row(121), context: { ...context, roundId: '4', roundName: 'Học kỳ II', roundCode: 'RL4',
    className: '22C1', facultyCode: 'CK', facultyName: 'K. Cơ khí', documentType: 'BANG_TONG_HOP', signingRole: 'khoa' } };
  const { page, state } = await openQueue(t, VIEWPORTS[0], [{ ...row(120, 'SIGN'), anomaly: true }, other]);
  await assertCleanViewport(page, 'mixed queue', output+'/mixed.png');
  await page.getByLabel('Đợt đánh giá', {exact:true}).selectOption('3');
  await button(page, 'Kiểm tra lượt #121').waitFor({state:'detached'});
  await page.getByLabel('Khoa', {exact:true}).selectOption('IT');
  await button(page,'Ký số').click();
  await button(page,'Kiểm tra lượt #120').click();
  assert.equal(state.params.get('roundId'),'3');
  assert.equal(state.params.get('facultyCode'),'IT');
  assert.equal(state.params.get('phase'),'SIGN');
  await page.getByText(/Phát hiện sai khác/).waitFor();
  state.post = route => {
    state.rows = [row(120), other];
    state.version++;
    return decision(route,'120','acceptSigningReceipt','PENDING_SAVE');
  };
  await reason(page).fill('Đã kiểm tra biên nhận');
  await button(page,'Tiếp nhận biên nhận').click();
  await button(page,'Thử lưu lại').waitFor();
  assert.equal(await reason(page).inputValue(),'');
  assert.equal(state.posts.length,1);
  assert.equal(state.params.get('phase'),'SIGN');
  await button(page,'Đóng').click();
  await page.getByText('Không tìm thấy lượt ký phù hợp').waitFor();
});
