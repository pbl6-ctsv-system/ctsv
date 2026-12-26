import assert from 'node:assert/strict';
import { test } from 'node:test';
import { VIEWPORTS, button, collection, problem } from '../drl-browser.mjs';
import { OPEN_ROUND_ID } from '../round-fixtures.mjs';
import { specialist, scenario, session, base, snapshot, lookupMeta } from './scenario.mjs';

for (const [viewport, lostResponse] of [[VIEWPORTS[0], false], [VIEWPORTS[1], true], [VIEWPORTS[2], false]]) {
  test('DRL-116 · công bố một lần' + (lostResponse ? ' dù mất phản hồi' : '') + ' tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.round.approve';
    let checks = 0;
    const group = {classRoundId:'7', classCode:'23A', className:'Lớp 23A'};
    const score = {classRoundId:'7', ballotId:'81', studentId:'19', studentCode:'SV01', studentName:'Sinh viên thử nghiệm',
      classTotal:'80.0', lockedClassTotal:'80.0', lockedClassScoreSource:'LT_CHAM', classRating:'Tốt', officeTotal:'0.0',
      finalScore:'0.0', finalRating:'Kém', published:false, allowedActions:[]};
    const fallback = state.handleApi;
    const prefix = base + '/' + OPEN_ROUND_ID + '/cong-bo';
    let writes = 0;
    state.handleApi = async (route, url) => {
      if (url.pathname === base + '/' + OPEN_ROUND_ID + '/phieu-dieu-chinh') {
        score.published = !!writes;
        return route.fulfill({json:collection(url,[score],[],lookupMeta(group,score))});
      }
      if (url.pathname === base + '/' + OPEN_ROUND_ID + '/lop') {
        return route.fulfill({ json: collection(url, [{
          roundId: OPEN_ROUND_ID, classRoundId: '7', classCode: '23A', className: 'Lớp 23A',
          facultySignedAt: '2026-12-23T08:00:00Z', confirmedAt: '2026-12-23T09:00:00Z',
          confirmerId: '4', allowedActions: [],
        }]) });
      }
      if (url.pathname !== prefix) return fallback(route, url);
      if (route.request().method() === 'GET') checks++;
      if (route.request().method() === 'POST') {
        writes++;
        state.rounds.get(OPEN_ROUND_ID).detail.status = 'PUBLISHED';
        if (lostResponse) return problem(route, 502, 'DEPENDENCY_UNAVAILABLE');
        return route.fulfill({ json: { roundId: OPEN_ROUND_ID, resultRevision: '0', published: true, allowedActions: [] } });
      }
      return route.fulfill({ json: { roundId: OPEN_ROUND_ID, published: !!writes, classCount: 1,
        sentCount: 1, signedCount: 1, confirmedCount: 1, facultyCount: 1, completedFacultyCount: 1,
        ballotCount: 2, validResultCount: 2, allowedActions: writes ? [] : ['publish'] } });
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=cong-bo', viewport);
    await button(page,'Duyệt và công bố').waitFor();
    assert.deepEqual(await page.getByRole('tab').allTextContents(),['Điều kiện công bố','Hồ sơ lớp','Rà soát điểm']);
    await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
    await button(page,'Xem hồ sơ').waitFor();
    assert.equal(await button(page,'Xác nhận hồ sơ').count(),0);
    await page.getByRole('tab',{name:'Rà soát điểm'}).click();
    await button(page,'Lịch sử').waitFor();
    assert.equal(await button(page,'Điều chỉnh').count(),0);
    assert.equal(await page.getByLabel('Tình trạng điều chỉnh').inputValue(),'');
    await page.getByRole('tab',{name:'Điều kiện công bố'}).click();
    const before = checks;
    await snapshot(page, 'publication', viewport.width);
    await button(page,'Duyệt và công bố').click();
    const confirm = button(page,'Xác nhận duyệt và công bố');
    await confirm.waitFor();
    assert.ok(checks>before);
    assert.equal(writes,0);
    await confirm.click();
    await page.getByText('Đã công bố kết quả toàn đợt.').waitFor();
    assert.equal(await button(page,'Duyệt và công bố').count(),0);
    await page.getByRole('tab',{name:'Kết quả đợt',selected:true}).waitFor();
    assert.equal(state.reads.some(u=>u.pathname.endsWith('/tien-do')),false);
    assert.equal(writes, 1);
  });
}

test('PTP · kiêm nhiệm, kiểm tra lại trước khi duyệt và chặn gửi lại khi chưa rõ kết quả', async t => {
  const state = scenario();
  state.permissions = [...specialist,'drl.round.approve'];
  const fallback = state.handleApi;
  const endpoint = base+'/'+OPEN_ROUND_ID+'/cong-bo';
  let ready = true;
  let writes = 0;
  let failedRead = false;
  state.handleApi = async (route,url) => {
    if (url.pathname !== endpoint) return fallback(route,url);
    if (route.request().method() === 'POST') {
      writes++;
      failedRead = true;
      return problem(route,502,'DEPENDENCY_UNAVAILABLE');
    }
    if (failedRead) return problem(route,503,'DEPENDENCY_UNAVAILABLE');
    if (!ready) return fallback(route,url);
    return route.fulfill({json:{roundId:OPEN_ROUND_ID,published:false,classCount:396,
      sentCount:396,signedCount:396,confirmedCount:396,facultyCount:9,completedFacultyCount:9,
      ballotCount:14000,validResultCount:14000,allowedActions:['publish']}});
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=lich');
  await button(page,'Duyệt và công bố').waitFor();
  assert.deepEqual(await page.getByRole('tab').allTextContents(),
    ['Tiến độ','Danh sách xét','Phân công','Hồ sơ lớp','Điều chỉnh điểm','Thiết lập']);
  ready = false;
  await button(page,'Duyệt và công bố').click();
  const dialog = page.getByRole('dialog');
  await dialog.getByText('Chưa đủ điều kiện công bố').waitFor();
  assert.equal(await button(dialog,'Xác nhận duyệt và công bố').count(),0);
  await button(dialog,'Đóng').click();
  ready = true;
  await button(page,'Điều kiện công bố').click();
  await button(dialog,'Hủy').click();
  assert.equal(writes,0);
  await button(page,'Duyệt và công bố').click();
  await button(dialog,'Xác nhận duyệt và công bố').click();
  await button(page,'Tải lại điều kiện công bố').waitFor();
  assert.equal(await button(page,'Duyệt và công bố').count(),0);
  failedRead = false;
  await button(page,'Tải lại điều kiện công bố').click();
  await button(page,'Duyệt và công bố').waitFor();
  assert.equal(writes,1);
});
