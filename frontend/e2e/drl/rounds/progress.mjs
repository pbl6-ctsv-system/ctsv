import assert from 'node:assert/strict';
import { test } from 'node:test';
import { checkViewports, button, collection, problem } from '../drl-browser.mjs';
import { DRAFT_ROUND_ID, OPEN_ROUND_ID, makeOverview } from '../round-fixtures.mjs';
import { summaryPdf, scenario, session, specialist, harness, base, path, snapshot, reviewPdf, lookupMeta } from './scenario.mjs';

test('TD · tải đồng bộ, mở đúng hồ sơ và giữ bộ lọc khi quay về', async t => {
  const state = scenario();
  state.permissions = specialist;
  const root = base + '/' + OPEN_ROUND_ID;
  const fallback = state.handleApi;
  const rows = Array.from({length:250}, (_,i) => ({
    roundId: OPEN_ROUND_ID, classRoundId: String(i+7), classCode: '23T'+i, className: 'Lớp 23T'+i,
    facultySignedAt: '2026-05-15T07:00:00Z', allowedActions: [],
    confirmedAt: i < 200 ? '2026-05-16T07:00:00Z' : null, confirmerId: i < 200 ? '301' : null,
  }));
  let corrupt = false;
  const requests = [];
  state.handleApi = async (route,url) => {
    requests.push(url.pathname);
    if (url.pathname === root + '/lop') return route.fulfill({json: collection(url,rows)});
    if (url.pathname === root + '/lop/207/ho-so') {
      return route.fulfill({ json: { ...rows[200], minutes: reviewPdf, summary: summaryPdf,
        signedCount:5, expectedSignedCount:5, allowedActions:['review'] } });
    }
    if (corrupt && url.pathname === root + '/tien-do' && url.searchParams.get('page') === '2') {
      return problem(route,503,'DEPENDENCY_UNAVAILABLE');
    }
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID+'&tab=cong-bo',{width:1366,height:768});
  await button(page,'Xem hồ sơ lớp').waitFor();
  const calls = endpoint => requests.filter(path => path === root + endpoint).length;
  assert.equal(calls('/tien-do'),4);
  assert.equal(calls('/cong-bo'),1);
  await snapshot(page,'specialist-progress',1366);
  await button(page,'Theo lớp').click();
  await page.getByText('396 lớp · 14.000 sinh viên',{exact:true}).waitFor();
  await button(page,'Khoa').click();
  await page.getByRole('checkbox',{name:'Cơ khí', exact:true}).check();
  await page.getByRole('checkbox',{name:'Kiến trúc', exact:true}).check();
  await page.keyboard.press('Escape');
  await page.getByText('88 lớp · 3.124 sinh viên',{exact:true}).waitFor();
  await button(page,'Xóa bộ lọc').click();
  await button(page,'Theo Khoa').click();
  assert.equal(calls('/tien-do'),4);
  await button(page,'Xem hồ sơ lớp').click();
  await page.getByText('50 chờ xác nhận',{exact:true}).waitFor();
  assert.equal(await page.getByRole('combobox',{name:'Tình trạng hồ sơ'}).inputValue(),'waiting');
  await page.getByRole('combobox',{name:'Khoa',exact:true}).selectOption({label:'Điện tử và Viễn thông'});
  await page.getByRole('searchbox',{name:'Tìm mã lớp, tên lớp'}).fill('23T249');
  await page.getByRole('rowheader',{name:/23T249/}).waitFor();
  assert.equal(await page.getByRole('rowheader',{name:/23T199/}).count(),0);
  assert.equal(await page.getByRole('group',{name:'Trạng thái hồ sơ'}).count(),0);
  await page.getByRole('tab',{name:'Tiến độ'}).click();
  await button(page,'Theo lớp').click();
  await page.getByRole('combobox',{name:'Tình trạng',exact:true}).selectOption('pending');
  const search = page.getByRole('searchbox',{name:'Tìm mã, tên lớp'});
  await search.fill('23T200');
  await button(page,'23T200').click();
  assert.equal(calls('/tien-do'),8);
  assert.equal(calls('/lop/207/ho-so'),0);
  await button(page,'Mở hồ sơ lớp').click();
  const modal = page.getByRole('region',{name:'Hồ sơ lớp 23T200'});
  await button(modal,'Xác nhận hồ sơ').waitFor();
  await button(modal,'Quay lại Tiến độ').click();
  await button(page,'23T200').waitFor();
  assert.equal(await search.inputValue(),'23T200');
  assert.equal(await page.getByRole('combobox',{name:'Tình trạng'}).inputValue(),'pending');
  corrupt = true;
  await button(page,'Làm mới').click();
  await button(page,'Thử lại').waitFor();
  assert.equal(await button(page,'23T200').count(),0);
  corrupt = false;
  await button(page,'Thử lại').click();
  await button(page,'23T200').waitFor();
  assert.equal(calls('/cong-bo'),5);
  assert.equal(state.writes.length,0);
});

