import assert from 'node:assert/strict';
import { test } from 'node:test';
import { checkViewports, button, collection } from '../drl-browser.mjs';
import { OPEN_ROUND_ID, PUBLISHED_ROUND_ID } from '../round-fixtures.mjs';
import { summaryPdf, scenario, session, specialist, harness, base, snapshot, reviewPdf } from './scenario.mjs';

test('DRL-117 · thống kê đã công bố và tiến độ chỉ đọc trên ba kích thước', async t => {
  const state = scenario();
  state.permission = 'drl.round.read';
  const fallback = state.handleApi;
  const terms = '/api/ctsv/drl/quan-ly/ket-qua/hoc-ky';
  const root = base + '/' + OPEN_ROUND_ID;
  const distribution = ['Kém', 'Yếu', 'Trung bình', 'Khá', 'Tốt', 'Xuất sắc'].map((label, index) => ({
    label, count: index === 0 || index === 3 ? 1 : 0, denominator: 2,
    percentage: index === 0 || index === 3 ? '50.0' : '0.0', roundingNote: 'HALF_UP một chữ số',
  }));
  state.handleApi = async (route, url) => {
    const path = url.pathname;
    if (path === terms) return route.fulfill({ json: collection(url, [{
      semesterId: '7', semesterCode: '2510', semesterName: 'Học kỳ 2510', allowedActions: [],
    }]) });
    const group = {facultyId:'4',classId:null,total:2,distribution};
    if (path === terms + '/7/thong-ke') return route.fulfill({json:{semesterId:'7',semesterTotal:2,scopeTotal:2,
      catalog:[{classRoundId:'7',classId:'3',classCode:'23A',className:'23A',facultyId:'4',
        facultyName:'Khoa thử nghiệm',roundId:OPEN_ROUND_ID,roundCode:'TEST',roundName:'Đợt 1'}],
      distribution,faculties:[group],classes:[{...group,classId:'3'}],allowedActions:[]}});
    if (path === terms + '/7') return route.fulfill({ json: collection(url, [{
      roundId: OPEN_ROUND_ID, classRoundId: '7', classCode: '23A', studentCode: 'SV01', studentName: 'Demo',
      studentId: '8', finalScore: '0.0', finalRating: 'Kém', published: true, allowedActions: [],
    }, {
      roundId: OPEN_ROUND_ID, classRoundId: '7', classCode: '23A', studentCode: 'SV02', studentName: 'Lịch sử',
      studentId: '10', finalScore: '71.5', finalRating: 'Khá', published: true, allowedActions: [],
    }].filter(row=>url.searchParams.has('keyword') ? row.studentCode===url.searchParams.get('keyword')
      : !url.searchParams.has('rating') || row.finalRating===url.searchParams.get('rating')), [], { semesterId: '7', distribution,
      semesterTotal:2, classes:[{classRoundId:'7',classId:'3',classCode:'23A',className:'23A',facultyId:'4',
        facultyName:'Khoa thử nghiệm',roundId:OPEN_ROUND_ID,roundCode:'TEST',roundName:'Đợt 1'}] }) });
    if (path === root + '/cong-bo') return route.fulfill({ json: { roundId: OPEN_ROUND_ID, published: false,
      classCount: 1, sentCount: 0, signedCount: 0, confirmedCount: 0, facultyCount: 1, completedFacultyCount: 0,
      ballotCount: 2, validResultCount: 0, allowedActions: [] } });
    if (path === root + '/tien-do') {
      const totals = { studentCount: 2, selfConfirmedCount: 1, classScoredCount: 0, signedCount: 0, lockedClassCount: 0, confirmedClassCount: 0 };
      return route.fulfill({ json: collection(url, [{ ...totals, roundId: OPEN_ROUND_ID, roundCode: 'TEST',
        facultyRoundId: '4', facultyName: 'Khoa thử nghiệm', classRoundId: '7', classCode: '23A',
        locked: false, submittedAt: null, facultySignedAt: null, confirmedAt: null, allowedActions: [],
      }], [], totals) });
    }
    return fallback(route, url);
  };
  const page = await session(t, state, '?roundId=' + OPEN_ROUND_ID + '&tab=cong-bo');
  await button(page, 'Khoa thử nghiệm').click();
  await button(page, '23A').click();
  await page.keyboard.press('Escape');
  await button(page, 'Xóa bộ lọc').waitFor();
  assert.equal(await button(page, 'Xem điểm').count(), 0);
  assert.equal(await button(page, 'Công bố kết quả').count(), 0);
  await page.goto(harness.origin + '/quan-ly/drl/ket-qua');
  const chart = page.getByRole('group',{name:'Phân bố xếp loại'});
  await chart.waitFor({timeout:6000});
  assert.equal(await chart.locator('strong').count(),6);
  assert.equal(await page.getByRole('tab').count(),0);
  assert.equal(await page.getByRole('table',{name:'Kết quả rèn luyện'}).count(),0);
  await checkViewports(page, ({ width }) => snapshot(page, 'semester-statistics', width));
  await button(page,'Khoa thử nghiệm').click();
  await button(page,'Xem chi tiết 23A').click();
  const results = page.getByRole('table', { name: 'Kết quả rèn luyện' });
  await results.waitFor({timeout:4500});
  assert.deepEqual(await results.getByRole('columnheader').allTextContents(), ['Sinh viên','Điểm cuối','Xếp loại']);
  assert.deepEqual(await results.locator('tbody tr').first().locator('th, td').allTextContents(), ['DemoSV01','0,0','Kém']);
  assert.deepEqual(await results.locator('tbody tr').last().locator('th, td').allTextContents(), ['Lịch sửSV02','71,5','Khá']);
  assert.equal(await results.getByRole('button').count(), 0);
  await checkViewports(page, ({ width }) => snapshot(page, 'semester-class', width));
  await page.keyboard.press('Escape');
  await button(page,'Xem chi tiết 23A').waitFor();
});

