import AxeBuilder from '@axe-core/playwright';
import { join } from 'node:path';
import assert from 'node:assert/strict';
import { chromium } from 'playwright-core';
import { createAdminFixtures, registerAdminStubRoutes } from './authz-admin-stub.mjs';
import { fixture, install } from './sync-admin-stub.mjs';

const origin = process.env.CTSV_FRONTEND_ORIGIN ?? 'http://127.0.0.1:5198';
const screen = '/quan-tri/dong-bo';
const browser = await chromium.launch({channel:'chrome'});
let count=0;
const shcnStub = {
  onRequest: ({ pathname }) => pathname === '/api/shcn/lich-cua-toi/quyen' ? { json: { xemLich: false } } : null,
};
async function scenario(name, test, width=1920, height=1080, admin=true) {
  if (process.argv[2] && !name.includes(process.argv[2])) return;
  const context=await browser.newContext({viewport:{width,height},timezoneId:'Asia/Ho_Chi_Minh'});
  const page=await context.newPage();
  const state={data:fixture(),requests:[],posts:[]};
  const errors=[];
  page.on('pageerror', e=>errors.push(e.message));
  page.setDefaultTimeout(4500);
  const profile=await registerAdminStubRoutes({page,fixtures:createAdminFixtures(),isAdmin:admin,hooks:shcnStub,recordedRequests:[]});
  await install(page,state);
  try {
    await page.goto(origin);
    await page.getByLabel('Tên đăng nhập',{exact:true}).fill(profile.username);
    await page.getByLabel('Mật khẩu',{exact:true}).fill('synthetic-pass');
    await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();
    await page.getByRole('heading',{name:'Tổng quan',exact:true}).waitFor();
    assert.equal(state.requests.length,0);
    await test(page,state);
    assert.deepEqual(errors,[]);
    console.log('PASS',name);
    count++;
  } catch (error) {
    console.error('FAIL',name,errors, (await page.locator('body').innerText()).slice(0,450));
    throw error;
  } finally { await context.close(); }
}
const openPage = async p => {
  await p.goto(origin+screen);
  await p.getByRole('tab',{name:/Tài nguyên/}).waitFor();
};
const button = (p,name)=>p.getByRole('button',{name,exact:true});
async function shot(page,name) {
  const directory=process.env.SYNC_SCREENSHOT_DIR;
  await page.evaluate(()=>document.fonts.ready);
  if(directory) await page.screenshot({path:join(directory,name+'.png'),animations:'disabled'});
  assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth),0,name);
}
async function scan(page, scope) {
  const audit = new AxeBuilder({page}).withTags(['wcag2a','wcag2aa','wcag21a','wcag21aa','wcag22aa']);
  return (await (scope ? audit.include(scope) : audit).analyze()).violations;
}
async function axe(page,name) {
  const violations=await scan(page,'[data-workspace="sync-admin"]');
  if(violations.length) console.error(name,JSON.stringify(violations.map(v=>[v.id,v.nodes.length,v.nodes[0].target,v.nodes[0].failureSummary])));
  assert.deepEqual(violations.map(v=>v.id),[]);
}
try {
  await scenario('overview and domains',async(p,s)=>{
    await openPage(p);
    assert.ok(s.requests.includes('/tong-quan'));
    await p.getByText('Cố vấn lớp',{exact:true}).first().waitFor();
    await button(p,'Mở tất cả').click();
    assert.equal(await p.getByRole('button',{name:/^Chạy riêng /}).count(),25);
    assert.equal(await p.getByText('Ngành nội bộ',{exact:true}).count(),0);
    assert.equal(await p.getByRole('tab').count(),2);
  });
  await scenario('history and panels',async(p,s)=>{
    await openPage(p);
    await button(p,'Chi tiết Cố vấn lớp').click();
    await p.getByText('Chưa đủ điều kiện',{exact:true}).waitFor();
    await button(p,'Xem lịch sử').click();
    await p.getByText('2 lượt',{exact:true}).waitFor();
    assert.equal(s.filter.resource,'class-advisors');
    await p.getByLabel('Trạng thái lượt').selectOption('FAILED');
    await button(p,'Chi tiết lượt Cố vấn lớp').click();
    await p.getByText('Kết thúc',{exact:true}).waitFor();
    await button(p,'Xem chi tiết nhóm').click();
    await p.getByText('Cập nhật dữ liệu học kỳ').waitFor();
    await p.keyboard.press('Escape');
    await button(p,'Xóa bộ lọc').click();
    await p.getByText('29 lượt',{exact:true}).waitFor();
    await button(p,'Trang sau').click();
    await p.getByRole('tab',{name:/Tài nguyên/}).click();
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    assert.equal(s.filter.page,'1');
    assert.equal(s.posts.length,0);
  });
  await scenario('dispatch modes and DAG',async(p,s)=>{
    await openPage(p);
    await button(p,'Xem lại và chạy').click();
    const dialog=p.getByRole('dialog');
    assert.equal(await dialog.locator('ol li').count(),27);
    await dialog.getByText('Ảnh hưởng đến dữ liệu đang sử dụng').waitFor();
    await dialog.getByRole('textbox').fill('  abc ');
    await button(dialog,'Xác nhận chạy').click();
    await dialog.getByText(/Nhập lý do từ 5/).waitFor();
    assert.equal(s.posts.length,0);
    await button(dialog,'Hủy').click();
    await button(p,'Tùy chọn').click();
    await p.getByLabel('Chọn Sinh viên',{exact:true}).check();
    await p.getByLabel('Chọn Cán bộ',{exact:true}).check();
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await p.getByRole('tab',{name:/Tài nguyên/}).click();
    assert.ok(await p.getByLabel('Chọn Sinh viên',{exact:true}).isChecked());
    await button(p,'Xem lại và chạy').click();
    assert.deepEqual(await dialog.locator('ol li strong').allTextContents(),['Cán bộ','Sinh viên']);
    await dialog.getByText(/Cần có trước.*Đơn vị/).first().waitFor();
    await dialog.getByRole('textbox').fill('  Kiểm tra phạm vi  ');
    s.reject='SYNC_SCOPE_OVERLAP';
    await button(dialog,'Xác nhận chạy').click();
    await dialog.getByText(/Có tài nguyên đang đồng bộ/).waitFor();
    await shot(p,'sync-error');
    assert.equal(await dialog.getByRole('textbox').inputValue(),'  Kiểm tra phạm vi  ');
    s.reject=null;
    await button(dialog,'Xác nhận chạy').evaluate(el=>{el.click();el.click()});
    await p.waitForURL(/groupId=/);
    assert.equal(s.posts.length,2);
    assert.deepEqual(s.posts[1].body,{scope:'CUSTOM',resources:['staff','students'],reason:'Kiểm tra phạm vi'});
    assert.equal(s.posts[1].path,'/goi');
    await p.getByText('Nhóm đang chạy',{exact:true}).waitFor();
    assert.ok(await button(p,'Chạy riêng Cán bộ').isDisabled());
    assert.ok(await button(p,'Chạy riêng Lớp sinh hoạt').isEnabled());
    const url=p.url();
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await p.reload();
    await p.getByText('Nhóm đang chạy',{exact:true}).waitFor();
    assert.equal(new URL(p.url()).searchParams.get('groupId'),new URL(url).searchParams.get('groupId'));
    assert.equal(s.posts.length,2);
  });
  await scenario('lost 202 replay',async(p,s)=>{
    s.drop=true;
    await openPage(p);
    await button(p,'Xem lại và chạy').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Thử mất phản hồi');
    await button(p,'Xác nhận chạy').click();
    await p.getByText(/Chưa rõ kết quả/).first().waitFor();
    await shot(p,'sync-recovery');
    assert.equal(s.posts.length,1);
    const ticket=await p.evaluate(()=>sessionStorage.getItem('ctsv.sync.pending'));
    assert.ok(ticket && !ticket.includes('Thử mất phản hồi'));
    await p.reload();
    await button(p,'Gửi lại cùng yêu cầu').click();
    assert.equal(s.posts.length,1);
    const dialog=p.getByRole('dialog');
    await dialog.getByRole('textbox').fill('Lý do đã đổi');
    await button(dialog,'Xác nhận gửi lại').click();
    await dialog.getByText(/không khớp/).waitFor();
    assert.equal(s.posts.length,1);
    await dialog.getByRole('textbox').fill('Thử mất phản hồi');
    await button(dialog,'Xác nhận gửi lại').click();
    await p.waitForURL(/groupId=/);
    assert.equal(s.posts.length,2);
    assert.deepEqual(s.posts[0],s.posts[1]);
    assert.equal(s.data.activeGroups.length,1);
    assert.equal(await p.evaluate(()=>sessionStorage.getItem('ctsv.sync.pending')),null);
  });
  await scenario('retired entry in a mixed historical group',async(p,s)=>{
    const group=s.groups.get(s.data.latestGroup.groupId);
    const program=group.items.find(item=>item.resource==='programs');
    group.items=[
      {resource:'internal-majors',domain:'CATALOG_ORG',dagOrder:8,status:'FAILED',processedRows:0},
      {...program,dagOrder:11,status:'SKIPPED',runId:null,processedRows:0,errorCode:'PARENT_FAILED',
        errorDetail:"Bỏ qua do tài nguyên cha 'internal-majors' trong cùng nhóm thất bại."},
    ];
    group.scope='CUSTOM';
    group.status='FAILED';
    group.summary={...group.summary,total:2,succeeded:0,failed:1,skipped:1};
    await openPage(p);
    const progress=p.getByRole('region',{name:'Tiến độ đồng bộ'});
    await progress.getByRole('button',{name:/^Tùy chọn/}).click();
    const panel=p.getByRole('complementary',{name:'Chi tiết nhóm'});
    await panel.getByText('Ngành nội bộ (đã ngừng đồng bộ)',{exact:true}).waitFor();
    assert.equal(await panel.getByRole('button',{name:/Ngành nội bộ/}).count(),0);
    assert.doesNotMatch(await panel.innerText(),/internal-majors/);
    await panel.getByRole('button',{name:'Chương trình đào tạo',exact:true}).waitFor();
    await p.keyboard.press('Escape');
    await button(p,'Chạy lại 1 mục chưa đạt').click();
    const steps=p.getByRole('dialog').locator('ol li');
    assert.equal(await steps.count(),1);
    await steps.getByText('Chương trình đào tạo',{exact:true}).waitFor();
    assert.equal(s.posts.length,0);
  });
  await scenario('retry interrupted',async(p,s)=>{
    const group=s.groups.get(s.data.latestGroup.groupId);
    group.status='INTERRUPTED';
    await openPage(p);
    await p.getByRole('button',{name:/Chạy lại/}).first().click();
    await p.getByRole('dialog').getByRole('textbox').fill('Phục hồi nhóm');
    await button(p,'Xác nhận chạy').click();
    await p.waitForURL(u=>u.searchParams.has('groupId') && u.searchParams.get('groupId')!==group.groupId);
    assert.equal(s.posts[0].path,'/goi/'+group.groupId+'/chay-lai');
    assert.deepEqual(s.posts[0].body,{reason:'Phục hồi nhóm'});
    assert.notEqual(new URL(p.url()).searchParams.get('groupId'),group.groupId);
  });
  await scenario('poll and finish',async(p,s)=>{
    await openPage(p);
    await button(p,'Chạy riêng Cán bộ').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Cập nhật cán bộ');
    await button(p,'Xác nhận chạy').click();
    await p.getByText('Nhóm đang chạy',{exact:true}).waitFor();
    assert.deepEqual(s.posts[0].body,{scope:'CUSTOM',resources:['staff'],reason:'Cập nhật cán bộ'});
    const current=s.data.latestGroup;
    const path='/goi/'+current.groupId;
    let polls=0;
    s.intercept=async(route,url)=>{
      if(url===path && ++polls===1) {
        await route.fulfill({status:503,json:{errorCode:'SYNC_PROVIDER_UNAVAILABLE'}});
        return true;
      }
    };
    await shot(p,'sync-running');
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await button(p,'Đọc lại').waitFor({timeout:6500});
    assert.equal(s.posts.length,1);
    s.finish(current);
    await button(p,'Đọc lại').click();
    await p.getByText('Nhóm gần nhất',{exact:true}).waitFor();
    await p.waitForTimeout(3350);
    assert.equal(polls,2);
    await p.getByRole('row').filter({hasText:'Cán bộ'}).first().getByText('Thành công').waitFor();
    await p.getByRole('tab',{name:/Tài nguyên/}).click();
    assert.ok(await button(p,'Chạy riêng Cán bộ').isEnabled());
    assert.equal(s.posts.length,1);
  });
  await scenario('no permission',async(p,s)=>{
    assert.equal(await p.getByText('Đồng bộ dữ liệu',{exact:true}).count(),0);
    await p.goto(origin+screen);
    await p.getByText('Không có quyền truy cập',{exact:true}).waitFor();
    assert.equal(s.requests.length,0);
  },1920,1080,false);
  await scenario('revocation',async(p,s)=>{
    await openPage(p);
    await p.route('**/api/ctsv/nen-tang/toi/quyen-han',r=>r.fulfill({json:{
      identity:{userId:'1'},authFunctions:['ctsv.access'],platformPermissions:[],contextualAreas:[],authzRevision:'c5-u4'
    }}));
    s.intercept=async(route,path)=>{
      if(path==='/tong-quan'){
        await route.fulfill({status:403,json:{errorCode:'PERMISSION_DENIED',authzAction:'RELOAD_CAPABILITIES'}});
        return true;
      }
    };
    await button(p,'Làm mới').click();
    await p.waitForURL(url=>url.pathname!==screen,{timeout:5500});
    assert.equal(await p.getByText('Đồng bộ dữ liệu',{exact:true}).count(),0);
  });
  for(const [width,height] of [[1920,1080],[960,540],[390,844]]) {
    await scenario('visual '+width,async(p,s)=>{
      const snap=name=>shot(p,'sync-'+width+'-'+name);
      await openPage(p);
      await p.getByText('Nhóm gần nhất',{exact:true}).waitFor();
      await snap('resources');
      await button(p,'Chi tiết Cố vấn lớp').click();
      await p.getByText('Chưa đủ điều kiện',{exact:true}).waitFor();
      await snap('resource');
      await button(p,'Xem lịch sử').click();
      await p.getByText('2 lượt',{exact:true}).waitFor();
      await snap('filtered');
      await p.getByLabel('Trạng thái lượt').selectOption('FAILED');
      await p.getByText('1 lượt',{exact:true}).waitFor();
      await button(p,'Chi tiết lượt Cố vấn lớp').click();
      await p.getByText('Kết thúc',{exact:true}).waitFor();
      await snap('run');
      await p.keyboard.press('Escape');
      await button(p,'Xóa bộ lọc').click();
      await p.getByText('29 lượt',{exact:true}).waitFor();
      if(width===390) await p.getByRole('tablist').evaluate(el=>el.scrollIntoView({block:'start'}));
      await snap('history');
      const historyTab=p.getByRole('tab',{name:/Lịch sử/});
      await historyTab.press('ArrowLeft');
      await button(p,'Tùy chọn').click();
      await p.getByLabel('Chọn Cán bộ',{exact:true}).check();
      await p.getByLabel('Chọn Sinh viên',{exact:true}).check();
      await snap('custom');
      await button(p,'Xem lại và chạy').click();
      await p.getByRole('dialog').waitFor();
      await snap('confirm');
      await p.keyboard.press('Escape');
      await p.getByRole('dialog').waitFor({state:'hidden'});
      assert.ok(await button(p,'Xem lại và chạy').evaluate(e=>e===document.activeElement));
      assert.equal(s.posts.length,0);
    },width,height);
  }
  await scenario('accessibility whole document regression', async p=>{
    const fingerprint = list => list.flatMap(v=>v.nodes.map(n=>v.id+' '+n.target.join(' '))).sort();
    const baseline=fingerprint(await scan(p));
    await openPage(p);
    await p.getByText('Nhóm gần nhất',{exact:true}).waitFor();
    const actual=fingerprint(await scan(p));
    console.log('axe whole document',actual.length?'FAIL':'PASS',actual,'home baseline',baseline);
    assert.deepEqual(actual.filter(item=>!baseline.includes(item)),[]);
  });
  await scenario('accessibility feature', async p=>{
    await openPage(p);
    await p.getByText('Nhóm gần nhất',{exact:true}).waitFor();
    await axe(p,'resources');
    await button(p,'Chi tiết Cố vấn lớp').click();
    await axe(p,'inspector');
    await button(p,'Xem lịch sử').click();
    await p.getByText('2 lượt',{exact:true}).waitFor();
    await axe(p,'history');
    await button(p,'Xem lại và chạy').click();
    await axe(p,'dialog');
    await p.keyboard.press('Escape');
    await p.setViewportSize({width:390,height:844});
    await axe(p,'mobile history');
    await p.getByRole('tab',{name:/Tài nguyên/}).click();
    await axe(p,'mobile resources');
  });
  await scenario('denied without revision',async(p,s)=>{
    await openPage(p);
    s.intercept=async(route,path)=>{
      if(path==='/luot') {
        await route.fulfill({status:403,json:{errorCode:'PERMISSION_DENIED',authzAction:'NONE'}});
        return true;
      }
    };
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await p.getByText('Không đủ quyền truy cập',{exact:true}).waitFor();
    assert.equal(await button(p,'Xem lại và chạy').count(),0);
    assert.equal(await p.getByRole('tab').count(),0);
  });
  await scenario('fresh run after refresh',async(p,s)=>{
    let finished=false;
    s.intercept=async(route,path)=>{
      if(path!=='/luot') return;
      await route.fulfill({json:{
        page:{number:0,size:10,totalPages:1,totalElements:1},
        items:[{resource:'staff',groupId:s.data.latestGroup.groupId,runId:'9acec2ce-92b4-4450-8eb3-4bbbc21a8a2b',
          startedAt:'2026-12-12T06:00:00Z',finishedAt:finished?'2026-12-12T06:00:05Z':null,
          mode:'full',status:finished?'SUCCESS':'RUNNING',processedRows:finished?25:0}]
      }});
      return true;
    };
    await openPage(p);
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await button(p,'Chi tiết lượt Cán bộ').click();
    await p.locator('aside').getByText('Đang chạy',{exact:true}).waitFor();
    finished=true;
    await button(p,'Làm mới').click();
    await p.locator('aside').getByText('5 giây',{exact:true}).waitFor();
  });
  await scenario('loading empty error and inactive',async(p,s)=>{
    let unblock;
    const wait=new Promise(resolve=>{unblock=resolve;});
    s.intercept=async(route,path)=>{
      if(path==='/tong-quan'){
        await wait;
        await route.fulfill({status:503,json:{errorCode:'SYNC_PROVIDER_UNAVAILABLE'}});
        return true;
      }
    };
    await p.goto(origin+screen,{waitUntil:'domcontentloaded'});
    await p.getByLabel('Đang tải dữ liệu').waitFor();
    unblock();
    await button(p,'Thử lại').waitFor();
    s.intercept=null;
    s.data.source.active=false;
    await button(p,'Thử lại').click();
    await p.getByText('Chưa mở',{exact:true}).waitFor();
    assert.ok(await button(p,'Xem lại và chạy').isDisabled());
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await p.getByRole('searchbox',{name:'Tìm mã nhóm'}).fill('incomplete');
    await p.getByText(/Nhập mã nhóm đầy đủ/).waitFor();
    await p.getByRole('searchbox',{name:'Tìm mã nhóm'}).fill(crypto.randomUUID());
    await p.getByText('Không có lượt phù hợp').waitFor();
    await button(p,'Xóa bộ lọc').click();
    await p.getByText('29 lượt',{exact:true}).waitFor();
    assert.equal(s.posts.length,0);
  });
  await scenario('invalid receipt',async(p,s)=>{
    await openPage(p);
    s.intercept=async(route,path)=>{
      if(path!=='/goi') return;
      await route.fulfill({status:202,headers:{Location:'/api/ctsv/nen-tang/quan-tri/dong-bo/goi/invalid'},json:{groupId:'invalid'}});
      return true;
    };
    await button(p,'Xem lại và chạy').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Không đủ biên nhận');
    await button(p,'Xác nhận chạy').click();
    await p.getByText(/Chưa rõ kết quả/).first().waitFor();
    assert.equal(new URL(p.url()).searchParams.has('groupId'),false);
  });
  await scenario('choose all and parent navigation',async p=>{
    await openPage(p);
    await button(p,'Tùy chọn').click();
    await button(p,'Chọn tất cả').click();
    await p.getByText('Đã chọn 27/27').waitFor();
    await button(p,'Bỏ chọn').click();
    assert.ok(await button(p,'Xem lại và chạy').isDisabled());
    await button(p,'Mở tất cả').click();
    await p.getByLabel('Chọn Học phí thực nộp',{exact:true}).check();
    assert.ok(await p.getByLabel('Chọn Học phí phải nộp',{exact:true}).isChecked());
    await p.getByText('Đã chọn 2/27').waitFor();
    await p.getByLabel('Chọn Học phí phải nộp',{exact:true}).uncheck();
    assert.equal(await p.getByLabel('Chọn Học phí thực nộp',{exact:true}).isChecked(),false);
    assert.ok(await button(p,'Xem lại và chạy').isDisabled());
    await button(p,'Chi tiết Cán bộ').click();
    await button(p.locator('aside'),'Đơn vị').click();
    await p.locator('aside').getByText('Đơn vị',{exact:true}).waitFor();
    await button(p.locator('aside'),'Chạy riêng').click();
    await p.getByRole('dialog').getByText('Đơn vị',{exact:true}).waitFor();
  });
  await scenario('retry receipt inactive source',async(p,s)=>{
    s.drop=true;
    const parent=s.data.latestGroup.groupId;
    await openPage(p);
    await p.getByRole('button',{name:/Chạy lại/}).first().click();
    await p.getByRole('dialog').getByRole('textbox').fill('Khôi phục lần trước');
    await button(p,'Xác nhận chạy').click();
    await p.getByText(/Chưa rõ kết quả/).first().waitFor();
    assert.equal(new URL(p.url()).searchParams.get('groupId'),parent);
    s.data.source.active=false;
    await p.reload();
    await p.getByRole('button',{name:/Chạy lại/}).first().click();
    await p.getByRole('dialog').getByRole('textbox').fill('Khôi phục lần trước');
    await button(p,'Xác nhận gửi lại').click();
    await p.waitForURL(url=>url.searchParams.get('groupId')===s.data.latestGroup.groupId);
    assert.deepEqual(s.posts[1],s.posts[0]);
    assert.equal(s.posts.length,2);
  });
  await scenario('disjoint groups and hidden page',async(p,s)=>{
    await openPage(p);
    for(const label of ['Cán bộ','Lớp sinh hoạt']){
      await button(p,'Chạy riêng '+label).click();
      await p.getByRole('dialog').getByRole('textbox').fill('Chạy nhóm '+label);
      await button(p,'Xác nhận chạy').click();
      await p.waitForURL(url=>url.searchParams.get('groupId')===s.data.latestGroup.groupId);
      await p.getByRole('status').getByText(label,{exact:true}).waitFor();
    }
    const [one,two]=s.data.activeGroups;
    await p.getByLabel('Theo dõi nhóm').selectOption(one.groupId);
    await p.getByRole('status').getByText('Cán bộ',{exact:true}).waitFor();
    assert.equal(new URL(p.url()).searchParams.get('groupId'),one.groupId);
    assert.notEqual(one.groupId,two.groupId);
    await p.evaluate(()=>{
      Object.defineProperty(document,'hidden',{configurable:true,value:true});
      document.dispatchEvent(new Event('visibilitychange'));
    });
    const before=s.requests.length;
    await p.waitForTimeout(3300);
    assert.equal(s.requests.length,before);
    await p.evaluate(()=>{
      delete document.hidden;
      document.dispatchEvent(new Event('visibilitychange'));
    });
    await p.waitForResponse(r=>r.url().endsWith('/goi/'+one.groupId));
    assert.equal(s.posts.length,2);
  });
  await scenario('location mismatch valid UUID',async(p,s)=>{
    await openPage(p);
    let attempt=0;
    s.intercept=async(route,path)=>{
      if(path!=='/goi') return;
      const groupId=s.data.latestGroup.groupId;
      const location='/api/ctsv/nen-tang/quan-tri/dong-bo/goi/';
      attempt++;
      await route.fulfill({status:attempt===3?200:202,json:{groupId},
        headers:attempt===2?{}:{Location:location+(attempt===3?groupId:crypto.randomUUID())}});
      return true;
    };
    await button(p,'Xem lại và chạy').click();
    const dialog=p.getByRole('dialog');
    await dialog.getByRole('textbox').fill('Kiểm tra biên nhận');
    for(let n=0;n<3;n++){
      await button(dialog,n?'Xác nhận gửi lại':'Xác nhận chạy').click();
      await button(dialog,'Xác nhận gửi lại').waitFor();
      await dialog.getByText(/Chưa rõ kết quả/).waitFor();
      assert.equal(new URL(p.url()).searchParams.has('groupId'),false);
      assert.ok(await p.evaluate(()=>sessionStorage.getItem('ctsv.sync.pending')));
    }
    assert.equal(attempt,3);
  });
  await scenario('slow overview, group overlap and stale history',async(p,s)=>{
    await openPage(p);
    await p.getByText('Nhóm gần nhất',{exact:true}).waitFor();
    let release;
    const gate=new Promise(resolve=>{release=resolve;});
    s.intercept=async(route,path)=>{
      if(path!=='/tong-quan') return;
      await gate;
      await route.fulfill({json:s.data});
      return true;
    };
    await button(p,'Chạy riêng Cán bộ').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Chậm khi cập nhật');
    await button(p,'Xác nhận chạy').click();
    await p.getByText('Nhóm đang chạy',{exact:true}).waitFor();
    assert.ok(await button(p,'Chạy riêng Cán bộ').isDisabled());
    assert.ok(await button(p,'Xem lại và chạy').isDisabled());
    release();
    let stale;
    const old=new Promise(resolve=>{stale=resolve;});
    s.intercept=async(route,path)=>{
      if(path!=='/luot'||!route.request().url().includes('resource=staff')) return;
      await old;
      await route.fulfill({json:{items:[],page:{number:0,size:10,totalElements:0,totalPages:0}}});
      return true;
    };
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    const firstRequest=p.waitForRequest(r=>r.url().includes('resource=staff'));
    await p.getByLabel('Lọc tài nguyên').selectOption('staff');
    await firstRequest;
    await p.getByLabel('Lọc tài nguyên').selectOption('class-advisors');
    await p.getByText('2 lượt',{exact:true}).waitFor();
    stale();
    await button(p,'Chi tiết lượt Cố vấn lớp').first().click();
    await p.goBack();
    await p.getByRole('tab',{name:/Tài nguyên/,selected:true}).waitFor();
    assert.equal(await p.getByText('Chi tiết lượt',{exact:true}).count(),0);
    assert.equal(s.posts.length,1);
  });
  await scenario('resource errors and pre-run failures',async(p,s)=>{
    await openPage(p);
    await p.getByText('Lỗi trước khi tạo lượt',{exact:true}).waitFor();
    await p.getByRole('searchbox',{name:'Tìm tài nguyên'}).fill('phan cong lop');
    await button(p,'Chi tiết Phân công lớp').click();
    await p.locator('aside').getByText(/Phiên xuất đã hết hạn/).waitFor();
    await button(p,'Xem lịch sử').click();
    await p.getByText('Không có lượt phù hợp').waitFor();
    assert.equal(s.filter.resource,'class-officers');
    await p.getByText(/Lần đồng bộ gần nhất của tài nguyên gặp lỗi trước khi tạo lượt/).waitFor();
    await p.getByRole('tab',{name:/Tài nguyên/}).click();
    assert.equal(await p.getByRole('searchbox',{name:'Tìm tài nguyên'}).inputValue(),'phan cong lop');
    await button(p,'Xóa bộ lọc').click();
    await p.getByLabel('Trạng thái tài nguyên').selectOption('attention');
    assert.equal(await p.getByRole('button',{name:/^Chạy riêng /}).count(),2);
  });
  await scenario('POST permission denial',async(p,s)=>{
    s.intercept=async(route,path)=>{
      if(path!=='/goi') return;
      await route.fulfill({status:403,json:{errorCode:'PERMISSION_DENIED',authzAction:'NONE'}});
      return true;
    };
    await openPage(p);
    await button(p,'Xem lại và chạy').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Kiểm tra lại quyền');
    await button(p,'Xác nhận chạy').click();
    await p.getByText('Không đủ quyền truy cập',{exact:true}).waitFor();
    assert.equal(await p.getByRole('tab').count(),0);
    assert.equal(await p.evaluate(()=>sessionStorage.getItem('ctsv.sync.pending')),null);
  });
  for(const reload of [false,true]) await scenario('storage isolated across opener '+reload,async(p,s)=>{
    await openPage(p);
    s.drop=true;
    await button(p,'Xem lại và chạy').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Giữ khóa theo tab');
    await button(p,'Xác nhận chạy').click();
    await p.getByText(/Chưa rõ kết quả/).first().waitFor();
    const opened=p.waitForEvent('popup');
    await p.evaluate(()=>{window.open('about:blank','_blank');});
    const child=await opened;
    child.setDefaultTimeout(4500);
    await registerAdminStubRoutes({page:child,fixtures:createAdminFixtures(),isAdmin:true,hooks:shcnStub,recordedRequests:[]});
    await install(child,{data:fixture(),requests:[],posts:[]});
    await child.goto(reload?origin:origin+screen);
    const login=child.getByLabel('Tên đăng nhập',{exact:true});
    await login.or(child.getByRole('tab',{name:/Tài nguyên/})).waitFor();
    if(await login.isVisible()){
      await login.fill('admin.ctsv');
      await child.getByLabel('Mật khẩu',{exact:true}).fill('synthetic-pass');
      await button(child,'Đăng nhập').click();
      await child.getByRole('heading',{name:'Tổng quan',exact:true}).waitFor();
      if(!reload) await child.goto(origin+screen);
    }
    if(reload){
      await child.reload();
      const overview=child.getByRole('heading',{name:'Tổng quan',exact:true});
      await login.or(overview).waitFor();
      if(await login.isVisible()){
        await login.fill('admin.ctsv');
        await child.getByLabel('Mật khẩu',{exact:true}).fill('synthetic-pass');
        await button(child,'Đăng nhập').click();
      }
      await overview.waitFor();
      const group=button(child,'Quản trị hệ thống');
      if(await group.getAttribute('aria-expanded')!=='true') await group.click();
      await child.getByRole('navigation',{name:'Chức năng CTSV'}).getByRole('link',{name:'Đồng bộ dữ liệu',exact:true}).click();
    }
    await child.getByText('Nhóm gần nhất',{exact:true}).waitFor();
    await button(child,'Xem lại và chạy').waitFor();
    assert.equal(await child.evaluate(()=>sessionStorage.getItem('ctsv.sync.pending')),null);
    assert.ok(await p.evaluate(()=>sessionStorage.getItem('ctsv.sync.pending')));
    await child.close();
  });
  await scenario('zoom error in view',async(p,s)=>{
    await openPage(p);
    await button(p,'Xem lại và chạy').click();
    const dialog=p.getByRole('dialog');
    const reason=dialog.getByRole('textbox');
    await reason.fill('Kiểm tra thông báo');
    s.reject='SYNC_READER_BUSY';
    for(const message of [/Dữ liệu đang được đọc/,/Chưa rõ kết quả/]){
      await button(dialog,'Xác nhận chạy').click();
      const alert=dialog.getByText(message);
      await alert.waitFor();
      await p.waitForFunction(()=> {
        const e=document.getElementById('sync-message');
        if(!e) return false;
        const rect=e.getBoundingClientRect();
        return rect.bottom<=innerHeight && document.elementFromPoint(rect.x+10,rect.bottom-4)?.closest('#sync-message');
      },null,{timeout:1800});
      s.reject=null;
      s.drop=true;
    }
  },960,540);
  await scenario('accepted but first detail fails',async(p,s)=>{
    await openPage(p);
    await p.getByText('Nhóm gần nhất',{exact:true}).waitFor();
    let unblock;
    const delay=new Promise(resolve=>{unblock=resolve;});
    s.intercept=async(route,path)=>{
      if(path==='/tong-quan'){
        await delay;
        await route.fulfill({json:s.data});
        return true;
      }
      if(path.startsWith('/goi/')){
        await route.fulfill({status:503,json:{errorCode:'SYNC_PROVIDER_UNAVAILABLE'}});
        return true;
      }
    };
    await button(p,'Chạy riêng Cán bộ').click();
    await p.getByRole('dialog').getByRole('textbox').fill('Kiểm tra sau tiếp nhận');
    await button(p,'Xác nhận chạy').click();
    await button(p,'Đọc lại').waitFor();
    const blocked=await button(p,'Chạy riêng Cán bộ').isDisabled();
    unblock();
    assert.ok(blocked,'Accepted resources stay locked if detail fails and overview is stale');
    assert.equal(s.posts.length,1);
  });
  await scenario('terminal on first detail refreshes history',async(p,s)=>{
    await openPage(p);
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await p.getByText('29 lượt',{exact:true}).waitFor();
    await button(p,'Tùy chọn').click();
    await p.getByLabel('Chọn Cán bộ',{exact:true}).check();
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await button(p,'Xem lại và chạy').click();
    const dialog=p.getByRole('dialog');
    await dialog.getByRole('textbox').fill('Đồng bộ rất nhanh');
    let release;
    const hold=new Promise(resolve=>{release=resolve;});
    s.intercept=async(route,path)=>{
      if(!path.startsWith('/goi/')) return;
      await hold;
      await route.fulfill({json:s.data.latestGroup});
      return true;
    };
    await button(dialog,'Xác nhận chạy').click();
    await p.getByText('30 lượt',{exact:true}).waitFor();
    const row=p.getByRole('row').filter({hasText:'Cán bộ'}).first();
    await row.getByText('Đang chạy').waitFor();
    s.finish(s.data.latestGroup);
    release();
    await row.getByText('Thành công').waitFor();
    assert.equal(s.posts.length,1);
  });
  await scenario('other active group ends',async(p,s)=>{
    await openPage(p);
    for(const name of ['Cán bộ','Lớp sinh hoạt']){
      await button(p,'Chạy riêng '+name).click();
      await p.getByRole('dialog').getByRole('textbox').fill('Cập nhật '+name);
      await button(p,'Xác nhận chạy').click();
      await p.getByRole('status').getByText(name,{exact:true}).waitFor();
    }
    await p.getByRole('tab',{name:/Lịch sử/}).click();
    await p.getByText('31 lượt',{exact:true}).waitFor();
    await button(p,'Chi tiết lượt Cán bộ').first().click();
    await p.locator('aside').getByText('Đang chạy',{exact:true}).waitFor();
    s.finish(s.data.activeGroups[0]);
    await p.locator('aside').getByText('Thành công',{exact:true}).waitFor({timeout:14000});
    assert.equal(s.posts.length,2);
  });
} finally { await browser.close(); }
assert.ok(count);
console.log('Total PASS',count);
