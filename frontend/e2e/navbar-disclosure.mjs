// Desktop navigation state only; controlled HTTP responses, no DB or saved credentials.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createInterface} from 'node:readline/promises';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'https://127.0.0.1:5173';
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
async function check(id,run){
 if(process.argv[2]&&!process.argv[2].split(',').some(filter=>id.includes(filter)))return;
 const context=await browser.newContext({viewport:{width:1440,height:1000}}),page=await context.newPage();page.setDefaultTimeout(7000);
 const state={allowed:true,unavailable:false,calls:[],errors:[]};page.on('pageerror',e=>state.errors.push(e.message));
 await page.route(u=>u.pathname.startsWith('/api/'),async route=>{
  const p=new URL(route.request().url()).pathname;state.calls.push(p);
  const send=body=>route.fulfill({json:body});
  if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(p))return send({accessToken:'synthetic-nav-only',expiresIn:900});
  if(p==='/api/xac-thuc/dang-xuat')return route.fulfill({status:204});
  if(p==='/api/xac-thuc/toi')return send({accountId:'synthetic-nav',username:'SYN-NAV',functions:[]});
  if(state.unavailable&&['/api/ctsv/nen-tang/toi/quyen-giao-dien','/api/ctsv/hoc-bong/toi/nhom-chuc-nang'].includes(p))return route.fulfill({status:503,json:{code:'DEPENDENCY_UNAVAILABLE'}});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return send({student:false,mghpSpecialist:state.allowed,ctsvRoleAdmin:false});
  if(p==='/api/ctsv/hoc-bong/toi/nhom-chuc-nang')return send({student:false,specialist:state.allowed});
  if(p==='/api/shcn/phan-cong-tong-hop')return route.fulfill({status:403,json:{code:'FORBIDDEN'}});
  // Dashboard reports are outside this navigation fixture.
  if(['/api/ctsv/mghp/bao-cao/tong-quan','/api/ctsv/mghp/bao-cao/ho-so'].includes(p))return route.fulfill({status:503,json:{code:'DEPENDENCY_UNAVAILABLE'}});
  if(p==='/api/ctsv/mghp/chinh-sach')return send([]);
  if(p==='/api/ctsv/hoc-bong/hoc-ky/mac-dinh')return send({semester:null,reason:'NO_ELIGIBLE_SEMESTER'});
  if(p==='/api/ctsv/hoc-bong/hoc-ky')return send({items:[],page:0,size:20,totalElements:0});
  state.errors.push('Unexpected request '+p);return route.fulfill({status:500,json:{code:'UNEXPECTED_FIXTURE_REQUEST'}});
 });
 const nav=page.getByRole('navigation',{name:'Chức năng CTSV',exact:true});
 const login=async()=>{await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill('SYN-NAV');await page.getByLabel('Mật khẩu',{exact:true}).fill('synthetic');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await expect(nav).toBeVisible();};
 const closed=async()=>{for(const name of ['Miễn giảm học phí','Học bổng'])await expect(nav.getByRole('button',{name,exact:true})).toHaveAttribute('aria-expanded','false');};
 try{await run({page,state,nav,login,closed});assert.deepEqual(state.errors,[]);console.log(id+' PASS desktop/HTTP STUB');passed++;await context.close();}
 catch(error){console.error(id+' FAIL '+error.message);console.error((await page.locator('body').ariaSnapshot()).slice(-6500));const input=createInterface({input:process.stdin,output:process.stdout});for(;;){const cmd=await input.question('Navbar retained context: retry, eval JSON, stop\n');if(cmd==='stop'){input.close();throw error;}try{if(cmd==='retry'){await run({page,state,nav,login,closed});assert.deepEqual(state.errors,[]);console.log(id+' PASS retry desktop/HTTP STUB');passed++;input.close();await context.close();return;}const parsed=JSON.parse(cmd);console.log(await new Function('page','state','expect','nav','return (async()=>{'+parsed.run+'})()')(page,state,expect,nav));}catch(e){console.error(e.message);}}}
}
try{
 await check('NAVFLYOUT-B01-hover-popup-navigation-without-expanding-sidebar',async({page,state,nav,login})=>{
  await login();await page.getByRole('button',{name:'Thu gọn menu',exact:true}).click();
  const hb=nav.getByRole('button',{name:'Học bổng',exact:true}),popup=nav.getByRole('region',{name:'Học bổng',exact:true});
  const before=state.calls.length;await hb.hover();await expect(popup).toBeVisible();
  await expect(popup.getByText('Học bổng',{exact:true})).toBeVisible();await expect(popup.getByRole('link')).toHaveText(['Đợt xét KKHT','Quyết định và phiên quy tắc']);
  assert.equal(state.calls.length,before);await expect(page.getByRole('button',{name:'Mở rộng menu',exact:true})).toBeVisible();await expect(hb).toHaveAttribute('aria-expanded','true');
  const icon=await hb.boundingBox(),panel=await popup.boundingBox();assert(panel.x>icon.x+icon.width&&panel.x+panel.width<=1440);assert(await popup.getByText('Học bổng',{exact:true}).evaluate(e=>Number(getComputedStyle(e).fontWeight)>=650));
  assert.notEqual(await popup.evaluate(e=>getComputedStyle(e).animationName),'none');
  await page.mouse.move(icon.x+icon.width+4,icon.y+icon.height/2);await expect(popup).toBeVisible();await popup.getByRole('link',{name:'Đợt xét KKHT',exact:true}).hover();await expect(popup).toBeVisible();
  await popup.getByRole('link',{name:'Đợt xét KKHT',exact:true}).click();await expect(page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();await expect(popup).toBeHidden();await expect(page.getByRole('button',{name:'Mở rộng menu',exact:true})).toBeVisible();
  await hb.hover();await expect(popup).toBeVisible();await page.getByRole('button',{name:'Mở rộng menu',exact:true}).hover();await expect(popup).toBeHidden();
 });
 await check('NAVFLYOUT-B02-keyboard-escape-outside-and-long-menu',async({page,nav,login})=>{
  await login();await page.setViewportSize({width:1440,height:650});await page.getByRole('button',{name:'Thu gọn menu',exact:true}).click();await page.mouse.move(900,75);
  const hb=nav.getByRole('button',{name:'Học bổng',exact:true}),popup=nav.getByRole('region',{name:'Học bổng',exact:true});
  await hb.focus();await page.keyboard.press('Enter');await expect(popup).toBeVisible();await page.keyboard.press('Tab');await expect(popup.getByRole('link',{name:'Đợt xét KKHT',exact:true})).toBeFocused();await page.keyboard.press('Shift+Tab');await expect(hb).toBeFocused();await page.keyboard.press('ArrowDown');await expect(popup.getByRole('link').first()).toBeFocused();await page.keyboard.press('Escape');await expect(popup).toBeHidden();await expect(hb).toBeFocused();
  await page.keyboard.press('Space');await expect(popup).toBeVisible();await page.keyboard.press('Tab');await page.keyboard.press('Tab');await page.keyboard.press('Tab');await expect(popup).toBeHidden();await expect(nav.getByRole('button',{name:'Dữ liệu nền',exact:true})).toBeFocused();
  await hb.hover();await expect(popup).toBeVisible();await page.getByRole('main').click({position:{x:650,y:10}});await expect(popup).toBeHidden();
  await page.setViewportSize({width:1440,height:420});await page.mouse.move(900,75);
  const mghp=nav.getByRole('button',{name:'Miễn giảm học phí',exact:true}),long=nav.getByRole('region',{name:'Miễn giảm học phí',exact:true});await mghp.hover();await expect(long.getByRole('link')).toHaveCount(10);const bounds=await long.boundingBox();assert(bounds.y>=8&&bounds.y+bounds.height<=420-7);assert(await long.evaluate(e=>e.lastElementChild.scrollHeight>e.lastElementChild.clientHeight));await long.getByRole('link').last().hover();await expect(long.getByRole('link').last()).toBeInViewport();await expect(long).toBeVisible();
  await hb.hover();await expect(popup).toBeVisible();await expect(long).toBeHidden();await page.getByRole('button',{name:'Mở rộng menu',exact:true}).click();await expect(popup).toBeHidden();await expect(page.getByRole('button',{name:'Thu gọn menu',exact:true})).toBeVisible();
 });
 await check('NAVFLYOUT-B03-reduced-motion-refresh-and-withdrawn-capability',async({page,state,nav,login})=>{
  await page.emulateMedia({reducedMotion:'reduce'});await login();await page.getByRole('button',{name:'Thu gọn menu',exact:true}).click();const hb=nav.getByRole('button',{name:'Học bổng',exact:true}),popup=nav.getByRole('region',{name:'Học bổng',exact:true});await hb.hover();await expect(popup).toBeVisible();assert.equal(await popup.evaluate(e=>getComputedStyle(e).animationName),'none');
  await page.reload();await page.getByRole('button',{name:'Tiếp tục đăng nhập',exact:true}).click();await expect(page.getByRole('button',{name:'Mở rộng menu',exact:true})).toBeVisible();await expect(hb).toHaveAttribute('aria-expanded','false');await expect(popup).toBeHidden();await hb.hover();await expect(popup).toBeVisible();
  state.allowed=false;await page.evaluate(()=>document.dispatchEvent(new Event('visibilitychange')));await expect(hb).toHaveCount(0);await expect(popup).toHaveCount(0);await expect(nav.getByRole('button',{name:'Miễn giảm học phí',exact:true})).toHaveCount(0);
  await page.goto(origin+'/hoc-bong/kkht/dot-xet');await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();assert(!state.calls.includes('/api/ctsv/hoc-bong/hoc-ky/mac-dinh'));
 });
 await check('NAVFLYOUT-B04-flat-selected-white-expanded-blue-compact',async({page,nav,login})=>{
  await login();const hb=nav.getByRole('button',{name:'Học bổng',exact:true});await hb.click();let selected=nav.getByRole('link',{name:'Đợt xét KKHT',exact:true});await selected.click();await expect(selected).toHaveAttribute('aria-current','page');await selected.hover();assert.deepEqual(await selected.evaluate(e=>({background:getComputedStyle(e).backgroundColor,shadow:getComputedStyle(e).boxShadow})),{background:'rgb(255, 255, 255)',shadow:'none'});
  await page.getByRole('button',{name:'Thu gọn menu',exact:true}).click();await hb.hover();const popup=nav.getByRole('region',{name:'Học bổng',exact:true});selected=popup.getByRole('link',{name:'Đợt xét KKHT',exact:true});await expect(selected).toBeVisible();assert.deepEqual(await selected.evaluate(e=>({background:getComputedStyle(e).backgroundColor,shadow:getComputedStyle(e).boxShadow})),{background:'rgb(234, 242, 250)',shadow:'none'});const other=popup.getByRole('link',{name:'Quyết định và phiên quy tắc',exact:true});await other.hover();assert.equal(await other.evaluate(e=>getComputedStyle(e).backgroundColor),await selected.evaluate(e=>getComputedStyle(e).backgroundColor));
  const width=await popup.evaluate(e=>{const lengths=[...e.querySelectorAll('a')].map(a=>{const range=document.createRange();range.selectNodeContents(a);return range.getBoundingClientRect().width;});return{panel:e.offsetWidth,text:Math.max(...lengths)};});assert(width.panel<=Math.ceil(width.text)+40&&width.panel<280);
  await page.getByRole('button',{name:'Mở rộng menu',exact:true}).hover();await expect(popup).toBeHidden();assert.equal(await hb.evaluate(e=>getComputedStyle(e).backgroundColor),'rgb(234, 242, 250)');
 });
 await check('NAVCOLLAPSE-B01-login-explicit-open-and-permission-refresh',async({page,state,nav,login,closed})=>{
  await login();await closed();await expect(nav.getByRole('link',{name:'Chính sách MGHP',exact:true})).toBeHidden();await expect(nav.getByRole('link',{name:'Đợt xét KKHT',exact:true})).toBeHidden();
  const mghp=nav.getByRole('button',{name:'Miễn giảm học phí',exact:true}),hb=nav.getByRole('button',{name:'Học bổng',exact:true});
  await mghp.click();await expect(nav.getByRole('link',{name:'Chính sách MGHP',exact:true})).toBeVisible();await mghp.click();
  await hb.focus();await page.keyboard.press('Enter');await expect(nav.getByRole('link',{name:'Đợt xét KKHT',exact:true})).toBeVisible();
  const before=state.calls.filter(p=>p==='/api/xac-thuc/toi').length;await page.evaluate(()=>document.dispatchEvent(new Event('visibilitychange')));await expect.poll(()=>state.calls.filter(p=>p==='/api/xac-thuc/toi').length).toBeGreaterThan(before);await expect(hb).toHaveAttribute('aria-expanded','true');await expect(mghp).toHaveAttribute('aria-expanded','false');await hb.click();await closed();
 });
 await check('NAVCOLLAPSE-B02-refresh-active-module-stays-collapsed',async({page,nav,login,closed})=>{
  await login();
  for(const [group,label,title] of [['Miễn giảm học phí','Chính sách MGHP','Chính sách MGHP'],['Học bổng','Đợt xét KKHT','Danh sách đợt xét']]){
   await nav.getByRole('button',{name:group,exact:true}).click();await nav.getByRole('link',{name:label,exact:true}).click();await expect(page.getByRole('heading',{name:title,exact:true})).toBeVisible();await page.reload();await expect(page.getByRole('heading',{name:title,exact:true})).toBeVisible();await closed();
   await nav.getByRole('button',{name:group,exact:true}).click();await expect(nav.getByRole('link',{name:label,exact:true})).toHaveAttribute('aria-current','page');await nav.getByRole('button',{name:group,exact:true}).click();await closed();
  }
 });
 await check('NAVCOLLAPSE-B03-no-capability-hides-groups-and-blocks-direct-routes',async({page,state,nav,login})=>{
  state.allowed=false;await login();for(const name of ['Miễn giảm học phí','Học bổng'])await expect(nav.getByRole('button',{name,exact:true})).toHaveCount(0);
  for(const path of ['/mghp/chinh-sach','/hoc-bong/kkht/dot-xet']){await page.goto(origin+path);await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();}
  assert(!state.calls.includes('/api/ctsv/mghp/chinh-sach'));assert(!state.calls.includes('/api/ctsv/hoc-bong/hoc-ky/mac-dinh'));
 });
 await check('NAVRECOVER-B01-permission-read-error-has-inline-retry-without-page-reload',async({page,state,nav,login})=>{
  state.unavailable=false;const logins=state.calls.filter(p=>p==='/api/xac-thuc/dang-nhap').length;await login();state.unavailable=true;await nav.getByRole('button',{name:'Học bổng',exact:true}).click();await nav.getByRole('link',{name:'Đợt xét KKHT',exact:true}).click();
  const recovery=page.getByRole('region',{name:'Khôi phục tải nội dung',exact:true});await expect(recovery).toBeVisible();await expect(recovery.getByRole('button',{name:'Thử tải lại quyền',exact:true})).toBeEnabled();await expect(page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toHaveCount(0);await expect(nav.getByRole('button',{name:'Học bổng',exact:true})).toHaveCount(0);
  const url=page.url();state.unavailable=false;await recovery.getByRole('button',{name:'Thử tải lại quyền',exact:true}).click();await expect(page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();assert.equal(page.url(),url);assert.equal(state.calls.filter(p=>p==='/api/xac-thuc/dang-nhap').length,logins+1);
 });
 console.log('Navbar '+passed+' PASS desktop/HTTP STUB; no REAL/DB claim');
}finally{await browser.close();}