for (const deputy of [false,true]) test(deputy ? 'PTP · kết quả, hồ sơ và thống kê sau công bố' :
  'CB · bốn tab, điểm chính thức theo đợt và hồ sơ chỉ đọc', async t => {
  const state = scenario();
  if (deputy) state.permission = 'drl.round.read';
  state.permissions = deputy ? ['drl.round.read','drl.round.approve'] : specialist;
  const roundId = PUBLISHED_ROUND_ID;
  const root = base + '/' + roundId;
  const detail = state.rounds.get(roundId).detail;
  detail.publishedAt = '2025-12-21T03:00:00Z';
  detail.scope = { studentCount:2,classCount:2,facultyCount:2,missingCount:0 };
  const classes = [1,2].map(i=>({classRoundId:String(i),classCode:'102'+i,className:'21T'+i,
    facultyName:i===1?'Công nghệ thông tin':'Điện',facultyRoundId:String(i)}));
  const scores = classes.map((c,i)=>({classRoundId:c.classRoundId,ballotId:String(i+10),studentId:String(i+1),
    studentName:i?'Trần Thị Bích':'Nguyễn Văn An',studentCode:'001'+i, classTotal:'80.0',lockedClassTotal:'80.0',
    lockedClassScoreSource:'LT_CHAM',classRating:'Tốt',officeTotal:i?null:'0.0',finalScore:i?'80.0':'0.0',
    finalRating:i?'Tốt':'Kém',published:true,allowedActions:[]}));
  const stamp = '2025-12-20T12:00:00Z';
  const rows = classes.map(c=>({...c,roundId,roundCode:detail.roundCode,facultySignedAt:stamp,confirmedAt:stamp,
    confirmerId:'301',allowedActions:[],submittedAt:stamp,advisorConfirmedAt:stamp,advisorConfirmed:true,
    locked:true,signedCount:5,studentCount:1,selfConfirmedCount:1,classScoredCount:1}));
  const fallback=state.handleApi;
  state.handleApi=async(route,url)=>{
    assert.equal(route.request().method(),'GET');
    if(url.pathname===root+'/phieu-dieu-chinh') {
      const q=url.searchParams.get('keyword');
      return route.fulfill({json:collection(url,scores.filter(s=>!q||s.studentCode===q),[],
        {roundId,eligibleCount:2,adjustedCount:1,maxScore:'100.00',published:true,classes})});
    }
    if(url.pathname===root+'/lop') return route.fulfill({json:collection(url,rows)});
    if(url.pathname===root+'/tien-do') return route.fulfill({json:collection(url,rows,[],
      {roundId,studentCount:2,selfConfirmedCount:2,classScoredCount:2,signedCount:10,lockedClassCount:2,confirmedClassCount:2})});
    if(url.pathname===root+'/lop/1/ho-so') return route.fulfill({json:{...rows[0],minutes:reviewPdf,
      summary: summaryPdf,signedCount:5,expectedSignedCount:5}});
    return fallback(route,url);
  };
  const page=await session(t,state,'?roundId='+roundId,{width:1366,height:768});
  const table=page.getByRole('table',{name:'Điểm sinh viên'});
  await table.waitFor({timeout:6000});
  assert.deepEqual(await page.getByRole('tab').allTextContents(),deputy ? ['Kết quả đợt','Hồ sơ lớp','Phân công'] :
    ['Kết quả đợt','Hồ sơ lớp','Phân công','Thông tin đợt']);
  if (deputy) {
    assert.equal(await page.getByRole('link',{name:'Xem thống kê',exact:true}).getAttribute('href'),
      '/quan-ly/drl/ket-qua?semesterId='+detail.semesterId+'&roundId='+roundId);
    assert.equal(await button(page,'Duyệt và công bố').count(),0);
  }
  assert.equal(await table.locator('[aria-sort],thead button').count(),0);
  assert.equal(await table.locator('thead th').nth(1).evaluate(el=>getComputedStyle(el).borderInlineStartWidth),'1px');
  assert.equal(await button(table,'Điều chỉnh').count(),0);
  await table.getByText('0,0 · Kém').waitFor();
  for (const [width,height] of [[1920,1080],[960,540],[390,844],[1366,768]]) {
    await page.setViewportSize({width,height});
    const line = await table.locator('tbody tr').first().locator('th,td').nth(1)
      .evaluate(el=>getComputedStyle(el).borderInlineStartWidth);
    assert.equal(line,width<=760?'0px':'1px');
    await snapshot(page,deputy?'deputy-results':'published-results',width);
  }
  const search=page.getByRole('searchbox',{name:'Tìm MSSV, họ tên'});
  await search.fill('0010');
  await search.press('Enter');
  await page.getByText('Tìm thấy 1 sinh viên trong toàn đợt').waitFor();
  await page.getByRole('tab',{name:'Hồ sơ lớp'}).click();
  await button(page,'Công nghệ thông tin').click({timeout:5000});
  assert.equal(await page.getByRole('combobox',{name:'Tình trạng hồ sơ'}).count(),0);
  await button(page,'Xem hồ sơ').click();
  await page.getByText('Quá trình đánh giá').click();
  await page.getByText(/SV xác nhận · 1\/1/).waitFor();
  assert.equal(await button(page,'Xác nhận hồ sơ').count(),0);
  await button(page,'Danh sách hồ sơ').click();
  if (deputy) {
    await button(page,'Thông tin đợt').click();
    await page.getByRole('dialog').getByText(/Lịch đánh giá/).waitFor();
    await page.keyboard.press('Escape');
  } else {
    await page.getByRole('tab',{name:'Thông tin đợt'}).click();
    assert.equal(await page.locator('form time').count(),4);
  }
  await page.getByRole('tab',{name:'Kết quả đợt'}).click();
  await table.waitFor();
  assert.equal(await search.inputValue(),'0010');
  assert.equal(state.writes.length,0);
});

