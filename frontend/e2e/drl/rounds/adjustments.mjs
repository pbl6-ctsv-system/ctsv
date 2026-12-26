import assert from 'node:assert/strict';
import { test } from 'node:test';
import { VIEWPORTS, button, collection, problem } from '../drl-browser.mjs';
import { OPEN_ROUND_ID } from '../round-fixtures.mjs';
import { scenario, session, base, snapshot, lookupMeta } from './scenario.mjs';

for (const [viewport, input, retry] of [
  [VIEWPORTS[0], '0', false],
  [VIEWPORTS[1], '0', true],
  [VIEWPORTS[2], '0,04', false],
]) {
  test('DRL-115 · nhập ' + input + (retry ? ', lỗi sau ghi chỉ thử lại GET' : ', điểm cuối bằng 0') + ' tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.record.adjust';
    const fallback = state.handleApi;
    const prefix = base + '/' + OPEN_ROUND_ID;
    const meta = { roundId: OPEN_ROUND_ID };
    const row = { ...meta, classRoundId: '7', classCode: '23A', className: 'Lớp 23A',
      facultySignedAt: '2026-12-23T08:00:00Z', allowedActions: [] };
    const score = {
      classRoundId: '7', ballotId: '81', studentId: '19', studentCode: 'SV01', studentName: 'Sinh viên thử nghiệm',
      classTotal: '80.0', lockedClassTotal: '80.0', lockedClassScoreSource: 'LT_CHAM', classRating: 'Tốt', officeTotal: null,
      finalScore: '80.0', finalRating: 'Tốt', published: false, allowedActions: ['adjust', 'uploadDocument'],
    };
    const history = [];
    let uploads = 0;
    let writes = 0;
    let failedRead = false;
    state.handleApi = async (route, url) => {
      const path = url.pathname;
      if (path === prefix + '/lop/7/phieu/81/dieu-chinh' && route.request().method() === 'GET') return route.fulfill({json:score});
      if (path === prefix + '/phieu-dieu-chinh') {
        if (retry && writes && !failedRead) {
          failedRead = true;
          return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
        }
        return route.fulfill({ json: collection(url, [score], [], lookupMeta(row,score)) });
      }
      if (path === prefix + '/lop/7/phieu/81/lich-su-dieu-chinh') {
        return route.fulfill({ json: collection(url, history, [], meta) });
      }
      if (path === prefix + '/lop/7/to-trinh') {
        uploads++;
        assert.match(route.request().headers()['content-type'], /^multipart\/form-data/);
        return route.fulfill({ json: { supportingFileId: '61', fileName: 'a.pdf', size: '4', contentType: 'application/pdf', sha256: 'a'.repeat(64) } });
      }
      if (path === prefix + '/lop/7/phieu/81/dieu-chinh') {
        writes++;
        assert.equal(route.request().method(), 'POST');
        assert.deepEqual(route.request().postDataJSON(), { officeTotal: input.replace(',', '.'), reason: 'Theo tờ trình', supportingFileId: '61' });
        assert.ok(route.request().headers()['idempotency-key']);
        Object.assign(score, { officeTotal: '0.0', finalScore: '0.0', finalRating: 'Kém',
          allowedActions: ['adjust', 'correctAdjustment', 'uploadDocument'] });
        history.push({ adjustmentId: '1', adjustmentNumber: 1, previousScore: '80.0', finalScore: '0.0', finalRating: 'Kém',
          ballotId: '81', supportingFileId: '61', actorId: '4', reason: 'Theo tờ trình',
          adjustedAt: '2026-12-23T10:00:00Z', allowedActions: ['downloadPdf'] });
        return route.fulfill({ headers: { 'Idempotency-Replayed': 'false' }, json: history[0] });
      }
      return fallback(route, url);
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=dieu-chinh', viewport);
    await page.getByRole('table',{name:'Điểm sinh viên'}).waitFor();
    assert.equal(await page.getByRole('tab', { name: /Hồ sơ lớp/ }).count(), 0);
    await button(page, 'Điều chỉnh').waitFor();
    await snapshot(page, 'adjustment-table', viewport.width);
    await button(page, 'Điều chỉnh').click();
    const dialog = page.getByRole('dialog');
    const total = dialog.getByLabel('Tổng điểm mới');
    await total.fill('79,95');
    await total.blur();
    assert.equal(await total.inputValue(), '80,0');
    await total.focus();
    assert.equal(await total.inputValue(), '79,95');
    await total.fill(input);
    await dialog.getByLabel('Lý do').fill('Theo tờ trình');
    assert.equal(await total.inputValue(), '0,0');
    await dialog.locator('input[type=file]').setInputFiles({ name: 'a.pdf', mimeType: 'application/pdf', buffer: Buffer.from('%PDF') });
    await snapshot(page, 'adjustment-dialog', viewport.width);
    await button(dialog, 'Lưu điều chỉnh').click();
    if (retry) await page.getByRole('button', { name: /Thử lại|Tải lại/ }).click();
    await page.getByText('0,0 · Kém', { exact: true }).waitFor();
    assert.equal(writes, 1);
    assert.equal(uploads, 1);
    assert.equal(state.reads.some(url => url.pathname === prefix + '/lop'), false);
  });
}

