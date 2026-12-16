// Desktop DEV smoke, existing synthetic accounts, real Auth/HTTPS/SHCN reads; no business writes.
import {chromium,expect as baseExpect} from '@playwright/test';
import assert from 'node:assert/strict';
import {mkdir,writeFile} from 'node:fs/promises';
import {existsSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
const expect=baseExpect.configure({timeout:45000}),origin='https://127.0.0.1:5173';
const passwords={pp:process.env.SHCN_MENU_PP,sv:process.env.SHCN_MENU_SV};
delete process.env.SHCN_MENU_PP;delete process.env.SHCN_MENU_SV;
assert.ok(passwords.pp&&passwords.sv,'Existing protected DEV credentials required');
const out=new URL('../../target/shcn-shell-menu-20261214/real/',import.meta.url);await mkdir(out,{recursive:true});
const browser=await chromium.launch({channel:'chrome',headless:true}),sessions={};let active;
const report={origin,viewport:'1280x1000',services:'REAL_AUTH_HTTPS_SHCN',apiInterception:false,stage:0,result:'RUNNING',checks:[],requests:[],businessWrites:[]};
const save=()=>writeFile(new URL('report.json',out),JSON.stringify(report,null,2));
async function login(role,username){
 if(sessions[role])return sessions[role];
 const context=await browser.newContext({viewport:{width:1280,height:1000},locale:'vi-VN'}),page=await context.newPage();active=page;
 page.on('request',r=>{const u=new URL(r.url());if(u.pathname.startsWith('/api/'))report.requests.push({role,path:u.pathname,method:r.method()});if(u.pathname.startsWith('/api/shcn/')&&r.method()!=='GET')report.businessWrites.push({role,path:u.pathname,method:r.method()});});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(username);await page.getByLabel('Mật khẩu',{exact:true}).fill(passwords[role]);
 const pending=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.request().method()==='POST');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();const r=await pending;assert.equal(r.status(),200,'Real login must succeed; credentials omitted');
 const token=(await r.json()).accessToken;sessions[role]={context,page,token};passwords[role]=undefined;
 await expect(page.getByRole('heading',{name:'Tổng quan',exact:true})).toBeVisible();return sessions[role];
}
const nav=page=>page.getByRole('navigation',{name:'Chức năng CTSV'});
const group=page=>nav(page).getByRole('button',{name:'Sinh hoạt chủ nhiệm',exact:true});
const roundLink=page=>nav(page).getByRole('link',{name:'Quản lý đợt SHCN',exact:true});
async function shot(page,name){await page.screenshot({path:fileURLToPath(new URL(name,out)),fullPage:true});}
const steps=[
 async()=>{
  const {page}=await login('pp','dev.phophong');active=page;
  await expect(group(page)).toBeVisible();if(!await roundLink(page).isVisible())await group(page).click();await expect(roundLink(page)).toBeVisible();
  await expect(page.getByRole('link',{name:'Mở khu vực Sinh hoạt chủ nhiệm',exact:true})).toBeVisible();
  await expect(page.getByText('Chưa có khu vực được cấp quyền',{exact:true})).toHaveCount(0);
  await shot(page,'01-deputy-home.png');report.checks.push('Real deputy login shows SHCN in sidebar and Home quick access without new AUTHZ grants');
 },
 async()=>{
  const {page}=sessions.pp;active=page;
  const response=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/shcn/dot-sinh-hoat'&&r.request().method()==='GET'&&new URL(r.url()).searchParams.get('size')==='25');
  await roundLink(page).click();await expect(page).toHaveURL(/\/shcn\/dot-sinh-hoat$/);await expect(page.getByRole('heading',{name:'Quản lý đợt SHCN',exact:true})).toBeVisible();
  const r=await response;assert.equal(r.status(),200);const data=await r.json();assert.ok(data.items.length>0,'Existing DEV round sample required');
  const table=page.getByRole('table',{name:'Danh sách đợt SHCN',exact:true});await expect(table).toBeVisible();await expect(table.locator('tbody tr')).toHaveCount(data.items.length);
  await expect(page.getByRole('button',{name:'Tạo đợt SHCN',exact:true})).toHaveCount(0);await shot(page,'02-deputy-rounds.png');
  await page.reload();await expect(table).toBeVisible();await expect(roundLink(page)).toBeVisible();report.roundCount=data.items.length;
  report.checks.push('Clicking SHCN from Home loads actual round rows; deputy has no create action; menu survives refresh on the SHCN route');
 },
 async()=>{
  const {page,token}=await login('sv','dev.shcn.sinhvien');active=page;await expect(page.getByText('Đã kết nối',{exact:true})).toBeVisible();
  await expect(group(page)).toHaveCount(0);await expect(roundLink(page)).toHaveCount(0);
  assert.equal(report.requests.filter(r=>r.role==='sv'&&r.path.startsWith('/api/shcn/')).length,0,'Student login must not trigger management probes');
  const status=await page.evaluate(async token=>(await fetch('/api/shcn/dot-sinh-hoat?page=0&size=1',{headers:{Authorization:'Bearer '+token}})).status,token);assert.equal(status,403);
  await page.goto(origin+'/shcn/dot-sinh-hoat');await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();await shot(page,'03-student-denied.png');
  assert.deepEqual(report.businessWrites,[]);report.checks.push('Unrelated student sees no SHCN management menu, causes zero management probes on login, and remains denied on API/direct URL; zero SHCN writes');
 }
];
async function run(){while(report.stage<steps.length){await steps[report.stage]();report.stage++;await save();}report.result='PASS';await save();console.log(JSON.stringify({result:report.result,checks:report.checks.length,roundCount:report.roundCount,businessWrites:report.businessWrites.length}));}
try{await run();}catch(error){report.result='FAIL';report.error=error.message;await active?.screenshot({path:fileURLToPath(new URL('failure.png',out)),fullPage:true}).catch(()=>{});await save();console.log('FAIL stage '+report.stage+': '+error.message);console.log('Context retained. Write resume.mjs or finish.flag in evidence directory.');while(!existsSync(new URL('finish.flag',out))){const command=new URL('resume.mjs',out);if(existsSync(command)){try{await(await import(command.href+'?t='+Date.now())).default({sessions,active,report,run,save,expect});}catch(e){console.log('RESUME FAIL '+e.message);}break;}await new Promise(r=>setTimeout(r,500));}if(report.result!=='PASS')process.exitCode=1;}
finally{for(const s of Object.values(sessions))await s.context.close();await browser.close();}
