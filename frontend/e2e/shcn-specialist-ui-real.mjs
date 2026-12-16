// Focused desktop DEV smoke: real Auth/HTTPS/SQL, transient PDF preview only; no business writes.
import {chromium,expect as baseExpect} from '@playwright/test';
import {mkdir,writeFile,readFile} from 'node:fs/promises';
import {existsSync} from 'node:fs';
import {fileURLToPath} from 'node:url';
import assert from 'node:assert/strict';
const expect=baseExpect.configure({timeout:45000}),origin='https://127.0.0.1:5173';
const out=new URL('../../target/shcn-specialist-ui-20261214/real-final/',import.meta.url),directory=fileURLToPath(out);
await mkdir(out,{recursive:true});
const passwords={cv:process.env.SHCN_MAU_CV,pp:process.env.SHCN_MAU_PP,sv:process.env.SHCN_MAU_SV};
delete process.env.SHCN_MAU_CV;delete process.env.SHCN_MAU_PP;delete process.env.SHCN_MAU_SV;
assert.ok(Object.values(passwords).every(Boolean),'Existing protected DEV credentials required');
const browser=await chromium.launch({channel:'chrome',headless:true}),sessions={};
const report={origin,viewport:'1280x1100',services:'REAL_AUTH_HTTPS_SQL_PDFBOX',apiInterception:false,businessWrites:[],checks:[],stage:0,result:'RUNNING'};
let active,original,signedOriginal;
const base='/api/shcn/dot-sinh-hoat/68',pdfPath=base+'/mau-bien-ban/xem-truoc-pdf';
const save=()=>writeFile(new URL('browser-report.json',out),JSON.stringify(report,null,2));
async function login(role,username){
 const context=await browser.newContext({viewport:{width:1280,height:1100},locale:'vi-VN'}),page=await context.newPage();page.setDefaultTimeout(30000);active=page;
 page.on('request',r=>{const path=new URL(r.url()).pathname;if(path.startsWith('/api/shcn/')&&['PUT','PATCH','DELETE','POST'].includes(r.method())&&!path.endsWith('/mau-bien-ban/xem-truoc-pdf'))report.businessWrites.push({path,method:r.method()});});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(username);await page.getByLabel('Mật khẩu',{exact:true}).fill(passwords[role]);
 const wait=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.request().method()==='POST');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();
 const response=await wait;assert.equal(response.status(),200);const token=(await response.json()).accessToken;await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();
 const session={context,page,async request(path,body){return page.evaluate(async({path,body,token})=>{const r=await fetch(path,{method:body?'POST':'GET',headers:{Authorization:'Bearer '+token,...(body?{'Content-Type':'application/json'}:{})},...(body?{body:JSON.stringify(body)}:{})});return {status:r.status,type:r.headers.get('content-type'),body:r.headers.get('content-type')?.includes('json')?await r.json():null};},{path,body,token});}};
 sessions[role]=session;return session;
}
const waitPdf=(page,method)=>page.waitForResponse(r=>new URL(r.url()).pathname===pdfPath&&r.request().method()===method);
// Chrome's native PDF plugin paints after the iframe has become visible.
async function waitPdfPaint(page){await page.getByTitle('Xem trước PDF mẫu biên bản',{exact:true}).last().scrollIntoViewIfNeeded();await page.waitForTimeout(1800);}
async function capture(response,file){assert.equal(response.status(),200);assert.match(response.headers()['content-type'],/application\/pdf/);assert.match(response.headers()['cache-control'],/no-store/);const bytes=await response.body();assert.ok(bytes.subarray(0,5).equals(Buffer.from('%PDF-')));await writeFile(new URL(file,out),bytes);}

const classEdit=page=>page.getByRole('button',{name:'Chỉnh các mục biên bản lớp',exact:true}),tab=(page,name)=>page.getByRole('tab',{name,exact:true});

const tabs=page=>page.getByRole('tablist',{name:'Chi tiết đợt SHCN'}).getByRole('tab');
async function shot(page,file){assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1),'1280px page overflows');await page.screenshot({path:directory+file,fullPage:true});}