test('PTP · kiểm tra điều kiện và phạm vi 396 lớp trên ba kích thước', async t => {
  const state = scenario();
  state.permission = 'drl.round.read';
  state.permissions = [state.permission,'drl.round.approve'];
  state.rounds.get(OPEN_ROUND_ID).detail.totals = {studentCount:14000,classCount:396,facultyCount:9};
  const page = await session(t,state,'?roundId='+OPEN_ROUND_ID);
  await button(page,'Theo lớp').waitFor();
  assert.deepEqual(await page.getByRole('tab').allTextContents(),['Tiến độ','Danh sách xét','Phân công','Hồ sơ lớp','Rà soát điểm']);
  await button(page,'Xem hồ sơ lớp').waitFor();
  assert.equal(await button(page,'Duyệt và công bố').count(),0);
  await checkViewports(page, async viewport => {
    await snapshot(page,'deputy-progress',viewport.width);
    assert.ok(await page.locator('ol[aria-label="Tiến độ đánh giá"] li').evaluateAll(items =>
      items.length === 7 && items.every(item => item.querySelector('strong').offsetWidth <= item.clientWidth + 1)));
  });
  assert.equal(await page.locator('ol[aria-label="Tiến độ đánh giá"] button').count(),0);
  await button(page,'Điều kiện công bố').click();
  await button(page.getByRole('dialog'),'Xem 196 lớp').click();
  await page.getByText(/^196 lớp ·/).waitFor();
  await button(page,'Xóa bộ lọc').click();
  await button(page,'23A').click();
  await button(page,'Mở hồ sơ lớp').waitFor();
  await button(page,'Xem bảng điểm lớp').waitFor();
  await button(page,'Xem phân công').waitFor();
  await page.keyboard.press('Escape');
  await button(page,'Thông tin đợt').click();
  await page.getByRole('dialog').getByText(/Lịch đánh giá/).waitFor();
  assert.equal(await page.getByRole('dialog').locator('input').count(),0);
  await page.goto(harness.origin+path+'?roundId='+DRAFT_ROUND_ID);
  await page.getByRole('heading',{name:state.rounds.get(DRAFT_ROUND_ID).detail.title}).waitFor();
  assert.deepEqual(await page.getByRole('tab').allTextContents(),['Danh sách xét','Phân công']);
  assert.equal(await button(page,'Kiểm tra và mở đợt').count(),0);
  assert.equal(state.writes.length,0);
});

