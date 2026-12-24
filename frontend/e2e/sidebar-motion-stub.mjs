// Real shared shell with synthetic permissions; every API request is blocked.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5191';
const html='<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>Sidebar CTSV</title><body><div id="root"></div><script type="module" src="/e2e/sidebar-motion-harness.tsx"></script></body></html>';
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
async function check(name,options,work){
 const context=await browser.newContext({viewport:{width:1440,height:900},...options}),page=await context.newPage(),errors=[],requests=[];
 page.setDefaultTimeout(8000);page.on('pageerror',e=>errors.push(e.message));
 await page.route(url=>url.pathname.startsWith('/api/'),route=>{requests.push(route.request().url());return route.abort();});
 await page.route('**/e2e/sidebar-motion-fixture**',route=>route.fulfill({contentType:'text/html',body:html}));
 try{
  await page.goto(origin+'/e2e/sidebar-motion-fixture');
  await page.getByRole('heading',{name:'Nội dung kiểm thử sidebar'}).waitFor();
  await work(page);assert.deepEqual(errors,[]);assert.deepEqual(requests,[]);passed++;console.log(name+' PASS');
 }catch(error){console.error('Page errors:',errors);console.error((await page.locator('body').innerText()).slice(0,1600));throw error;}finally{await context.close();}
}
const nav=page=>page.getByRole('navigation',{name:'Chức năng CTSV',exact:true});
const sidebar=page=>page.getByRole('complementary',{name:'Không gian làm việc',exact:true});
const toggle=page=>page.getByRole('button',{name:/^(Thu gọn|Mở rộng) thanh điều hướng$/});
async function aligned(page,selector='[aria-current="page"]'){
 await expect.poll(()=>nav(page).evaluate((element,selector)=>{
  const target=Array.from(element.querySelectorAll(selector)).find(row=>row.getClientRects().length);
  const indicator=element.querySelector('[data-sidebar-highlight]');if(!target||!indicator)return false;
  const a=target.getBoundingClientRect(),b=indicator.getBoundingClientRect();
  return ['x','y','width','height'].every(key=>Math.abs(a[key]-b[key])<1.5);
 },selector)).toBe(true);
}
async function width(page,value){await expect.poll(async()=>Math.round((await sidebar(page).boundingBox()).width)).toBe(value);}
async function noOverflow(page){assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));}
try{
 for(const colorScheme of ['light','dark'])await check('SB01-'+colorScheme+'-system-colors-routes-and-active-highlight',{colorScheme},async page=>{
  await aligned(page);
  assert.deepEqual(await nav(page).locator('a').evaluateAll(rows=>rows.map(row=>row.getAttribute('href'))),await page.evaluate(()=>window.__sidebar.groups.flatMap(group=>group.kind==='link'?[group.href]:group.items.map(item=>item.href))));
  const link=nav(page).getByRole('link',{name:'Cấu hình nhóm CTĐT',exact:true});await link.click();
  await expect(link).toHaveAttribute('aria-current','page');await aligned(page);
  await expect(page.locator('#ctsv-main')).toBeFocused();assert.deepEqual(await page.evaluate(()=>window.__sidebar.state.navigations),['/quan-ly/hoc-bong/nhom-ctdt']);
  const colors=await nav(page).locator('[data-sidebar-highlight]').evaluate(e=>({background:getComputedStyle(e).backgroundColor,surface:getComputedStyle(e).getPropertyValue('--color-surface').trim()}));
  assert.equal(colors.background,'rgb(255, 255, 255)');await noOverflow(page);
 });
 for(const viewport of [{width:1440,height:900},{width:1024,height:800}])await check('SB02-collapse-expand-'+viewport.width,{viewport},async page=>{
  const original=viewport.width===1440?244:218;await width(page,original);
  const motion=await toggle(page).evaluate(e=>({duration:getComputedStyle(e.parentElement).transitionDuration,radius:getComputedStyle(e).borderRadius}));assert.equal(motion.duration,'0.4s');assert.equal(motion.radius,'50%');
  const commits=await page.evaluate(()=>window.__sidebar.state.commits);
  await toggle(page).click();await expect(toggle(page)).toHaveAttribute('aria-expanded','false');await width(page,72);await aligned(page,'[data-active-group="true"]');
  assert((await page.evaluate(()=>window.__sidebar.state.commits))-commits<=3,'Resize geometry must not cause React commits on each animation frame');
  assert.equal(await page.evaluate(()=>localStorage.getItem('ctsv.ui.sidebar-collapsed')),'true');
  const text=nav(page).getByRole('button',{name:'Học bổng',exact:true}).locator('span').first();await expect(text).toHaveCSS('opacity','0');
  await page.reload();await expect(toggle(page)).toHaveAttribute('aria-expanded','false');await width(page,72);
  await nav(page).getByRole('button',{name:'Học bổng',exact:true}).click();await expect(toggle(page)).toHaveAttribute('aria-expanded','true');await width(page,original);await aligned(page);
  await expect(nav(page).getByRole('link',{name:'Đợt xét KKHT',exact:true})).toBeVisible();await noOverflow(page);
 });
 await check('SB03-keyboard-and-modified-links',{},async page=>{
  const home=nav(page).getByRole('link',{name:'Tổng quan',exact:true});await home.focus();await page.keyboard.press('ArrowDown');
  await expect(nav(page).getByRole('button',{name:'Điểm rèn luyện',exact:true})).toBeFocused();await page.keyboard.press('ArrowUp');await expect(home).toBeFocused();
  const skipped=await home.evaluate(element=>{let prevented;document.addEventListener('click',event=>{prevented=event.defaultPrevented;event.preventDefault();},{once:true});element.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,ctrlKey:true,button:0}));return prevented;});
  assert.equal(skipped,false);assert.deepEqual(await page.evaluate(()=>window.__sidebar.state.navigations),[]);
  await page.keyboard.press('Enter');await expect(home).toHaveAttribute('aria-current','page');await aligned(page);await expect(page.locator('#ctsv-main')).toBeFocused();
 });
 for(const viewport of [{width:390,height:850},{width:900,height:900}])await check('SB04-mobile-menu-'+viewport.width,{viewport},async page=>{
  await expect(toggle(page)).toBeHidden();const mobile=page.getByRole('button',{name:'Mở menu',exact:true});await mobile.click();await aligned(page);
  await nav(page).getByRole('link',{name:'Cấu hình nhóm CTĐT',exact:true}).click();await expect(mobile).toHaveAttribute('aria-expanded','false');await expect(page.locator('#ctsv-main')).toBeFocused();
  await mobile.click();await nav(page).getByRole('link',{name:'Cấu hình nhóm CTĐT',exact:true}).focus();await page.keyboard.press('Escape');await expect(mobile).toBeFocused();await expect(mobile).toHaveAttribute('aria-expanded','false');await noOverflow(page);
 });
 await check('SB05-reduced-motion-final-states',{reducedMotion:'reduce'},async page=>{
  for(const collapsed of [true,false]){
   await toggle(page).click();await width(page,collapsed?72:244);await aligned(page,collapsed?'[data-active-group="true"]':'[aria-current="page"]');
   const durations=await sidebar(page).evaluate(element=>[element.parentElement,element.parentElement.querySelector('button'),...element.querySelectorAll('a span,button span,[data-sidebar-highlight]')].filter(Boolean).map(e=>getComputedStyle(e).transitionDuration));
   assert(durations.every(duration=>duration.split(',').every(value=>parseFloat(value)===0)),JSON.stringify(durations));
  }
 });
 await check('SB06-permission-change-removes-old-menu-and-highlight',{},async page=>{
  await aligned(page);await page.evaluate(()=>window.__sidebar.revoke());
  await expect(nav(page).getByRole('link',{name:'Đợt xét KKHT',exact:true})).toHaveCount(0);
  await expect(nav(page).getByRole('button',{name:'Học bổng',exact:true})).toHaveCount(0);
  await expect(nav(page).locator('[data-sidebar-highlight]')).toBeHidden();
  const student=nav(page).getByRole('link',{name:/Học bổng/});await expect(student).toContainText('Chỉ xem lịch sử');assert.equal(await student.getAttribute('href'),'/ca-nhan/hoc-bong?roundLifecycle=HISTORY');
  await student.click();await aligned(page);assert.equal((await page.evaluate(()=>window.__sidebar.state.navigations)).at(-1),'/ca-nhan/hoc-bong?roundLifecycle=HISTORY');
 });
 await check('SB07-scroll-reflow-and-zoom-keep-highlight-aligned',{},async page=>{
  await aligned(page);await nav(page).getByRole('button',{name:'Điểm rèn luyện',exact:true}).click();await aligned(page);
  await nav(page).getByRole('button',{name:'Miễn giảm học phí',exact:true}).click();await nav(page).evaluate(e=>e.scrollTop=80);await aligned(page);
  await page.evaluate(()=>document.body.style.zoom='2');await aligned(page);await noOverflow(page);
 });
 await check('SB08-account-notification-and-skip-link-still-work',{},async page=>{
  await page.getByRole('button',{name:'Thông báo',exact:true}).click();await expect(page.getByRole('dialog',{name:'Thông báo',exact:true})).toBeVisible();await page.keyboard.press('Escape');await expect(page.getByRole('button',{name:'Thông báo',exact:true})).toBeFocused();
  await page.getByRole('button',{name:'Đổi mật khẩu',exact:true}).click();await page.getByRole('button',{name:'Đăng xuất',exact:true}).click();assert.equal(await page.evaluate(()=>window.__sidebar.state.passwordChanges),1);assert.equal(await page.evaluate(()=>window.__sidebar.state.logouts),1);
  const skip=page.getByRole('link',{name:'Đến nội dung chính',exact:true});await skip.focus();await page.keyboard.press('Enter');await expect(page.locator('#ctsv-main')).toBeFocused();
 });
 console.log(passed+' shared sidebar browser cases PASS; synthetic permissions, no API/DB.');
}finally{await browser.close();}