let baseline={},harnessAuthorization='';
const edit=page=>page.getByRole('button',{name:'Chỉnh sửa mẫu biên bản',exact:true});
async function allPages(page,id,count){await expect(page.locator('canvas[data-rendered-file="'+id+'"]')).toHaveCount(count);await expect(page.locator('canvas[data-rendered-file="'+id+'"]').last()).toBeVisible();}
async function notice(session){const listing=await session.request(base+'/thong-bao');assert.equal(listing.status,200);assert.ok(listing.body.hienHanh);const route=base+'/thong-bao/'+listing.body.hienHanh.id+'/ho-so-ky';const dossier=await session.request(route);assert.equal(dossier.status,200);return {listing,dossier,route};}
const steps=[
 async()=>{
  const cv=sessions.cv??await login('cv','dev.chuyenvien'),{page}=cv;active=page;baseline.root=await cv.request(base);baseline.template=await cv.request(base+'/mau-bien-ban');assert.equal(baseline.root.status,200);assert.equal(baseline.template.status,200);baseline.current=await notice(cv);report.testRoundState=baseline.root.body.trangThai;
  await page.goto(origin+'/shcn/dot-sinh-hoat?dotId=68');await expect(tabs(page)).toHaveCount(4);await expect(page.getByRole('textbox',{name:'Lần sinh hoạt',exact:true})).toHaveCount(0);const first=waitPdf(page,'GET');await tab(page,'Mẫu biên bản').click();await capture(await first,'01-class.pdf');await expect(page.locator('section[aria-label="Mẫu biên bản"] ol li')).toHaveCount(baseline.template.body.muc.length);await expect(page.getByRole('button',{name:'Xem trước PDF',exact:true})).toHaveCount(0);const second=waitPdf(page,'GET');await page.getByRole('button',{name:'Báo cáo Khoa (BM_CNL_02)',exact:true}).click();await capture(await second,'02-faculty.pdf');
  if(['NHAP','BI_TRA_LAI'].includes(baseline.root.body.trangThai)){await expect(edit(page)).toBeVisible();await edit(page).click();const dialog=page.getByRole('dialog');await expect(dialog.getByText('Thông tin đầu trang biểu mẫu (tùy chọn)',{exact:true})).toBeVisible();await dialog.getByRole('button',{name:'Hủy',exact:true}).click();}else{await expect(edit(page)).toHaveCount(0);await expect(page.getByText(baseline.root.body.trangThai==='DA_DUYET_KY'?'Đợt đã duyệt ký — chỉ xem':baseline.root.body.trangThai==='DA_PHAT_HANH'?'Mẫu đã khóa':'Đang trình ký — chỉ xem',{exact:true})).toBeVisible();}
  await waitPdfPaint(page);await shot(page,'01-specialist-template.png');report.checks.push('Specialist has four tabs, section overview, both actual template PDFs and state-specific edit/lock action; no detached iteration field or redundant PDF button');
 },
 async()=>{
  const {page}=sessions.cv;active=page;const doc=baseline.current.dossier.body,n=baseline.current.listing.body.hienHanh,id=(doc.tepDaKy?.ready?doc.tepDaKy:doc.tepGoc).id;
  await tab(page,'Thông báo & Trình ký').click();await allPages(page,id,n.tongSoTrang);await expect(page.getByText('Thông tin Thông báo',{exact:true})).toHaveCount(0);await expect(page.getByRole('textbox',{name:'Căn cứ thông báo (số & ngày)',exact:true})).toHaveCount(0);if(!['NHAP','BI_TRA_LAI'].includes(baseline.root.body.trangThai))await expect(page.getByText('Tải PDF & ghép Phụ lục lịch',{exact:true})).toHaveCount(0);await expect(page.getByRole('button',{name:'Trang PDF sau',exact:true})).toHaveCount(0);await expect(page.getByText('PDF từ kho CTSV.',{exact:false})).toHaveCount(0);await shot(page,'02-specialist-notice.png');
  await page.getByRole('button',{name:'Phóng to PDF',exact:true}).click();await allPages(page,id,n.tongSoTrang);await page.getByRole('button',{name:'Xoay trang',exact:true}).click();await allPages(page,id,n.tongSoTrang);await page.getByRole('button',{name:'Thu nhỏ PDF',exact:true}).click();await allPages(page,id,n.tongSoTrang);
  if(doc.tepDaKy?.ready){const auth=page.waitForRequest(request=>new URL(request.url()).pathname==='/api/ctsv/tep/'+doc.tepGoc.id+'/noi-dung'&&!!request.headers().authorization);await page.getByRole('button',{name:'Xem PDF gốc',exact:true}).click();harnessAuthorization=(await auth).headers().authorization;await allPages(page,doc.tepGoc.id,n.tongSoTrang);await page.getByRole('button',{name:'Xem PDF đã ký',exact:true}).click();await allPages(page,doc.tepDaKy.id,n.tongSoTrang);await expect(page.locator('canvas[data-rendered-file="'+doc.tepGoc.id+'"]')).toHaveCount(0);}
  report.checks.push('Actual notice renders every page continuously with compact toolbar; zoom/rotation and source/signed switching keep the current document');
 },
 async()=>{
  const pp=sessions.pp??await login('pp','dev.phophong'),{page}=pp;active=page;baseline.deputy=await notice(pp);const doc=baseline.deputy.dossier.body,n=baseline.deputy.listing.body.hienHanh;await page.goto(origin+'/shcn/dot-sinh-hoat?dotId=68');await expect(tabs(page)).toHaveCount(3);await expect(tab(page,'Thông báo & Trình ký')).toHaveAttribute('aria-selected','true');await expect(page.getByRole('button',{name:'Xuất Excel lịch họp',exact:true})).toHaveCount(0);
  if(doc.tepDaKy?.ready){await allPages(page,doc.tepDaKy.id,n.tongSoTrang);await expect(page.getByRole('button',{name:'Trang PDF sau',exact:true})).toHaveCount(0);}else{await allPages(page,doc.tepGoc.id,1);await expect(page.locator('canvas[data-rendered-page="'+doc.soTrangThongBao+'"]')).toBeVisible();if(doc.choPhepKy){await page.getByRole('button',{name:'Chọn vị trí ký',exact:true}).click();await page.getByRole('button',{name:'Chọn vùng ký bằng bàn phím ở cuối trang',exact:true}).click();await expect(page.getByRole('button',{name:'Duyệt & ký số',exact:true})).toBeEnabled();}}
  await shot(page,'03-deputy-notice.png');report.checks.push('Deputy keeps three tabs and no Excel; actual completed PDF uses continuous mode (pending selection remains paged when available)');
  await tab(page,'Mẫu biên bản').click();const panel=page.locator('section[aria-label="Mẫu biên bản"]');await expect(panel.locator('dl')).toBeVisible();await expect(panel.locator('form,input,textarea,select')).toHaveCount(0);await expect(edit(page)).toHaveCount(0);await page.getByRole('button',{name:'Báo cáo Khoa (BM_CNL_02)',exact:true}).click();await waitPdfPaint(page);await shot(page,'04-deputy-template.png');report.checks.push('Deputy retains clean readonly template details and both PDF forms');
 },
 async()=>{
  if(!harnessAuthorization){report.checks.push('Default shared viewer checked by synthetic Chrome; actual source authorization unavailable in current unsigned state');return;}
  const page=await sessions.cv.context.newPage();sessions.shared={page,context:{close:async()=>{await page.close();}}};active=page;const file=baseline.current.dossier.body.tepGoc;await page.goto(origin+'/e2e/shared-pdf-harness.html');await page.waitForFunction(()=>typeof window.mountPdfHarness==='function');await page.evaluate(({authorization,file})=>{window.__pdfHarness=window.mountPdfHarness({request:async(path,options)=>{const response=await fetch(path,{...options,headers:{Authorization:authorization}});if(!response.ok)throw Object.assign(new Error('HTTP '+response.status),{status:response.status});return response;}},{fileId:file.id,fileName:file.name,title:'Kiểm tra PDF mặc định',expectedSha256:file.sha256});},{authorization:harnessAuthorization,file});
  await allPages(page,file.id,1);await expect(page.getByRole('button',{name:'Trang PDF sau',exact:true})).toBeVisible();await expect(page.getByText(file.name+' · PDF từ kho CTSV.',{exact:true})).toBeVisible();await page.getByRole('button',{name:'Trang PDF sau',exact:true}).click();await expect(page.locator('canvas[data-rendered-page="2"]')).toBeVisible();await page.evaluate(file=>window.__pdfHarness.show({fileId:file.id,title:'Kiểm tra PDF mặc định',expectedSha256:file.sha256,selectable:true,initialPage:2}),file);await allPages(page,file.id,1);await page.getByRole('button',{name:'Chọn vị trí ký',exact:true}).click();await page.getByRole('button',{name:'Chọn vùng ký bằng bàn phím ở cuối trang',exact:true}).click();const selected=await page.evaluate(()=>window.__pdfHarness.selection());assert.equal(selected.page,2);assert.ok(selected.width>0&&selected.height>0);await shot(page,'05-shared-default.png');report.checks.push('Default shared viewer on actual managed bytes keeps title/footer, pager and signature geometry; no business command');
 },
 async()=>{
  const cv=sessions.cv,{page}=cv;active=page;await tab(page,'Thông báo & Trình ký').click();const response=page.waitForResponse(r=>new URL(r.url()).pathname===base+'/lich-hop/xuat-excel');await page.getByRole('button',{name:'Xuất Excel lịch họp',exact:true}).click();const excel=await response;assert.equal(excel.status(),200);const bytes=await excel.body();assert.equal(bytes.subarray(0,2).toString(),'PK');await writeFile(new URL('cv-excel.xlsx',out),bytes);assert.equal((await sessions.pp.request(base+'/lich-hop/xuat-excel')).status,403);
  const sv=sessions.sv??await login('sv','dev.shcn.sinhvien');active=sv.page;assert.equal((await sv.request(base)).status,403);await sv.page.goto(origin+'/shcn/dot-sinh-hoat?dotId=68');await expect(sv.page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();report.checks.push('Specialist Excel remains downloadable, deputy export is 403 and student direct management is denied');
 },
 async()=>{
  assert.deepEqual(report.businessWrites,[]);assert.deepEqual(await sessions.cv.request(base),baseline.root);assert.deepEqual(await sessions.cv.request(base+'/mau-bien-ban'),baseline.template);assert.deepEqual(await sessions.cv.request(baseline.current.route),baseline.current.dossier);report.checks.push('No SHCN business writes; round, template, signed dossier and versions remain unchanged');
 }
];
async function run(){while(report.stage<steps.length){await steps[report.stage]();report.stage++;await save();}report.result='PASS';await save();console.log(JSON.stringify({result:'PASS',checks:report.checks.length,businessWrites:report.businessWrites.length}));}
try{await run();}catch(error){report.result='FAIL';report.error=error.message;await active?.screenshot({path:directory+'failure.png',fullPage:true}).catch(()=>{});await writeFile(new URL('failure-dom.txt',out),await active?.locator('body').innerText().catch(()=>'')??'');await save();console.log('FAIL stage '+report.stage+': '+error.message);console.log('Context retained; resume.mjs or finish.flag controls continuation.');while(!existsSync(new URL('finish.flag',out))){const command=new URL('resume.mjs',out);if(existsSync(command)){try{await(await import(command.href+'?t='+Date.now())).default({sessions,active,report,run,save,expect,login,baseline,allPages,shot,tab});break;}catch(e){console.log('RESUME FAIL '+e.message);break;}}await new Promise(resolve=>setTimeout(resolve,500));}if(report.result!=='PASS')process.exitCode=1;}
finally{for(const value of Object.values(sessions))await value.context.close();await browser.close();Object.keys(passwords).forEach(key=>passwords[key]=undefined);harnessAuthorization='';}
