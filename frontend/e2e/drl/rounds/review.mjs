import assert from 'node:assert/strict';
import { test } from 'node:test';
import { VIEWPORTS, button, collection, problem } from '../drl-browser.mjs';
import { OPEN_ROUND_ID, PUBLISHED_ROUND_ID } from '../round-fixtures.mjs';
import { summaryPdf, scenario, session, specialist, harness, base, path, snapshot, bytes, reviewPdf, lookupMeta, entry } from './scenario.mjs';

test('DRL-114 · chỉ ghim thanh tab và trở lại đúng vị trí hồ sơ đang xử lý', async t => {
  const state = scenario();
  state.permissions = specialist;
  const fallback = state.handleApi;
  const rows = Array.from({ length: 50 }, (_, index) => ({
    roundId: OPEN_ROUND_ID, classRoundId: String(index + 1), classCode: '23A' + index, className: 'Lớp 23A' + index,
    facultySignedAt: '2026-12-22T10:00:00Z', confirmedAt: null, confirmerId: null, allowedActions: [],
  }));
  state.handleApi = async (route, url) => {
    if (url.pathname === base + '/' + OPEN_ROUND_ID + '/lop') return route.fulfill({ json: collection(url, rows) });
    return fallback(route, url);
  };
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=ban-giao', VIEWPORTS[1]);
  const tabs = page.getByRole('tablist', { name: 'Quản lý đợt đánh giá' });
  await button(page,'Công nghệ thông tin').click();
  const row = page.getByRole('rowheader', { name: /Lớp 23A10/ });
  await row.evaluate(element => element.scrollIntoView({ block: 'center' }));
  const before = await row.boundingBox();
  const title = await page.getByRole('heading', { level: 1 }).boundingBox();
  const sticky = await tabs.boundingBox();
  assert.ok(title.y + title.height < sticky.y, 'heading moved above tabs');
  assert.ok(sticky.y >= 0 && sticky.y < 80, 'tab bar visible near top');
  assert.ok(before.y > sticky.y + sticky.height && before.y + before.height < VIEWPORTS[1].height);
  await snapshot(page, 'sticky-navigation', VIEWPORTS[1].width);
  await tabs.getByRole('tab', { name: 'Thiết lập' }).click();
  await entry(page, 'classDeadline').waitFor();
  await tabs.getByRole('tab', { name: /Hồ sơ lớp/ }).click();
  await row.waitFor();
  await page.waitForFunction(({ y, name }) => {
    const target = Array.from(document.querySelectorAll('[role=rowheader],tbody th')).find(cell => cell.textContent === name);
    return target && Math.abs(target.getBoundingClientRect().y - y) < 3;
  }, { y: before.y, name: 'Lớp 23A10' });
});

test('DRL-114 · quản lý đợt không tự có quyền bàn giao qua liên kết trực tiếp', async t => {
  const state = scenario();
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=ban-giao');
  await page.getByRole('tab', { name: 'Thiết lập' }).waitFor();
  assert.equal(await page.getByRole('tab', { name: /Hồ sơ lớp/ }).count(), 0);
  assert.equal(state.reads.some(url => url.pathname.endsWith('/lop')), false);
});