test('KQ · 14.000 SV, lọc năm học, học kỳ, đợt và xem chi tiết lớp',async t=>{
  const state=scenario();
  state.permissions=specialist;
  const terms='/api/ctsv/drl/quan-ly/ket-qua/hoc-ky';
  const labels=['Kém','Yếu','Trung bình','Khá','Tốt','Xuất sắc'];
  const units=['Công nghệ thông tin','Cơ khí','Điện','Xây dựng','Hóa, Môi trường và Khoa học sự sống',
    'Điện tử và Trí tuệ nhân tạo','Kiến trúc','Quản lý dự án và Công nghiệp','Cơ khí Giao thông và Năng lượng'];
  const classes=Array.from({length:398},(_,i)=>{
    const id=i%396, round=i<396?1:i-394;
    return {classRoundId:String(i+1),classId:String(id+1),className:'22TCLC'+(id+1),classCode:'C'+id,
      facultyId:String(id%9+1),facultyName:'K. '+units[id%9],roundId:String(round),
      roundCode:'DRL-2520-0'+round,roundName:'Đợt '+round};
  });
  const students=Array.from({length:14000},(_,i)=>{
    const c=classes[i%398], score=[30,45,55,72,85,92][i%20<1?0:i%20<2?1:i%20<4?2:i%20<10?3:i%20<17?4:5];
    return {roundId:c.roundId,classRoundId:c.classRoundId,classCode:c.classCode,studentCode:String(102220001+i),
      studentId:String(i+1),studentName:['Nguyễn Văn An','Trần Thị Bình','Lê Văn Minh','Lý Thu Hà'][i%4],
      finalScore:score+'.0',finalRating:labels[[30,45,55,72,85,92].indexOf(score)],published:true,allowedActions:[]};
  });
  function distribution(rows){
    return labels.map(label=>{
      const count=rows.filter(s=>s.finalRating===label).length;
      return {label,count,denominator:rows.length,percentage:(count*100/rows.length).toFixed(1),roundingNote:'HALF_UP'};
    });
  }
  function groups(key,students){
    const map=new Map();
    for(const s of students){
      const c=classes[Number(s.classRoundId)-1];
      if(!map.has(c[key])) map.set(c[key],{facultyId:c.facultyId,classId:key==='classId'?c.classId:null,rows:[]});
      map.get(c[key]).rows.push(s);
    }
    return [...map.values()].map(({rows,...group})=>({...group,total:rows.length,distribution:distribution(rows)}));
  }
  const meta={semesterTotal:14000,distribution:distribution(students)};
  const fallback=state.handleApi;
  let studentReads=0;
  state.handleApi=async(route,url)=>{
    const path=url.pathname;
    if(!path.startsWith(terms)) return fallback(route,url);
    assert.equal(route.request().method(),'GET');
    if(path===terms) return route.fulfill({json:collection(url,['2520','2510','2420'].map(semesterCode=>({
      semesterCode,semesterId:semesterCode,semesterName:semesterCode,allowedActions:[]})))});
    const semesterId=path.split('/')[7];
    if(path.endsWith('/thong-ke')){
      const roundId=url.searchParams.get('roundId');
      const rows=students.filter(s=>!roundId || s.roundId===roundId);
      return route.fulfill({json:{...meta,semesterId,roundId,scopeTotal:rows.length,catalog:classes,
        distribution:distribution(rows),allowedActions:[],faculties:groups('facultyId',rows),classes:groups('classId',rows)}});
    }
    studentReads++;
    const q=url.searchParams;
    assert.ok(q.get('facultyId') && q.get('classId'));
    const rows=students.filter(s=>{
      const c=classes[Number(s.classRoundId)-1];
      return c.classId===q.get('classId') && c.facultyId===q.get('facultyId') && (!q.has('roundId')||c.roundId===q.get('roundId'));
    });
    return route.fulfill({json:collection(url,rows,[],{...meta,semesterId,classes})});
  };
  const page=await session(t,state,'',{width:1366,height:768});
  await page.getByRole('heading',{name:'Đợt đánh giá',exact:true}).waitFor({timeout:8000});
  await page.goto(harness.origin+'/quan-ly/drl/ket-qua?semesterId=2520');
  const stats=page.getByRole('table',{name:'Thống kê theo đơn vị'});
  await stats.waitFor({timeout:8000});
  assert.equal(await stats.locator('tbody tr').count(),9);
  assert.equal(await stats.locator('thead button').count(),0);
  assert.equal(studentReads,0);
  await snapshot(page,'semester-statistics',1366);
  await page.getByRole('combobox',{name:'Hiển thị thống kê'}).selectOption('ratio');
  assert.match(await stats.locator('tbody td').nth(1).innerText(),/%/);
  const round=page.getByRole('combobox',{name:'Đợt đánh giá'});
  await round.selectOption('3');
  await stats.waitFor({timeout:5000});
  assert.equal(await stats.locator('tbody tr').count(),1);
  await page.getByText(/35 sinh viên · 1 lớp/).waitFor({timeout:3000});
  await button(page,'K. Cơ khí').click();
  assert.equal(studentReads,0);
  await button(page,'Xem chi tiết 22TCLC2').click();
  const results=page.getByRole('table',{name:'Kết quả rèn luyện'});
  await results.waitFor({timeout:5000});
  assert.equal(await results.locator('tbody tr').count(),35);
  await snapshot(page,'semester-class',1366);
  await page.keyboard.press('Escape');
  await button(page,'Xem chi tiết 22TCLC2').waitFor();
  await page.getByRole('combobox',{name:'Học kỳ',exact:true}).selectOption('2510');
  await stats.waitFor({timeout:5000});
  assert.ok(page.url().includes('semesterId=2510'));
  assert.equal(await round.inputValue(),'');
  await page.getByRole('combobox',{name:'Năm học'}).selectOption('2024–2025');
  await stats.waitFor({timeout:5000});
  assert.ok(page.url().includes('semesterId=2420'));
  await button(page,'Theo lớp').click();
  await page.getByRole('searchbox',{name:'Tìm mã lớp, tên lớp'}).fill('22TCLC396');
  assert.equal(await stats.locator('tbody tr').count(),1);
  assert.equal(state.writes.length,0);
});
