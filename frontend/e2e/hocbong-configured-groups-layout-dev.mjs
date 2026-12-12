// Desktop daily launcher REAL; owned NCTDT group/scope edits only. No screenshots, token files or interceptions.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createInterface} from 'node:readline/promises';
const accounts=JSON.parse(process.env.CTSV_HB_DEV_ACCOUNTS),fixture=JSON.parse(process.env.CTSV_HB_DEV_FIXTURE),published=JSON.parse(process.env.CTSV_HB_DEV_PUBLISHED);
for(const k of ['CTSV_HB_DEV_ACCOUNTS','CTSV_HB_DEV_FIXTURE','CTSV_HB_DEV_PUBLISHED'])delete process.env[k];
assert.equal(fixture.Database,'ctsv_dev');assert.equal(fixture.Marker,'SYN-HB-NCTDT-20261212');assert.equal(published.Marker,fixture.Marker);
const origin=process.env.CTSV_FRONTEND_ORIGIN,media='application/vnd.ctsv.hocbong.configured-groups-1+json',api='/api/ctsv/hoc-bong/quan-ly',route='/quan-ly/hoc-bong/dot-xet';
const browser=await chromium.launch({channel:'chrome',headless:true}),actors=[],passed=[];let stage='login';
const safe=value=>Object.values(accounts).reduce((s,a)=>s.replaceAll(a.password,'[REDACTED]'),String(value)).replace(/eyJ[A-Za-z0-9_.-]+/g,'[REDACTED_JWT]');
async function actor(role){
 const context=await browser.newContext({viewport:{width:1600,height:1000}}),page=await context.newPage(),a={context,page,token:null,errors:[]};actors.push(a);page.setDefaultTimeout(20000);
 page.on('pageerror',e=>a.errors.push(e.message));page.on('response',async r=>{if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(new URL(r.url()).pathname)&&r.status()===200)a.token=(await r.json()).accessToken;});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[role].password);
 await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();assert(a.token);return a;
}
async function get(a,path){const r=await a.page.request.get(origin+path,{headers:{Authorization:'Bearer '+a.token,Accept:media},maxRetries:0});assert.equal(r.status(),200);return r.json();}


try{
 const cv=await actor('specialist'),p=cv.page;await p.setViewportSize({width:1280,height:880});
 stage='home-spacing';await p.getByRole('navigation',{name:'Chức năng CTSV',exact:true}).getByRole('link',{name:'Tổng quan',exact:true}).click();const home=p.getByRole('heading',{name:'Tổng quan',exact:true});await expect(home).toBeVisible();const homeBox=await home.boundingBox();assert(homeBox);
 const measures=[];
 for(const [path,title] of [['/quan-ly/hoc-bong/nhom-ctdt','Cấu hình nhóm CTĐT'],['/quan-ly/hoc-bong/quy-tac','Quyết định và phiên quy tắc'],['/quan-ly/hoc-bong/dot-xet?hocKyId='+fixture.SemesterId,'Danh sách đợt xét']]){
  stage='heading-alignment-'+title;await p.goto(origin+path);const h=p.getByRole('heading',{name:title,exact:true});await expect(h).toBeVisible();const b=await h.boundingBox();assert(b);measures.push({title,left:b.x,homeLeft:homeBox.x});assert(Math.abs(b.x-homeBox.x)<=2,JSON.stringify(measures));
 }
 stage='long-round-form-wheel';await p.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();const form=p.getByRole('form',{name:'Tạo đợt xét KKHT',exact:true});await expect(form).toBeVisible();await form.getByRole('combobox',{name:'Quyết định',exact:true}).selectOption('1414/QĐ-ĐHBK');await form.getByRole('combobox',{name:'Phiên quy tắc',exact:true}).selectOption(fixture.RuleVersionId);await expect(form.getByRole('region',{name:'Nội dung phiên quy tắc',exact:true})).toBeVisible();const footer=form.getByRole('button',{name:'Tạo đợt xét',exact:true});const scroll=p.locator('[data-hb-viewport]');await expect(scroll).toBeVisible();const before=await scroll.evaluate(e=>({top:e.scrollTop,height:e.clientHeight,full:e.scrollHeight}));assert(before.full>before.height,'Regression needs a form taller than the viewport');await p.mouse.move(900,650);await p.mouse.wheel(0,1800);await expect.poll(()=>scroll.evaluate(e=>e.scrollTop)).toBeGreaterThan(before.top);const b=await footer.boundingBox();assert(b&&b.y>=0&&b.y+b.height<=880,'Save button must be reachable by wheel, not clipped by a hidden ancestor');await expect(footer).toBeVisible();passed.push('three-screen-left-alignment','long-create-form-wheel-to-save');
 stage='sticky-detail-header';await p.goto(origin+route+'?hocKyId='+fixture.SemesterId+'&dotXetId='+published.RoundId+'&manHinh=chay-xet&lanXetId='+published.RunId);const header=p.locator('[data-hb-round-header]');await expect(p.getByRole('region',{name:'Kết quả sinh viên',exact:true})).toBeVisible();await expect(header).toBeVisible();await p.setViewportSize({width:1280,height:640});await p.mouse.move(900,550);await p.mouse.wheel(0,1600);await expect.poll(()=>p.locator('[data-hb-viewport]').evaluate(e=>e.scrollTop)).toBeGreaterThan(0);const hb=await header.boundingBox();assert(hb&&hb.y>=0&&hb.y<40);passed.push('round-title-and-tabs-stay-visible');
 assert.deepEqual(cv.errors,[]);console.log('NCTDT DEV layout '+JSON.stringify({origin,database:'ctsv_dev',viewport:'1280x880 desktop',measures,stages:passed,writes:0}));
}catch(e){console.error('NCTDT layout '+stage+' FAIL '+safe(e.message));for(const a of actors)console.error(JSON.stringify({url:a.page.url(),headings:await a.page.getByRole('heading').allTextContents(),layout:await a.page.locator('main').evaluate(e=>{const r=e.getBoundingClientRect();return{x:r.x,y:r.y,height:r.height,client:e.clientHeight,scroll:e.scrollHeight,overflow:getComputedStyle(e).overflow}})}));const input=createInterface({input:process.stdin,output:process.stdout});await input.question('Context retained for investigation. Enter to close.\n');input.close();process.exitCode=1;}
finally{for(const a of actors){try{await a.page.getByRole('button',{name:'Đăng xuất',exact:true}).click({timeout:3000});}catch{}a.token=null;await a.context.close();}await browser.close();}