test('PTP · xem lớp ngay sau Khoa ký, chuyển từ Tiến độ sang điểm và quay lại',async t=>{
  const state=scenario();
  state.permission='drl.round.read';
  state.permissions=[state.permission,'drl.round.approve'];
  const root=base+'/'+OPEN_ROUND_ID;
  const fallback=state.handleApi;
  const group={classRoundId:'7',classCode:'23A',className:'Lớp 23A'};
  const score={classRoundId:'7',ballotId:'81',studentId:'19',studentCode:'SV01',studentName:'Sinh viên thử nghiệm',
    classTotal:'80.0',lockedClassTotal:'80.0',lockedClassScoreSource:'LT_CHAM',classRating:'Tốt',officeTotal:null,
    finalScore:'80.0',finalRating:'Tốt',published:false,allowedActions:[]};
  const rows=[group,{classRoundId:'207',classCode:'23T200',className:'Lớp 23T200'}].map(item=>({...item,
    roundId:OPEN_ROUND_ID,facultySignedAt:'2026-12-23T08:00:00Z',confirmedAt:'2026-12-23T09:00:00Z',
    confirmerId:'4',allowedActions:[]}));
  rows[1].confirmedAt=null; rows[1].confirmerId=null;
  const filters=[];
  state.handleApi=async(route,url)=>{
    assert.equal(route.request().method(),'GET');
    if(url.pathname===root+'/lop') return route.fulfill({json:collection(url,rows)});
    if(url.pathname===root+'/lop/207/ho-so') return route.fulfill({json:{...rows[1],minutes:reviewPdf,
      summary: summaryPdf,signedCount:5,expectedSignedCount:5,allowedActions:[]}});
    if(url.pathname===root+'/phieu-dieu-chinh'){
      filters.push(url.searchParams);
      return route.fulfill({json:collection(url,url.searchParams.has('adjusted')?[]:[score],[],lookupMeta(group,score))});
    }
    return fallback(route,url);
  };
  const page=await session(t,state,'?roundId='+OPEN_ROUND_ID,{width:1366,height:768});
  await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
  await button(page,'Hóa').click();
  await page.getByText('Lớp 23T200',{exact:true}).first().waitFor();
  assert.equal(await button(page,'Xem hồ sơ').count(),1);
  await page.getByRole('combobox',{name:'Tình trạng hồ sơ'}).selectOption('waiting');
  await page.getByRole('cell',{name:'Chờ xác nhận'}).waitFor();
  assert.equal(await button(page,'Rà soát hồ sơ').count(),0);
  await button(page,'Xem hồ sơ').click();
  await page.getByRole('region',{name:'Hồ sơ lớp 23T200'}).getByText('Chờ xác nhận').waitFor();
  await page.locator('canvas[data-rendered-file="22"][data-rendered-page="1"]').waitFor();
  await button(page,'Biên bản').click();
  await page.locator('canvas[data-rendered-file="21"]').waitFor();
  assert.equal(await button(page,'Xác nhận hồ sơ').count(),0);
  await button(page,'Danh sách hồ sơ').click();
  await page.getByRole('tab',{name:'Rà soát điểm'}).click();
  await button(page,'Xem phiếu').waitFor();
  assert.equal(filters[0].has('adjusted'),false);
  assert.equal(filters.at(-1).has('adjusted'),false);
  await page.getByRole('tab',{name:'Tiến độ'}).click();
  await button(page,'Công nghệ thông tin').click();
  await button(page,'23A').click();
  await button(page,'Xem bảng điểm lớp').click();
  await button(page,'Xem phiếu').waitFor();
  assert.equal(filters.at(-1).get('classRoundId'),'7');
  assert.equal(await button(page,'Điều chỉnh').count(),0);
  await button(page,'Quay lại Tiến độ').click();
  await button(page,'23A').waitFor();
  assert.equal(state.writes.length,0);
});

test('PTP · chỉ đọc danh sách đã lưu và phân công, không truy vấn nguồn hoặc hạn riêng', async t => {
  const state = scenario();
  state.permission = 'drl.round.read';
  state.permissions = [state.permission,'drl.round.approve'];
  const fallback = state.handleApi;
  const round = state.rounds.get(OPEN_ROUND_ID).detail;
  const root = base + '/' + round.roundId;
  round.totals = {studentCount:1,classCount:1,facultyCount:1};
  const overview = makeOverview({...round,scope:round.totals});
  const group = {evaluationClassId:'301',evaluationClassName:'22T_DT1',facultyId:'101',facultyName:'Công nghệ thông tin',
    classType:null,cohortId:null,cohortCode:null,curriculumType:'CN',studentIds:['101'],ballotIds:['501']};
  const calls = [];
  state.handleApi = async (route,url) => {
    assert.equal(route.request().method(),'GET');
    calls.push(url.pathname);
    if (url.pathname === root+'/phan-cong') return route.fulfill({json:JSON.parse(JSON.stringify(overview,
      (key,value) => key === 'allowedActions' ? [] : value))});
    if (url.pathname === root+'/danh-sach-xet/tong-hop') return route.fulfill({json:{roundId:round.roundId,groups:[group]}});
    return fallback(route,url);
  };
  const page = await session(t,state,'?roundId='+round.roundId+'&tab=danh-sach-xet',{width:1366,height:768});
  await page.getByRole('searchbox',{name:'Tìm MSSV, họ tên'}).waitFor();
  assert.equal(await page.getByRole('button',{name:/Gia hạn|Bổ sung sinh viên|Điều chỉnh danh sách/}).count(),0);
  await page.getByRole('tab',{name:'Phân công'}).click();
  await page.getByRole('button',{name:/^Khoa Công nghệ thông tin/}).click();
  await page.getByText('Nguyễn An',{exact:true}).first().waitFor();
  assert.equal(await page.getByRole('button',{name:/Nguyễn An|Trần Văn Linh|Lê Nguyễn Nam/}).count(),0);
  assert.equal(calls.some(url=>/ung-vien|tong-hop-lop|han-tu-danh-gia/.test(url)),false);
  assert.equal(state.writes.length,0);
});
