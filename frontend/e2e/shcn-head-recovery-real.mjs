// Read-only verification of the owner's existing failed head attempt. No reconcile/sign/mutation.
import {chromium,expect as baseExpect} from '@playwright/test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {mkdir,writeFile,unlink} from 'node:fs/promises';
import {existsSync} from 'node:fs';
const expect=baseExpect.configure({timeout:30000}),origin='https://127.0.0.1:5173';
const out=path.resolve('../target/shcn-head-recovery/browser'),finish=path.join(out,'finish.flag');
await mkdir(out,{recursive:true});await unlink(finish).catch(error=>{if(error.code!=='ENOENT')throw error;});
let password=process.env.SHCN_PAIR_STAFF_PASSWORD;delete process.env.SHCN_PAIR_STAFF_PASSWORD;delete process.env.SHCN_PAIR_CV_PASSWORD;
assert.ok(password,'Existing local credential required');
const browser=await chromium.launch({channel:'chrome',headless:true,args:['--remote-debugging-port=9337']});
const context=await browser.newContext({viewport:{width:1280,height:900},locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh'}),page=await context.newPage();
const report={result:'RUNNING',origin,viewport:'1280x900',apiMocking:false,services:'REAL_AUTH_HTTPS_SQL_STORAGE',migrationApplied:false,businessWrites:[],pageErrors:[],checks:[]};
const save=()=>writeFile(path.join(out,'report.json'),JSON.stringify(report,null,2));
page.on('pageerror',error=>report.pageErrors.push(error.message));
page.on('request',request=>{if(new URL(request.url()).pathname.startsWith('/api/shcn/')&&['POST','PUT','PATCH','DELETE'].includes(request.method()))report.businessWrites.push({method:request.method(),path:new URL(request.url()).pathname});});
try{
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill('dev.truongkhoa');await page.getByLabel('Mật khẩu',{exact:true}).fill(password);
 const pending=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.request().method()==='POST');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();const login=await pending;assert.equal(login.status(),200);const token=(await login.json()).accessToken;
 await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();
 const request=async route=>page.evaluate(async({route,token})=>{const r=await fetch(route,{headers:{Authorization:'Bearer '+token}});return {status:r.status,body:await r.json()};},{route,token});
 const contexts=await request('/api/shcn/bao-cao-khoa/ngu-canh');assert.equal(contexts.status,200);assert.deepEqual([...new Set(contexts.body.items.map(c=>c.maKhoa))],['DEV-SHCN-KHOA-B']);
 const before=await request('/api/shcn/bao-cao-khoa/8/ho-so-ky');assert.equal(before.status,200);assert.equal(before.body.yeuCauKyId,'10035');assert.equal(before.body.trangThaiKy,'failed');assert.equal(before.body.choPhepKyTruongKhoa,false);assert.equal(before.body.choPhepDoiSoat,true);
 await page.goto(origin+'/shcn/bao-cao-khoa?dotId=68&maKhoa=DEV-SHCN-KHOA-B');
 await expect(page.getByRole('heading',{name:'Báo cáo tổng hợp Khoa',exact:true})).toBeVisible();await expect(page.getByLabel('Khoa',{exact:true})).toHaveCount(0);await expect(page.getByLabel('Nội dung PDF trang 1')).toBeVisible();
 await expect(page.getByRole('button',{name:'Ký số & gửi CTSV',exact:true})).toHaveCount(0);
 const recover=page.getByRole('button',{name:'Đối soát phiên ký',exact:true});await expect(recover).toHaveCount(1);await expect(recover).toBeEnabled();await recover.scrollIntoViewIfNeeded();
 await expect(page.getByText('Phiên ký gặp lỗi xử lý. Chọn Đối soát phiên ký để kiểm tra và tiếp tục phiên hiện tại.',{exact:true})).toBeVisible();
 assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),true);await page.screenshot({path:path.join(out,'head-failed-recovery-action.png'),fullPage:true});
 await page.getByRole('heading',{name:'Báo cáo tổng hợp Khoa',exact:true}).scrollIntoViewIfNeeded();await page.screenshot({path:path.join(out,'head-single-faculty.png'),fullPage:true});
 const after=await request('/api/shcn/bao-cao-khoa/8/ho-so-ky');assert.equal(after.body.version,before.body.version);assert.equal(after.body.trangThaiKy,'failed');assert.deepEqual(report.businessWrites,[]);assert.deepEqual(report.pageErrors,[]);
 report.checks.push('Head report contexts contain only FacultyB; faculty selector is absent','Failed attempt 10035 preserves first PDF and has visible enabled reconciliation beside the error; new signature is unavailable','No SHCN writes, migration or signing calls; dossier version/state unchanged');report.result='PASS';await save();console.log(JSON.stringify({result:'PASS',checks:report.checks.length,businessWrites:0,request:'10035',state:'failed',faculty:'DEV-SHCN-KHOA-B'}));
}catch(error){report.result='FAIL';report.error=String(error.message).replaceAll(password,'<redacted>');await page.screenshot({path:path.join(out,'failure.png'),fullPage:true});await save();console.error(report.error);process.exitCode=1;console.error('Retained context :9337; create finish.flag after investigation.');while(!existsSync(finish))await new Promise(resolve=>setTimeout(resolve,500));}
finally{password=undefined;await context.close();await browser.close();}