for (const { viewport, lostResponse, canRead } of [
  { viewport: VIEWPORTS[0] },
  { viewport: VIEWPORTS[1], lostResponse: true },
  { viewport: VIEWPORTS[2] },
  { viewport: { width: 1366, height: 768 }, canRead: true },
]) {
  const variant = lostResponse ? ' khi mất phản hồi' : canRead ? ' kèm quyền đọc đợt' : '';
  test('DRL-114 · xác nhận lớp' + variant + ' tại ' + viewport.width, async t => {
    const state = scenario();
    state.permission = 'drl.record.review';
    if (canRead) state.permissions = [state.permission, 'drl.round.read'];
    const fallback = state.handleApi;
    const list = base + '/' + OPEN_ROUND_ID + '/lop';
    const row = {
      roundId: OPEN_ROUND_ID, classRoundId: '9', classCode: '23A', className: 'Lớp 23A',
      facultySignedAt: '2026-12-22T10:00:00Z', confirmedAt: null, confirmerId: null, allowedActions: [],
    };
    let posts = 0;
    state.handleApi = async (route, url) => {
      if (url.pathname === list) return route.fulfill({ json: collection(url, [row]) });
      if (url.pathname === list + '/9/ho-so') {
        return route.fulfill({ json: { ...row, minutes: reviewPdf, summary: summaryPdf,
          signedCount: 5, expectedSignedCount: 5, allowedActions: row.confirmedAt ? [] : ['review'] } });
      }
      if (url.pathname === list + '/9/xac-nhan') {
        assert.equal(route.request().method(), 'POST');
        posts++;
        row.confirmedAt = '2026-12-23T10:00:00Z';
        row.confirmerId = '301';
        if (lostResponse) return problem(route, 503, 'DEPENDENCY_UNAVAILABLE');
        return route.fulfill({ json: { classRoundId: '9', confirmedAt: row.confirmedAt, confirmerId: '301', replayed: false } });
      }
      return fallback(route, url);
    };
    const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=ban-giao', viewport);
    if (canRead) await button(page,'Công nghệ thông tin').click();
    await button(page, 'Rà soát hồ sơ').waitFor();
    const reviewTab = page.getByRole('tab', { name: 'Hồ sơ lớp', exact: true });
    await reviewTab.waitFor();
    await snapshot(page, 'review-list', viewport.width);
    await button(page, 'Rà soát hồ sơ').click();
    const dialog = page.getByRole('region', { name: 'Hồ sơ lớp 23A' });
    await button(dialog, 'Xác nhận hồ sơ').waitFor();
    assert.equal(await page.getByRole('dialog').count(),0);
    assert.equal(await page.getByRole('tablist',{name:'Quản lý đợt đánh giá'}).count(),0);
    if (viewport.width >= 960) await page.getByText('Đợt đánh giá ĐRL',{exact:true}).first().waitFor();
    if (viewport.width >= 1366) {
      const controls = await button(dialog,'Bảng tổng hợp').boundingBox();
      const pdf = await dialog.getByRole('region',{name:'PDF đang xem'}).boundingBox();
      assert.ok(controls.x + controls.width <= pdf.x && pdf.height >= viewport.height - 64);
    }
    await dialog.locator('canvas[data-rendered-file="22"][data-rendered-page="2"]').waitFor();
    assert.equal(await dialog.getByRole('button',{name:/Tải PDF/}).count(),1);
    await snapshot(page, 'review-detail', viewport.width);
    await dialog.getByRole('button',{name:'Biên bản'}).click();
    await dialog.locator('canvas[data-rendered-file="21"]').waitFor();
    assert.equal(await dialog.getByRole('img',{name:'Đã mở'}).count(),0);
    assert.equal(await dialog.getByRole('combobox',{name:'Chế độ xem PDF'}).inputValue(),'page');
    const paper = await dialog.locator('canvas[data-rendered-file="21"]').boundingBox();
    const area = await dialog.getByRole('region',{name:/Nội dung PDF/}).boundingBox();
    assert.ok(paper.height <= area.height && paper.width <= area.width);
    assert.equal(await dialog.evaluate(el=>el.scrollHeight-el.clientHeight),0);
    await button(dialog, 'Xác nhận hồ sơ').click();
    if (lostResponse) {
      await dialog.getByText(/CTSV đã xác nhận lúc/).waitFor();
      assert.equal(await button(dialog, 'Xác nhận hồ sơ').count(), 0);
      await button(dialog, 'Danh sách hồ sơ').click();
    }
    await page.getByRole('table',{name:'Hồ sơ lớp',exact:true}).getByRole('button',{name:'Xem hồ sơ'}).waitFor();
    assert.equal(await button(page,'Rà soát liên tiếp').count(),0);
    await page.getByRole('table',{name:'Hồ sơ lớp',exact:true}).getByText(/2026/).first().waitFor();
    assert.equal(await page.getByRole('table',{name:'Hồ sơ lớp',exact:true}).getByText('Chờ xác nhận').count(), 0);
    await page.getByRole('table',{name:'Hồ sơ lớp',exact:true}).getByText('23/12/2026 17:00').waitFor();
    await reviewTab.waitFor();
    assert.equal(state.reads.some(url => url.pathname.endsWith('/cong-bo')), false);
    assert.equal(posts, 1);
  });
}