async function conflictSession(t, outcome) {
  const state = scenario();
  state.permission = 'drl.record.adjust';
  const fallback = state.handleApi;
  const prefix = base + '/' + OPEN_ROUND_ID;
  const meta = { roundId: OPEN_ROUND_ID };
  const classroom = { ...meta, classRoundId: '7', classCode: '23A', className: 'Lớp 23A',
    facultySignedAt: '2026-12-23T08:00:00Z', allowedActions: [] };
  const score = {
    classRoundId: '7', ballotId: '81', studentId: '19', studentCode: 'SV01', studentName: 'Sinh viên thử nghiệm',
    classTotal: '80.0', lockedClassTotal: '80.0', lockedClassScoreSource: 'LT_CHAM', classRating: 'Tốt',
    officeTotal: '79.0', finalScore: '79.0', finalRating: 'Khá', published: false,
    allowedActions: ['adjust', 'uploadDocument', 'correctAdjustment'],
  };
  let writes = 0;
  let failedRead = false;
  state.handleApi = async (route, url) => {
    const path = url.pathname;
    if (path === prefix + '/lop-dieu-chinh') return route.fulfill({ json: collection(url, [classroom], [], meta) });
    if (path === prefix + '/phieu-dieu-chinh') {
      if (writes && outcome === 'revoked') return problem(route, 403, 'PERMISSION_DENIED');
      return route.fulfill({json:collection(url,[score],[],lookupMeta(classroom,score))});
    }
    if (path === prefix + '/lop/7/phieu') return route.fulfill({json:collection(url,[score],[],meta)});
    if (path === prefix + '/lop/7/phieu/81/dieu-chinh' && route.request().method() === 'GET') {
      if (writes && outcome === 'revoked') return problem(route, 403, 'PERMISSION_DENIED');
      if (writes && !failedRead && outcome === 'published') {
        failedRead = true;
        return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
      }
      return route.fulfill({json:score});
    }
    if (path === prefix + '/lop/7/phieu/81/lich-su-dieu-chinh') {
      return route.fulfill({ json: collection(url, [{
        adjustmentId: '1', adjustmentNumber: 1, previousScore: '80.0', finalScore: '79.0', finalRating: 'Khá',
        ballotId: '81', supportingFileId: '61', actorId: '4', reason: 'Tờ trình lần đầu',
        adjustedAt: '2026-12-23T10:00:00Z', allowedActions: ['downloadPdf'],
      }], [], meta) });
    }
    if (path === prefix + '/lop/7/phieu/81/dieu-chinh') {
      writes++;
      if (outcome === 'revoked') return problem(route, 403, 'PERMISSION_DENIED');
      if (outcome === 'published') {
        state.rounds.get(OPEN_ROUND_ID).detail.status = 'PUBLISHED';
        Object.assign(score, { published: true, allowedActions: [] });
      } else {
        Object.assign(score, { finalScore: '75.0', officeTotal: '75.0' });
      }
      return problem(route, 409, 'DRL_ADJUSTMENT_STATE_CONFLICT');
    }
    return fallback(route, url);
  };
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=dieu-chinh', VIEWPORTS[0]);
  await page.getByRole('table',{name:'Điểm sinh viên'}).waitFor();
  await button(page, 'Điều chỉnh').click();
  const dialog = page.getByRole('dialog');
  await dialog.getByLabel('Tổng điểm mới').fill('75');
  await dialog.getByLabel('Lý do', { exact: true }).fill('Theo tờ trình');
  await button(dialog, 'Dùng lại tờ trình gần nhất').click();
  await button(dialog, 'Lưu điều chỉnh').click();
  return { page, dialog, writes: () => writes };
}

