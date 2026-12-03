// T03.4 daily launcher smoke. Real HTTPS/JWT/SQL; only an owned synthetic rule leaf may be created/edited.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {readFile,writeFile} from 'node:fs/promises';
import {createInterface} from 'node:readline/promises';
const origin=process.env.CTSV_FRONTEND_ORIGIN,accounts=JSON.parse(process.env.CTSV_HB_DEV_ACCOUNTS??'null'),home=process.env.CTSV_DEV_HOME;
assert.match(origin??'',/^https:\/\/127\.0\.0\.1:[0-9]+$/);assert(home&&accounts?.specialist&&accounts?.student);
const marker='SYN-HB-T034-20261130',path='/hoc-bong/kkht/quy-tac',api='/api/ctsv/hoc-bong/kkht/phien-quy-tac';
delete process.env.CTSV_HB_DEV_ACCOUNTS;
const safe=value=>{let text=String(value).replace(/eyJ[A-Za-z0-9_.-]+/g,'[TOKEN]');for(const account of Object.values(accounts))text=text.replaceAll(account.password,'[SECRET]');return text;};
const browser=await chromium.launch(process.env.CTSV_CHROME_PATH?{executablePath:process.env.CTSV_CHROME_PATH,headless:true}:{channel:'chrome',headless:true});
const actors={},passed=[];let root,leaf;
async function actor(role){
 if(actors[role])return actors[role];
 const context=await browser.newContext({viewport:{width:1280,height:950},ignoreHTTPSErrors:false}),page=await context.newPage();page.setDefaultTimeout(10000);
 const a={page,context,token:null,errors:[]};actors[role]=a;page.on('pageerror',e=>a.errors.push(e.message));
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[role].password);
 const login=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.request().method()==='POST');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();
 const response=await login;assert.equal(response.status(),200);a.token=(await response.json()).accessToken;assert(a.token);return a;
}
async function get(a,url){
 const response=await a.page.request.get(origin+url,{headers:{Authorization:'Bearer '+a.token},maxRetries:0});
 return{status:response.status(),etag:response.headers().etag,body:await response.json()};
}
async function catalogue(){
 const rows=[];for(let page=0;;page++){const value=await get(actors.specialist,api+'?formatVersion=2&page='+page+'&size=100');assert.equal(value.status,200);rows.push(...value.body.items);if(rows.length===value.body.totalElements)return rows;assert(rows.length<100100);}
}
const stages=[
 ['login-discover',async()=>{
  const cv=await actor('specialist');await expect(cv.page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();
  await cv.page.getByRole('button',{name:/Học bổng/i}).click();await cv.page.getByRole('link',{name:'Quyết định và phiên quy tắc',exact:true}).click();
  await expect(cv.page.getByRole('heading',{name:'Quyết định và phiên quy tắc',exact:true})).toBeVisible();
  const rows=await catalogue();root=rows.find(r=>r.parentVersionId===null&&r.legalBasis.startsWith('SYN-HB-V05-20261130'));
  assert(root,'Expected existing owned SYN bootstrap; never replace a user policy');
  const owned=rows.filter(r=>r.decisionNumber===marker);assert(owned.length<=1,'Ambiguous marker; no duplicate POST');
  leaf=owned[0]??null;
  if(leaf)assert(leaf.legalBasis.startsWith(marker)&&leaf.parentVersionId===root.id,'Owned leaf collision');
 }],
 ['inherit-or-reuse-readback',async()=>{
  const cv=actors.specialist,page=cv.page;
  if(!leaf){
   await page.goto(origin+path+'?phienQuyTacId='+root.id);await page.getByRole('button',{name:'Tạo phiên kế thừa',exact:true}).click();
   await page.getByLabel('Số quyết định',{exact:true}).fill(marker);await page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill(marker+' · phiên thực hành');
   await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).uncheck();
   const pending=page.waitForResponse(r=>new URL(r.url()).pathname===api&&r.request().method()==='POST');
   await page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();const response=await pending;assert.equal(response.status(),201);
   leaf=await response.json();await expect(page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên '+leaf.version);
  }else await page.goto(origin+path+'?phienQuyTacId='+leaf.id);
  const saved=await get(cv,api+'/'+leaf.id);assert.equal(saved.status,200);assert.equal(saved.body.parentVersionId,root.id);
  assert(!saved.body.conditions.some(c=>c.type==='GRADUATION_ELIGIBLE'));assert(saved.etag);
  await expect(page.getByRole('heading',{name:'Quyết định '+marker+' · Phiên '+leaf.version,exact:true})).toBeVisible();
  await expect(page.getByRole('button',{name:marker+' · Phiên '+leaf.version+' Chưa áp dụng · có thể sửa',exact:true})).toBeVisible();leaf=saved.body;
 }],
 ['edit-readback-list',async()=>{
  const cv=actors.specialist,page=cv.page;assert(leaf.editable,'Owned leaf is locked; preserve history and stop');
  await page.getByRole('button',{name:'Sửa phiên',exact:true}).click();await expect(page.getByLabel('Số quyết định',{exact:true})).not.toBeEditable();
  await expect(page.getByLabel('Điều kiện tốt nghiệp',{exact:true})).toHaveCount(0);
  await page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill(marker+' · phiên thực hành đã sửa');
  await page.getByLabel('Hệ số học phí mức A',{exact:true}).fill('1,6');
  const pending=page.waitForResponse(r=>new URL(r.url()).pathname===api+'/'+leaf.id&&r.request().method()==='PUT');
  await page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();assert.equal((await pending).status(),200);
  await expect(page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên '+leaf.version);
  const saved=await get(cv,api+'/'+leaf.id);assert.equal(saved.status,200);assert.equal(saved.body.levels.A.tuitionMultiplier,'1.6000');assert.equal(saved.body.parentVersionId,root.id);
  assert.equal(saved.body.legalBasis,marker+' · phiên thực hành đã sửa');assert.equal((await catalogue()).find(r=>r.id===leaf.id).legalBasis,saved.body.legalBasis);
  await expect(page.getByText(saved.body.legalBasis,{exact:true})).toBeVisible();leaf=saved.body;
 }],
 ['history-parent-mobile',async()=>{
  const page=actors.specialist.page;await page.getByRole('button',{name:'Xem phiên cha',exact:true}).click();
  await expect(page.getByRole('heading',{name:'Quyết định '+root.decisionNumber+' · Phiên '+root.version,exact:true})).toBeVisible();
  await expect(page.getByRole('button',{name:'Sửa phiên',exact:true})).toHaveCount(0);
  await page.setViewportSize({width:390,height:844});await page.goto(origin+path+'?phienQuyTacId='+leaf.id);
  await expect(page.getByRole('button',{name:'Sửa phiên',exact:true})).toBeVisible();assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
 }],
 ['student-route-api-denied',async()=>{
  const sv=await actor('student');await expect(sv.page.getByRole('button',{name:/Học bổng/i})).toHaveCount(0);
  await sv.page.goto(origin+path);await expect(sv.page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();
  assert.equal((await get(sv,api+'/'+leaf.id)).status,403);
 }],
];
let index=0;const terminal=createInterface({input:process.stdin,output:process.stdout});
try{
 while(index<stages.length){
  const [name,work]=stages[index];try{await work();passed.push(name);console.log(name+' PASS (DEV HTTPS/JWT/SQL REAL)');index++;}
  catch(error){console.error(name+' FAIL: '+safe(error.message));if(process.env.CTSV_HB_KEEP_ON_FAILURE!=='1')throw error;
   if((await terminal.question('Browser context retained. Enter retry after diagnosis, or stop: ')).trim()!=='retry')throw error;}
 }
 for(const a of Object.values(actors)){assert.deepEqual(a.errors,[]);await a.page.getByRole('button',{name:'Đăng xuất',exact:true}).click();await expect(a.page.getByRole('heading',{name:'Đăng nhập CTSV',exact:true})).toBeVisible();a.token=null;}
 await writeFile(home+'/hocbong-t034-smoke.json',JSON.stringify({at:new Date().toISOString(),origin,database:'ctsv_dev',marker,rootId:root.id,leafId:leaf.id,passed,real:'HTTPS/JWT/Tomcat/HB/SQL'}));
 console.log(passed.length+' DEV stages PASS; owned leaf='+leaf.id+'; no CSV/account/schema changes.');
}finally{terminal.close();await browser.close();}
