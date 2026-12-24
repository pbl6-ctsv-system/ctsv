// Real desktop DEV smoke: native login, live Auth/Foundation/SQL, no API fixtures.
// Business operations are read-only. No credential/token/storage-state file is produced.
import {chromium, expect as baseExpect} from '@playwright/test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {mkdir,writeFile,unlink} from 'node:fs/promises';
import {existsSync} from 'node:fs';

const expect=baseExpect.configure({timeout:30000});
const origin='https://127.0.0.1:5173';
const out=path.resolve('target/shcn-authz-rollout-20261223/browser');
const credentials=JSON.parse(process.env.SHCN_AUTHZ_DEV_CREDENTIALS||'{}');
delete process.env.SHCN_AUTHZ_DEV_CREDENTIALS;
const discovery=process.argv.includes('--discover');
const cases=[
 {role:'specialist',user:'11088',paths:['/shcn/phan-cong-tong-hop','/shcn/dot-sinh-hoat','/shcn/bao-cao-khoa','/shcn/kien-nghi'],open:'/shcn/dot-sinh-hoat',heading:'Quản lý đợt SHCN',api:'/api/shcn/dot-sinh-hoat'},
 {role:'deputy',user:'10355',paths:['/shcn/phan-cong-tong-hop','/shcn/dot-sinh-hoat'],open:'/shcn/phan-cong-tong-hop',heading:'Xác nhận phân công GVCN',api:'/api/shcn/phan-cong-tong-hop'},
 {role:'bgh',user:'10130',paths:['/shcn/phan-cong-tong-hop'],open:'/shcn/phan-cong-tong-hop',heading:'Ký số phân công GVCN',api:'/api/shcn/phan-cong-tong-hop'},
 {role:'head',user:'11333',paths:['/shcn/phan-cong-gvcn','/shcn/bao-cao-khoa'],open:'/shcn/phan-cong-gvcn',heading:'Phân công GVCN',api:'/api/shcn/khoa/phan-cong'},
 {role:'president',user:'123230213',paths:['/shcn/lich-hop','/shcn/bien-ban-lop'],open:'/shcn/bien-ban-lop',heading:'Biên bản cấp lớp',api:'/api/shcn/bien-ban-lop'},
 {role:'student',user:'123230108',paths:['/shcn/lich-hop'],open:'/shcn/lich-hop',heading:'Lịch sinh hoạt của tôi',api:'/api/shcn/lich-cua-toi'},
 {role:'teacher-before-effective-assignment',user:'10125',paths:[],open:null},
];
const allPaths=['/shcn/phan-cong-tong-hop','/shcn/dot-sinh-hoat','/shcn/bao-cao-khoa','/shcn/kien-nghi','/shcn/phan-cong-gvcn','/shcn/lich-hop','/shcn/bien-ban-lop'];
const report={kind:'REAL_DESKTOP_HTTPS_SQL',origin,apiInterception:false,viewport:'1440x900',checks:[],businessWrites:[],pageErrors:[],cases:[],status:'RUNNING'};
await mkdir(out,{recursive:true});
const finish=path.join(out,'continue-after-failure.flag');
await unlink(finish).catch(error=>{if(error.code!=='ENOENT')throw error;});
const browser=await chromium.launch({channel:'chrome',headless:true,args:['--remote-debugging-port=9338','--remote-debugging-address=127.0.0.1']});
let activePage;
function redact(value){
 let result=String(value);
 for(const secret of Object.values(credentials))if(secret)result=result.replaceAll(secret,'<redacted>');
 return result.replace(/Bearer\s+[A-Za-z0-9_.-]+/g,'Bearer <redacted>');
}
try{
 for(const item of discovery?cases.slice(0,1):cases){
  assert.ok(credentials[item.user],'Credential must be provided in memory for '+item.role);
  const context=await browser.newContext({viewport:{width:1440,height:900},locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh'});
  const page=await context.newPage();activePage=page;
  page.on('pageerror',error=>report.pageErrors.push(redact(error.message)));
  page.on('request',request=>{
   const url=new URL(request.url());
   if(url.pathname.startsWith('/api/shcn/')&&['POST','PUT','PATCH','DELETE'].includes(request.method()))report.businessWrites.push({method:request.method(),path:url.pathname});
  });
  await page.goto(origin);
  await expect(page.getByLabel('Tên đăng nhập',{exact:true})).toBeVisible();
  await page.getByLabel('Tên đăng nhập',{exact:true}).fill(item.user);
  await page.getByLabel('Mật khẩu',{exact:true}).fill(credentials[item.user]);
  const loggedIn=page.waitForResponse(response=>new URL(response.url()).pathname==='/api/xac-thuc/dang-nhap'&&response.request().method()==='POST');
  await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();
  assert.equal((await loggedIn).status(),200,'Live login '+item.role);
  await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();
  const nav=page.getByRole('navigation',{name:'Chức năng CTSV'});
  await expect(nav).toBeVisible();
  const group=nav.getByRole('button',{name:'Sinh hoạt chủ nhiệm',exact:true});
  if(item.paths.length){
   await expect(group).toBeVisible();
   if(await group.getAttribute('aria-expanded')!=='true')await group.click();
  }else{
   await expect(group).toHaveCount(0);
  }
  for(const url of allPaths)await expect(nav.locator('a[href="'+url+'"]')).toHaveCount(item.paths.includes(url)?1:0);
  const visibleLinks=await nav.locator('a[href^="/shcn/"]').evaluateAll(links=>links.map(a=>({path:a.getAttribute('href'),label:a.textContent?.trim()})));
  report.cases.push({role:item.role,username:item.user,visibleLinks});
  if(discovery){
   await page.screenshot({path:path.join(out,'discovery.png'),fullPage:true});
   report.checks.push('Live DOM discovery and actual navigation links');
   await context.close();
   continue;
  }
  if(item.open){
   const loaded=page.waitForResponse(response=>new URL(response.url()).pathname===item.api&&response.request().method()==='GET');
   await nav.locator('a[href="'+item.open+'"]').click();
   assert.equal((await loaded).status(),200,'Live page API '+item.role);
   await expect(page.getByRole('heading',{name:item.heading,exact:true})).toBeVisible();
   await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toHaveCount(0);
   await page.screenshot({path:path.join(out,item.role+'-allowed.png'),fullPage:true});
  }
  if(['specialist','deputy','bgh','head','student','teacher-before-effective-assignment'].includes(item.role)){
   await page.goto(origin+'/shcn/bien-ban-lop');
   await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();
   await expect(page.getByRole('table')).toHaveCount(0);
  }
  await page.screenshot({path:path.join(out,item.role+'.png'),fullPage:true});
  report.checks.push(item.role+': correct menu, allowed navigation and direct-URL policy');
  await context.close();
 }
 assert.deepEqual(report.businessWrites,[],'No SHCN business writes during browser verification');
 assert.deepEqual(report.pageErrors,[],'No page JavaScript errors');
 report.status='PASS';
 console.log(JSON.stringify({status:'PASS',cases:report.cases.length,kind:report.kind,businessWrites:0}));
}catch(error){
 report.status='FAIL';report.error=redact(error.message);
 if(activePage&&!activePage.isClosed())await activePage.screenshot({path:path.join(out,'failure.png'),fullPage:true}).catch(()=>{});
 if(activePage&&!activePage.isClosed())report.failureText=redact(await activePage.locator('body').innerText().catch(()=>''));
 await writeFile(path.join(out,discovery?'discovery.json':'report.json'),JSON.stringify(report,null,2));
 console.error(report.error);process.exitCode=1;
 console.error('Context retained on loopback CDP 9338 for investigation; close with the owned continue-after-failure.flag.');
 while(!existsSync(finish))await new Promise(resolve=>setTimeout(resolve,1000));
}finally{
 await writeFile(path.join(out,discovery?'discovery.json':'report.json'),JSON.stringify(report,null,2));
 await browser.close();
 for(const key of Object.keys(credentials))credentials[key]=undefined;
}