test('DRL-115 · xung đột do công bố ở phiên khác chỉ cho đọc lại điểm và đợt', async t => {
  const { page, dialog, writes } = await conflictSession(t, 'published');
  const retry = dialog.getByRole('button', { name: /Thử lại|Tải lại|Thử đọc lại/ });
  await retry.waitFor({ timeout: 5000 });
  assert.equal(await dialog.getByRole('button', { name: 'Lưu điều chỉnh', disabled: false }).count(), 0);
  await retry.click();
  await dialog.getByText('Tờ trình lần đầu', { exact: true }).waitFor();
  assert.equal(await button(dialog, 'Lưu điều chỉnh').count(), 0);
  await button(dialog, 'Đóng').click();
  await page.getByText('Đã công bố', { exact: true }).waitFor();
  await page.getByRole('tab',{name:'Kết quả đợt'}).waitFor();
  await button(page, 'Lịch sử').waitFor();
  assert.equal(await button(page, 'Điều chỉnh').count(), 0);
  assert.equal(await page.getByText('Chưa chính thức', { exact: true }).count(), 0);
  assert.equal(writes(), 1);
});

test('DRL-115 · xung đột điểm giữ nội dung đang nhập và đọc lại kết quả mới', async t => {
  const { page, dialog, writes } = await conflictSession(t, 'changed');
  await dialog.getByText('75,0 · Khá',{exact:true}).waitFor();
  assert.equal(await dialog.getByRole('textbox', { name: 'Lý do', exact: true }).inputValue(), 'Theo tờ trình');
  await button(dialog,'Hủy').click();
  await button(page,'Bỏ thay đổi').click();
  await button(page, 'Điều chỉnh').click();
  await dialog.getByText('75,0 · Khá',{exact:true}).waitFor();
  assert.equal(writes(), 1);
});

test('DRL-115 · thu hồi quyền khi lưu dọn cả phiếu và điểm của lớp', async t => {
  const { page, dialog, writes } = await conflictSession(t, 'revoked');
  await page.getByRole('heading', { name: 'Không đủ quyền truy cập' }).waitFor();
  assert.equal(await dialog.count(), 0);
  assert.equal(await page.getByText(/Sinh viên thử nghiệm/).count(), 0);
  assert.equal(await button(page,'Điều chỉnh').count(),0);
  assert.equal(writes(), 1);
});

