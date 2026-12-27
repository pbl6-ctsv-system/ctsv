// Real DEV desktop browser. No API mocks, storage-state files or SHCN business writes.
import {chromium,expect as baseExpect} from '@playwright/test';
import assert from 'node:assert/strict';
import path from 'node:path';
import {mkdir,writeFile,unlink} from 'node:fs/promises';
import {existsSync} from 'node:fs';

const expect=baseExpect.configure({timeout:30000}),origin='https://127.0.0.1:5173';
const out=path.resolve('target/shcn-faculty-ui-20261224/browser'),discover=process.argv.includes('--discover');
const accounts=JSON.parse(process.env.SHCN_FACULTY_DEV_ACCOUNTS||'{}'),draftId=process.env.SHCN_FACULTY_DEV_DRAFT;
delete process.env.SHCN_FACULTY_DEV_ACCOUNTS;delete process.env.SHCN_FACULTY_DEV_DRAFT;
const report={kind:'REAL_DESKTOP_HTTPS_SQL',apiInterception:false,status:'RUNNING',checks:[],requests:[],pageErrors:[],businessWrites:[]};
await mkdir(out,{recursive:true});const finish=path.join(out,'continue-after-failure.flag');
await unlink(finish).catch(e=>{if(e.code!=='ENOENT')throw e;});
const browser=await chromium.launch({channel:'chrome',headless:true,args:['--remote-debugging-port=9339','--remote-debugging-address=127.0.0.1']});
let page,context;
const redact=value=>{let text=String(value);for(const item of Object.values(accounts))if(item.password)text=text.replaceAll(item.password,'<redacted>');return text.replace(/Bearer\s+[A-Za-z0-9_.-]+/g,'Bearer <redacted>');};
const requestCount=pattern=>report.requests.filter(r=>r.method==='GET'&&pattern.test(r.path)).length;
async function openContext(){
 context=await browser.newContext({viewport:{width:1440,height:1000},locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh'});page=await context.newPage();
 page.on('pageerror',error=>report.pageErrors.push(redact(error.message)));
 page.on('request',request=>{
  const url=new URL(request.url());if(!url.pathname.startsWith('/api/'))return;
  report.requests.push({method:request.method(),path:url.pathname});
  if(url.pathname.startsWith('/api/shcn/')&&['POST','PUT','PATCH','DELETE'].includes(request.method()))report.businessWrites.push({method:request.method(),path:url.pathname});
 });
}
async function login(user){
 assert.ok(accounts[user]?.password,'Existing in-memory credential required');
 await page.goto(origin);await expect(page.getByLabel('Tên đăng nhập',{exact:true})).toBeVisible();
 await page.getByLabel('Tên đăng nhập',{exact:true}).fill(user);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[user].password);
 const response=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.request().method()==='POST');
 await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();assert.equal((await response).status(),200);
 const dock=page.locator('[aria-label="Tài khoản và đăng xuất"]');
 await expect(dock).toContainText(accounts[user].fullName);
 await expect(dock).not.toContainText(user);
 await expect(dock.locator('[title]').first()).toHaveAttribute('title',accounts[user].fullName);
 report.checks.push(user+': full name and tooltip, no username in account dock');
}
try {
 await openContext();await login('11333');
 const nav=page.getByRole('navigation',{name:'Chức năng CTSV'}),group=nav.getByRole('button',{name:'Sinh hoạt chủ nhiệm',exact:true});
 await expect(group).toBeVisible();if(await group.getAttribute('aria-expanded')!=='true')await group.click();
 await nav.locator('a[href="/shcn/phan-cong-gvcn"]').click();
 await expect(page.getByRole('heading',{name:'Phân công GVCN',exact:true})).toBeVisible();
 const year=page.getByLabel('Năm học',{exact:true});if(await year.inputValue()!=='2026-2027')await year.selectOption('2026-2027');
 const edit=page.getByRole('button',{name:'Chỉnh sửa',exact:true});await expect(edit).toBeVisible();
 const detailResponse=page.waitForResponse(r=>new URL(r.url()).pathname===`/api/shcn/khoa/phan-cong/${draftId}`&&r.request().method()==='GET');
 await edit.click();const detail=await(await detailResponse).json();
 const table=page.getByRole('table',{name:'Phân công GVCN theo lớp',exact:true});
 await expect(table).toBeVisible();await expect(table.locator('tbody tr')).toHaveCount(25);
 const dom={headings:await page.getByRole('heading').allTextContents(),buttons:await page.getByRole('button').allTextContents(),labels:await page.locator('label').allTextContents(),draftId,rows:await table.locator('tbody tr').count()};
 await writeFile(path.join(out,discover?'discovery.json':'initial-dom.json'),JSON.stringify(dom,null,2));
 if(discover){await page.screenshot({path:path.join(out,'discovery.png'),fullPage:true});report.status='PASS';}
 else {
  await expect(page.getByRole('combobox',{name:'Ngành (tùy chọn)',exact:true})).toHaveCount(0);
  assert.equal(requestCount(/\/khoa\/(lop|chuong-trinh)$/),0,'No redundant class/programme lookup');
  assert.equal(requestCount(/\/khoa\/giang-vien$/),0,'Candidate list remains lazy');
  assert.equal(requestCount(new RegExp(`/khoa/phan-cong/${draftId}$`)),1,'Detail loads once');
  const pager=page.getByRole('navigation',{name:'Phân trang',exact:true});
  await expect(pager).toContainText('Trang 1 / 3');
  const firstCode=(await table.locator('tbody tr').first().innerText()).match(/\b102\d+\b/)[0];
  const assigned=detail.cacPhanCong.find(r=>r.maLop===firstCode);
  if(assigned?.giangVienHienTai)await expect(page.getByRole('combobox',{name:`GVCN lớp ${firstCode}`,exact:true})).toHaveValue(`${assigned.giangVienHienTai.hoTen} · ${assigned.maGiaoVien}`);
  await pager.getByRole('button',{name:'Sau',exact:true}).click();await expect(table.locator('tbody tr')).toHaveCount(25);await expect(pager).toContainText('Trang 2 / 3');
  await pager.getByRole('button',{name:'Sau',exact:true}).click();await expect(table.locator('tbody tr')).toHaveCount(15);await expect(pager).toContainText('Trang 3 / 3');
  await pager.getByRole('button',{name:'Trước',exact:true}).click();await pager.getByRole('button',{name:'Trước',exact:true}).click();
  const teacher=page.getByRole('combobox',{name:`GVCN lớp ${firstCode}`,exact:true});
  await teacher.click();const options=page.getByRole('listbox',{name:`GVCN lớp ${firstCode}`,exact:true});await expect(options).toBeVisible();
  await expect(options.getByRole('option').first()).toBeVisible();await options.getByRole('option').first().click();
  const candidateLoads=requestCount(/\/khoa\/giang-vien$/);assert.equal(candidateLoads,1);
  const note=page.getByLabel(`Ghi chú lớp ${firstCode}`,{exact:true}),noteText='Kiểm tra chuyển trang — chưa lưu';await note.fill(noteText);
  await pager.getByRole('button',{name:'Sau',exact:true}).click();await pager.getByRole('button',{name:'Trước',exact:true}).click();
  await expect(page.getByLabel(`Ghi chú lớp ${firstCode}`,{exact:true})).toHaveValue(noteText);
  await page.getByRole('combobox',{name:`GVCN lớp ${firstCode}`,exact:true}).click();await expect(options.getByRole('option').first()).toBeVisible();
  assert.equal(requestCount(/\/khoa\/giang-vien$/),candidateLoads,'Completed lookup reused across pages');await page.keyboard.press('Escape');
  const search=page.getByRole('searchbox',{name:'Tìm lớp',exact:true});await search.fill(firstCode);await expect(table.locator('tbody tr')).toHaveCount(1);
  await expect(pager).toContainText('Trang 1 / 1');await search.fill('');
  await page.getByRole('button',{name:/^Chỉ xem lớp chưa phân công/}).click();
  const missing=detail.lopChuaPhanCong.length-(assigned?0:1);await expect(pager).toContainText(`${missing} lớp`);
  assert.equal(requestCount(/\/khoa\/(lop|chuong-trinh)$/),0,'Local paging and filters do not fetch classes');
  report.checks.push('65 classes: 25/25/15, local search/missing filter, one detail request, lazy cached candidates, unsaved changes retained');
  await page.getByRole('button',{name:'Bỏ thay đổi',exact:true}).click();
  const discard=page.getByRole('dialog',{name:'Bỏ thay đổi chưa lưu?',exact:true});await expect(discard).toBeVisible();await discard.getByRole('button',{name:'Xác nhận',exact:true}).click();
  await expect(page.getByRole('button',{name:'Lưu nháp',exact:true})).toBeDisabled();
  await page.screenshot({path:path.join(out,'head-local-pagination.png'),fullPage:true});
  await page.getByRole('button',{name:'Đăng xuất',exact:true}).click();await expect(page.getByLabel('Tên đăng nhập',{exact:true})).toBeVisible();
  await login('123230108');await page.goto(origin+'/shcn/phan-cong-gvcn');await expect(page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();
  await expect(page.locator('[aria-label="Tài khoản và đăng xuất"]')).not.toContainText(accounts['11333'].fullName);
  report.checks.push('Same tab account switch clears previous identity/cache; student direct faculty URL denied');
  await context.close();
  for(const user of ['dev.admin','11088','10355','10130','10125','123230213']){await openContext();await login(user);await page.screenshot({path:path.join(out,`name-${user.replaceAll('.','-')}.png`),fullPage:true});await context.close();}
  assert.deepEqual(report.businessWrites,[]);assert.deepEqual(report.pageErrors,[]);report.status='PASS';
 }
 console.log(JSON.stringify({status:report.status,checks:report.checks.length,discovery:discover,businessWrites:report.businessWrites.length}));
} catch(error){
 report.status='FAIL';report.error=redact(error.message);console.error(report.error);process.exitCode=1;
 if(page&&!page.isClosed()){await page.screenshot({path:path.join(out,'failure.png'),fullPage:true}).catch(()=>{});report.failureText=redact(await page.locator('body').innerText().catch(()=>''));}
 await writeFile(path.join(out,discover?'discovery-report.json':'report.json'),JSON.stringify(report,null,2));
 console.error('Context retained at loopback CDP 9339. After investigation create the owned continue-after-failure.flag.');
 while(!existsSync(finish))await new Promise(resolve=>setTimeout(resolve,1000));
} finally {
 await writeFile(path.join(out,discover?'discovery-report.json':'report.json'),JSON.stringify(report,null,2));await browser.close();
 for(const item of Object.values(accounts))item.password=undefined;
}