test('HSL · 396 lớp, lọc Khoa, chuyển xuyên trang và xác nhận đúng phạm vi', async t => {
  const state = scenario();
  state.permissions = specialist;
  const fallback = state.handleApi;
  const list = base + '/' + OPEN_ROUND_ID + '/lop';
  const rows = Array.from({length:396}, (_,i) => ({
    roundId:OPEN_ROUND_ID, classRoundId:String(i+7), classCode:'T'+i, className:'Điện '+i,
    facultySignedAt:'2026-12-22T10:00:00Z', confirmedAt:null, confirmerId:null, allowedActions:[],
  }));
  const writes = [];
  let reads = 0;
  const selectedScore = {classRoundId:'7',ballotId:'22',studentId:'22',studentCode:'SV21',studentName:'Sinh viên 21',
    classTotal:'80.0',lockedClassTotal:'80.0',lockedClassScoreSource:'LT_CHAM',classRating:'Tốt',
    officeTotal:null,finalScore:'80.0',finalRating:'Tốt',published:false,allowedActions:['adjust','uploadDocument']};
  state.handleApi = async (route,url) => {
    if (url.pathname === base+'/'+OPEN_ROUND_ID+'/phieu-dieu-chinh')
      return route.fulfill({json:collection(url,[selectedScore],[],lookupMeta(rows[0],selectedScore))});
    if (url.pathname === list+'/7/phieu/22/dieu-chinh') {
      assert.equal(route.request().method(),'GET');
      return route.fulfill({json:selectedScore});
    }
    if (url.pathname === list+'/7/phieu/22/lich-su-dieu-chinh')
      return route.fulfill({json:collection(url,[],[],{roundId:OPEN_ROUND_ID})});
    if (url.pathname === list) {
      reads++;
      return route.fulfill({json:collection(url,rows)});
    }
    if (url.pathname.startsWith(list+'/')) {
      const row = rows[Number(url.pathname.split('/').at(-2))-7];
      if (url.pathname.endsWith('/phieu')) return route.fulfill({json:collection(url,Array.from({length:22},(_,i)=>i===21 ? selectedScore : ({
        classRoundId:row.classRoundId,ballotId:String(i+1),studentId:String(i+1),studentCode:'SV'+i,
        studentName:'Sinh viên '+i,classTotal:'80.0',lockedClassTotal:'80.0',lockedClassScoreSource:'LT_CHAM',
        classRating:'Tốt',officeTotal:null,finalScore:'80.0',finalRating:'Tốt',published:false,allowedActions:[],
      })),[],{roundId:OPEN_ROUND_ID})});
      if (url.pathname.endsWith('/ho-so')) return route.fulfill({json:{...row, minutes:reviewPdf,
        summary: summaryPdf, signedCount:5,expectedSignedCount:5,
        allowedActions:row.confirmedAt || row.classCode === 'T52' ? [] : ['review']}});
      if (url.pathname.endsWith('/xac-nhan')) {
        writes.push(row.classCode);
        row.confirmedAt = '2026-12-23T10:00:00Z';
        row.confirmerId = '301';
        return route.fulfill({json:{classRoundId:row.classRoundId,confirmedAt:row.confirmedAt,confirmerId:'301',replayed:false}});
      }
    }
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=ban-giao',{width:1366,height:768});
  await page.getByText('396/396 hồ sơ đã nhận').waitFor();
  const groups = page.getByRole('table',{name:'Hồ sơ theo Khoa'});
  assert.equal(await groups.locator('tbody tr').count(),9);
  assert.equal(await groups.locator('thead button,[aria-sort]').count(),0);
  await snapshot(page,'review-faculties',1366);
  await button(page,'Điện').click();
  await page.getByRole('table',{name:'Hồ sơ lớp',exact:true}).waitFor();
  assert.equal(await page.getByRole('group',{name:'Trạng thái hồ sơ'}).count(),0);
  const search = page.getByRole('searchbox',{name:'Tìm mã lớp, tên lớp'});
  assert.equal(await page.getByRole('combobox',{name:'Khoa',exact:true}).evaluate(el=>el.selectedOptions[0].textContent),'Điện');
  await snapshot(page,'review-classes',1366);
  await search.fill('  dien 5 ');
  await page.getByText('Tìm thấy 10 lớp trong phạm vi lọc').waitFor({timeout:4000});
  await page.getByRole('combobox',{name:'Khoa',exact:true}).selectOption('');
  await page.getByText('Tìm thấy 11 lớp trong đợt').waitFor();
  await search.clear();
  await page.getByRole('table',{name:'Hồ sơ lớp',exact:true}).waitFor();
  assert.equal(await page.getByRole('group',{name:'Trạng thái hồ sơ'}).count(),0);
  assert.equal(await button(page,'Rà soát liên tiếp').count(),0);
  const reader = code => page.getByRole('region',{name:'Hồ sơ lớp '+code,exact:true});
  await button(page,'Theo Khoa').click();
  await button(groups.locator('tbody tr').filter({has:button(page,'Công nghệ thông tin')}),'Bắt đầu rà soát').click();
  await reader('T0').waitFor();
  const area = page.getByRole('region',{name:/Nội dung PDF/});
  const second = area.locator('canvas[data-rendered-page="2"]');
  await second.waitFor();
  const pagePicker = page.getByRole('combobox',{name:'Trang PDF',exact:true});
  await pagePicker.selectOption('2');
  await page.waitForFunction(()=>document.querySelector('select[aria-label="Trang PDF"]')?.value==='2');
  assert.ok(await area.evaluate(el=>el.scrollTop>300));
  await area.evaluate(el=>new Promise(resolve=>{
    el.addEventListener('scroll',()=>requestAnimationFrame(()=>resolve(true)),{once:true});
    el.scrollTop=300;
  }));
  await button(page,'Đối chiếu điểm').click();
  const student = page.getByRole('searchbox',{name:'Tìm MSSV, họ tên'});
  await student.fill('SV21');
  await page.getByText('SV21 · Sinh viên 21',{exact:true}).waitFor();
  await button(page,'Điều chỉnh').click();
  const adjustment = page.getByRole('dialog',{name:'Sinh viên 21 · SV21'});
  await adjustment.getByLabel('Tổng điểm mới').fill('100,04');
  await adjustment.getByText(/Điểm phải từ 0 đến 100/).waitFor();
  await button(adjustment,'Hủy').click();
  await button(page,'Bỏ thay đổi').click();
  assert.equal(await student.inputValue(),'SV21');
  await button(page,'Bảng tổng hợp').click();
  await second.waitFor();
  assert.ok(Math.abs(await area.evaluate(el=>el.scrollTop)-300)<2);
  await button(page,'Đối chiếu điểm').click();
  assert.equal(await student.inputValue(),'SV21');
  await page.keyboard.press('Escape');
  await button(page,'Theo Khoa').click();
  await button(groups.locator('tbody tr').filter({has:button(page,'Điện')}),'Bắt đầu rà soát').click();
  await reader('T44').waitFor();
  for(let i=45;i<=50;i++) {
    await button(page,'Lớp tiếp theo').click();
    await reader('T'+i).waitFor();
  }
  assert.deepEqual(writes,[]);
  await button(page,'Xác nhận và tiếp tục').click();
  await reader('T51').waitFor();
  assert.deepEqual(writes,['T50']);
  await button(page,'Lớp tiếp theo').click();
  await page.getByText('Hồ sơ hiện chưa thể xác nhận.',{exact:false}).first().waitFor();
  assert.equal(await button(page,'Xác nhận và tiếp tục').count(),0);
  await button(page,'Danh sách hồ sơ').click();
  await page.getByText('395 chờ xác nhận',{exact:true}).waitFor();
  await groups.getByText('43',{exact:true}).waitFor();
  await button(page,'Điện').click();
  await search.fill('T87');
  await button(page.getByRole('row',{name:/Điện 87/}).last(),'Rà soát hồ sơ').click();
  await button(page,'Xác nhận hồ sơ').click();
  await button(page,'Theo Khoa').click();
  await groups.getByText('42',{exact:true}).waitFor();
  assert.deepEqual(writes,['T50','T87']);
  assert.equal(reads,4);
  await button(page,'Theo lớp').click();
  await search.fill('T87');
  await button(page,'Xem hồ sơ').click();
  await page.getByText(/CTSV đã xác nhận lúc/).waitFor();
  assert.equal(await button(page,'Xác nhận hồ sơ').count(),0);
});

test('HSL · không có Khoa, PDF sai mã kiểm tra và quay lại từ bảng điểm lớp', async t => {
  const state = scenario();
  state.permissions = specialist;
  state.failProgress = true;
  const fallback = state.handleApi;
  const list = base + '/' + OPEN_ROUND_ID + '/lop';
  const row = { roundId:OPEN_ROUND_ID, classRoundId:'7',classCode:'23A',className:'23A',
    facultySignedAt:'2026-12-22T10:00:00Z', confirmedAt:null, confirmerId:null, allowedActions:[] };
  let received = false;
  state.handleApi = async (route,url) => {
    if (url.pathname === list) return route.fulfill({json:collection(url,received ? [row] : [])});
    if (url.pathname === list+'/7/ho-so') return route.fulfill({json:{...row, minutes:reviewPdf,
      summary: { ...summaryPdf, sha256:'b'.repeat(64),allowedActions:['viewAttachment']},
      signedCount:5,expectedSignedCount:5,allowedActions:['review']}});
    if (url.pathname === list+'/7/phieu') return route.fulfill({json:collection(url,[],[],{roundId:OPEN_ROUND_ID})});
    if (url.pathname === list+'/7/pdf/minutes') return route.fulfill({contentType:'application/pdf',
      headers:{'Content-Disposition':'attachment; filename="minutes.pdf"'},body:bytes});
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=ban-giao');
  await page.getByText('Chưa có hồ sơ lớp',{exact:true}).waitFor();
  assert.equal(await page.getByRole('table').count(),0);
  received = true;
  await button(page,'Làm mới').click();
  await page.getByText(/Chưa tải được thông tin Khoa/).waitFor();
  await button(page,'Rà soát hồ sơ').click();
  await page.getByText(/chưa xác minh được tính toàn vẹn/).waitFor();
  assert.equal(await page.getByRole('button',{name:/Tải PDF/}).count(),0);
  assert.equal(await page.getByRole('img',{name:'Đã mở'}).count(),0);
  await button(page,'Biên bản').click();
  await page.locator('canvas[data-rendered-file="21"]').waitFor();
  const download = page.waitForEvent('download');
  await button(page,'Tải PDF').click();
  assert.equal((await download).suggestedFilename(),'minutes.pdf');
  await button(page,'Đối chiếu điểm').click();
  await page.getByText('Không có sinh viên phù hợp.').waitFor();
  assert.equal(await button(page,'Xem hồ sơ đã ký').count(),0);
  await button(page,'Bảng tổng hợp').click();
  await button(page,'Xác nhận hồ sơ').waitFor();
  await button(page,'Danh sách hồ sơ').click();
  await button(page,'Rà soát hồ sơ').waitFor();
  assert.equal(await button(page,'Điểm và lịch sử').count(),0);
  assert.equal(state.writes.length,0);
});

test('HSL · mất phản hồi ghi và lỗi đọc lại chỉ cho thử GET, không tự chuyển lớp', async t => {
  const state = scenario();
  state.permission = 'drl.record.review';
  const fallback = state.handleApi;
  const list = base + '/' + OPEN_ROUND_ID + '/lop';
  const rows = ['7','8'].map(id => ({
    roundId:OPEN_ROUND_ID,classRoundId:id,classCode:'23A'+id,className:'23A'+id,
    facultySignedAt:'2026-12-22T10:00:00Z',confirmedAt:null,confirmerId:null,allowedActions:[],
  }));
  let writes = 0, reads = 0;
  state.handleApi = async (route,url) => {
    if (url.pathname === list) return route.fulfill({json:collection(url,rows)});
    if (url.pathname === list+'/7/ho-so') {
      if (++reads === 2) return problem(route,503,'DEPENDENCY_UNAVAILABLE');
      return route.fulfill({json:{...rows[0],minutes:reviewPdf,summary: summaryPdf,
        signedCount:5,expectedSignedCount:5,allowedActions:writes ? [] : ['review']}});
    }
    if (url.pathname === list+'/7/xac-nhan') {
      writes++;
      rows[0].confirmedAt = '2026-12-23T10:00:00Z';
      rows[0].confirmerId = '301';
      return problem(route,503,'DEPENDENCY_UNAVAILABLE');
    }
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=ban-giao');
  await button(page,'Rà soát hồ sơ').first().click();
  await button(page,'Xác nhận hồ sơ').click();
  await button(page,'Thử lại').waitFor();
  assert.equal(await button(page,'Xác nhận hồ sơ').count(),0);
  await button(page,'Thử lại').click();
  await page.getByRole('region',{name:'Hồ sơ lớp 23A7'}).getByText(/CTSV đã xác nhận lúc/).waitFor();
  await button(page,'Danh sách hồ sơ').click();
  await page.getByText('1 chờ xác nhận',{exact:true}).waitFor();
  await page.getByRole('rowheader',{name:'23A8'}).waitFor();
  assert.equal(writes,1);
  assert.equal(reads,3);
  assert.equal(state.reads.some(url => url.pathname.endsWith('/tien-do')),false);
});

test('HSL · toàn bộ đã xác nhận, quay lại danh sách và giữ luồng chỉ đọc sau công bố', async t => {
  const state = scenario();
  state.permission = 'drl.record.review';
  const fallback = state.handleApi;
  const row = {classRoundId:'7',classCode:'23A',className:'23A',facultySignedAt:'2026-12-22T10:00:00Z',
    confirmedAt:'2026-12-23T10:00:00Z',confirmerId:'301',allowedActions:[]};
  state.handleApi = async (route,url) => {
    for (const roundId of [OPEN_ROUND_ID,PUBLISHED_ROUND_ID]) {
      const list = base + '/' + roundId + '/lop';
      if (url.pathname === list) {
        assert.equal(url.searchParams.get('size'),'100');
        return route.fulfill({json:collection(url,[{...row,roundId}])});
      }
      if (url.pathname === list+'/7/ho-so') return route.fulfill({json:{...row,roundId,minutes:reviewPdf,
        summary: summaryPdf,signedCount:5,expectedSignedCount:5}});
    }
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=ban-giao');
  await page.getByText('1 đã xác nhận',{exact:true}).waitFor();
  await button(page,'Xem hồ sơ').click();
  await page.getByText(/CTSV đã xác nhận lúc/).waitFor();
  assert.equal(await button(page,'Xác nhận hồ sơ').count(),0);
  await button(page,'Danh sách hồ sơ').click();
  await page.goto(harness.origin + path + '?roundId=' + PUBLISHED_ROUND_ID + '&tab=ban-giao');
  await button(page,'Xem hồ sơ').click();
  const dialog = page.getByRole('region',{name:'Hồ sơ lớp 23A'});
  await dialog.locator('canvas[data-rendered-file="22"][data-rendered-page="1"]').waitFor();
  assert.equal(await button(dialog,'Xác nhận hồ sơ').count(),0);
  await button(dialog,'Danh sách hồ sơ').click();
  assert.equal(state.writes.length,0);
});