test('ĐC · 14.000 SV, tìm xuyên bộ lọc, đính chính và phục hồi phạm vi', async t => {
  const state = scenario();
  state.permission = 'drl.record.adjust';
  const prefix = base + '/' + OPEN_ROUND_ID;
  const fallback = state.handleApi;
  const classes = Array.from({length:396},(_,i)=>({
    classRoundId:String(i+7), className:'21T' + (i+1),classCode:String(102100+i),
    facultyRoundId:String(i%9+1), facultyName:'Khoa ' + (i%9+1),
  }));
  const rows = Array.from({length:14000},(_,i)=>({
    studentId:String(i+1),ballotId:String(i+81),classRoundId:classes[i%396].classRoundId,
    studentCode:String(102210001+i),studentName:['Nguyễn Văn An','Trần Thị Bích','Lê Hoàng Nam','Phạm Minh Thư'][i%4],
    classTotal:'78.0',lockedClassTotal:'78.0',lockedClassScoreSource:'LT_CHAM',classRating:'Khá',
    officeTotal:i%5 ? null : '82.0',finalScore:i%5?'78.0':'82.0',finalRating:i%5?'Khá':'Tốt',published:false,
    allowedActions:i%5?['adjust','uploadDocument']:['adjust','correctAdjustment','uploadDocument'],
  }));
  const history = [{adjustmentId:'100',ballotId:'81',adjustmentNumber:1,previousScore:'78.0',previousRating:'Khá',
    finalScore:'82.0',finalRating:'Tốt',reason:'Tờ trình số 12',supportingFileId:'65',actorId:'11088',
    adjustedAt:'2026-12-25T10:00:00Z',allowedActions:['downloadPdf']}];
  let writes=0;
  state.handleApi = async (route,url) => {
    const path=url.pathname;
    if (path === prefix+'/phieu-dieu-chinh') {
      const q=url.searchParams;
      const term=q.get('keyword');
      if (term) assert.equal(q.has('adjusted') || q.has('classRoundId') || q.has('facultyRoundId'),false);
      const items=rows.filter(item=> (!term || item.studentCode===term)
        && (!q.has('adjusted') || String(item.officeTotal!==null)===q.get('adjusted'))
        && (!q.has('classRoundId') || item.classRoundId===q.get('classRoundId')));
      return route.fulfill({json:collection(url,items,[],{roundId:OPEN_ROUND_ID,published:false,eligibleCount:14000,adjustedCount:2800,maxScore:'100.00',classes})});
    }
    const target=prefix+'/lop/7/phieu/81';
    if (path === target+'/dieu-chinh') return route.fulfill({json:rows[0]});
    if (path === target+'/lich-su-dieu-chinh') return route.fulfill({json:collection(url,history,[],{roundId:OPEN_ROUND_ID})});
    if (path === target+'/dinh-chinh') {
      writes++;
      assert.deepEqual(route.request().postDataJSON(),{officeTotal:'82.0',reason:'Đính chính số 13',supportingFileId:'65'});
      history.unshift({...history[0],adjustmentId:'101',adjustmentNumber:2,previousScore:'82.0',reason:'Đính chính số 13'});
      return route.fulfill({json:history[0],headers:{'Idempotency-Replayed':'false'}});
    }
    return fallback(route,url);
  };
  const page=await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=dieu-chinh',{width:1366,height:768});
  await page.getByText('14.000 SV đủ điều kiện').waitFor();
  await snapshot(page,'adjustment-lookup',1366);
  await button(page,'Lớp đánh giá').click();
  await page.getByRole('searchbox',{name:'Tìm lớp'}).fill('21T396');
  await button(page,'21T396 · 102495').click();
  await page.getByRole('button',{name:/Lớp đánh giá, 21T396/}).waitFor();
  const status=page.getByRole('combobox',{name:'Tình trạng điều chỉnh'});
  await status.selectOption('no');
  await page.getByRole('table',{name:'Điểm sinh viên'}).waitFor();
  const input=page.getByRole('searchbox',{name:'Tìm MSSV, họ tên'});
  await input.fill('102210001');
  await input.press('Enter');
  await button(page,'Lịch sử').click();
  const panel=page.getByRole('dialog');
  await panel.getByText('Tờ trình số 12').waitFor();
  await snapshot(page,'adjustment-history',1366);
  await button(panel,'Đính chính').click();
  assert.equal(await panel.getByLabel('Lý do').inputValue(),'Tờ trình số 12');
  assert.equal(await button(panel,'Lưu đính chính').isDisabled(),true);
  await panel.getByLabel('Lý do').fill('Đính chính số 13');
  await button(panel,'Lưu đính chính').click();
  await page.getByText(/Đã đính chính cho/).waitFor();
  await button(page,'Quay lại bộ lọc').click();
  await page.getByRole('table',{name:'Điểm sinh viên'}).waitFor();
  assert.equal(await status.inputValue(),'no');
  await page.getByRole('button',{name:/Lớp đánh giá, 21T396/}).waitFor();
  assert.equal(writes,1);
  assert.ok(!state.reads.some(url=>url.pathname.endsWith('/lop-dieu-chinh') || url.pathname.endsWith('/phieu')));
});

test('ĐC · công bố khi đang tra cứu chuyển về chỉ đọc', async t => {
  const state = scenario();
  state.permission = 'drl.record.adjust';
  const fallback = state.handleApi;
  const prefix = base + '/' + OPEN_ROUND_ID;
  const meta = {roundId:OPEN_ROUND_ID};
  let attempts = 0;
  state.handleApi = async (route,url) => {
    if (url.pathname === prefix + '/phieu-dieu-chinh') {
      attempts++;
      state.rounds.get(OPEN_ROUND_ID).detail.status = 'PUBLISHED';
      return route.fulfill({json:collection(url,[],[],{...meta,published:true,maxScore:'100',classes:[],eligibleCount:0,adjustedCount:0})});
    }
    if (url.pathname === prefix + '/lop-dieu-chinh')
      return route.fulfill({json:collection(url,[],[],meta)});
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=dieu-chinh',VIEWPORTS[1]);
  await page.getByText('Đã công bố',{exact:true}).waitFor({timeout:5000});
  assert.equal(attempts,1);
  assert.equal(await button(page,'Điều chỉnh').count(),0);
});
