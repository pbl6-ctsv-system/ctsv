// Read-only DEV comparison with Admin, desktop and mobile viewports. No business writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createInterface} from 'node:readline/promises';
import {writeFile} from 'node:fs/promises';
const accounts=JSON.parse(process.env.CTSV_HB_DEV_ACCOUNTS),origin=process.env.CTSV_FRONTEND_ORIGIN,pause=process.env.CTSV_HB_DENSITY_PAUSE==='1';
delete process.env.CTSV_HB_DEV_ACCOUNTS;
const browser=await chromium.launch({channel:'chrome',headless:true}),actors=[],stages=[],metrics=[];
const safe=v=>Object.values(accounts).reduce((s,a)=>s.replaceAll(a.password,'[REDACTED]'),String(v)).replace(/eyJ[A-Za-z0-9_.-]+/g,'[REDACTED_JWT]');
async function actor(role){const context=await browser.newContext({viewport:{width:1600,height:1000}}),page=await context.newPage(),a={role,context,page,errors:[]};actors.push(a);page.setDefaultTimeout(18000);page.on('pageerror',e=>a.errors.push(e.message));await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[role].password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();return a;}
async function style(loc){const count=await loc.count();if(!count)return null;return loc.first().evaluate(e=>{const s=getComputedStyle(e),b=e.getBoundingClientRect();return {font:s.fontSize,line:s.lineHeight,height:Math.round(b.height),width:Math.round(b.width),padding:s.padding};});}
const titles={'/quan-tri/nguoi-dung':'Quản lý người dùng','/quan-tri/phan-quyen':'Phân quyền CTSV','/quan-ly/hoc-bong/dot-xet':'Danh sách đợt xét','/quan-ly/hoc-bong/nhom-ctdt':'Cấu hình nhóm CTĐT','/quan-ly/hoc-bong/kiem-tra':'Kiểm tra kết quả KKHT','/quan-ly/hoc-bong/quy-tac':'Quyết định và phiên quy tắc'};
async function measure(a,path,width){
 await a.page.setViewportSize({width,height:width<640?844:1000});await a.page.goto(origin+path);
 const main=a.page.locator('#ctsv-main');await expect(main.getByRole('heading',{name:titles[path],exact:true})).toBeVisible();
 const scope=path.startsWith('/quan-ly/hoc-bong')?a.page.locator('[data-hb-viewport]'):main;
 const result={path,width,body:await style(scope),h1:await style(scope.locator('h1')),input:await style(scope.locator('input:not([type=hidden]):not([type=checkbox]):visible')),button:await style(scope.locator('button.primary:visible,button[class*=btnPrimary]:visible')),table:await style(scope.locator('td').first()),overflow:await a.page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),contentOverflow:await scope.evaluate(e=>e.scrollWidth>e.clientWidth+1)};
 console.log('MEASURE '+JSON.stringify(result));return result;
}
async function menu(page){return page.locator('aside a[href^="/quan-ly/hoc-bong"]').evaluateAll(v=>v.map(a=>({label:a.textContent.trim(),path:new URL(a.href).pathname})));}
let stage='login';
try{
 const admin=await actor('admin'),cv=await actor('specialist');
 const before={admin:await measure(admin,'/quan-tri/nguoi-dung',1600),hb:await measure(cv,'/quan-ly/hoc-bong/quy-tac',1600),menu:await menu(cv.page)};
 console.log('BASELINE '+JSON.stringify(before));
 if(pause){const input=createInterface({input:process.stdin,output:process.stdout});await input.question('Baseline retained. Enter after implementation to verify.\n');input.close();}
 for(const width of [1600,390]){
  stage='admin-reference-'+width;const users=await measure(admin,'/quan-tri/nguoi-dung',width),roles=await measure(admin,'/quan-tri/phan-quyen',width);metrics.push(users,roles);assert(users.input&&roles.input);
  for(const path of ['/quan-ly/hoc-bong/dot-xet','/quan-ly/hoc-bong/nhom-ctdt','/quan-ly/hoc-bong/kiem-tra','/quan-ly/hoc-bong/quy-tac']){
   stage=path+'-'+width;const m=await measure(cv,path,width);metrics.push(m);assert.equal(m.overflow,false,path);assert.equal(m.contentOverflow,false,path+' content');assert.equal(m.body.font,users.body.font,path+' body');if(m.input){assert.equal(m.input.font,users.input.font,path+' input');assert(m.input.height>=users.input.height&&m.input.height<=(width<640?48:40),path+' input height');}if(m.h1)assert.equal(m.h1.font,users.h1.font,path+' title');if(m.button){assert.equal(m.button.font,users.button.font,path+' button font');assert(m.button.height>=(width<640?44:36)&&m.button.height<=(width<640?48:40),path+' button height');}
  }
  stages.push('Admin/HB-size-and-overflow-'+width);
 }
 stage='menu-order';await measure(cv,'/quan-ly/hoc-bong/dot-xet',1600);const items=await menu(cv.page);assert.deepEqual(items.map(x=>x.label),['Đợt xét KKHT','Cấu hình nhóm CTĐT','Kiểm tra kết quả KKHT','Quyết định và phiên quy tắc']);assert.deepEqual(items.map(x=>x.path),['/quan-ly/hoc-bong/dot-xet','/quan-ly/hoc-bong/nhom-ctdt','/quan-ly/hoc-bong/kiem-tra','/quan-ly/hoc-bong/quy-tac']);stages.push('single-ordered-HB-menu');
 stage='root-alias';await cv.page.goto(origin+'/quan-ly/hoc-bong');await expect(cv.page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();assert.equal((await menu(cv.page)).filter(x=>x.path==='/quan-ly/hoc-bong').length,0);stages.push('legacy-root-readable-without-duplicate-menu');
 stage='owned-round-three-tables';const p=cv.page;
 await p.goto(origin+'/quan-ly/hoc-bong/dot-xet?dotXetId=3&manHinh=chay-xet&lanXetId=8');
 await p.getByRole('navigation',{name:'Các phần của đợt xét',exact:true}).getByRole('link',{name:'Phạm vi và cấu hình',exact:true}).click();
 const editScope=p.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true});await expect(editScope).toBeVisible();assert.match(await editScope.locator('svg path').getAttribute('d'),/^M17 3/);
 await p.getByRole('navigation',{name:'Các phần của đợt xét',exact:true}).getByRole('link',{name:'Tổng quan',exact:true}).click();await expect(p.getByRole('button',{name:'Xem phạm vi và cấu hình',exact:true}).locator('svg')).toHaveCount(0);
 await p.goto(origin+'/quan-ly/hoc-bong/dot-xet?dotXetId=3&manHinh=chay-xet&lanXetId=8');
 for(const width of [1600,390]){
  await p.setViewportSize({width,height:width<640?844:1000});const nav=p.getByRole('navigation',{name:'Các phần của đợt xét',exact:true});
  for(const [tab,label]of [['Chạy xét và lịch sử','Kết quả sinh viên'],['Xuất trước Hội đồng','Danh sách chọn xuất'],['Kết quả Hội đồng','Danh sách Hội đồng']]){
   await nav.getByRole('link',{name:tab,exact:true}).click();const region=p.getByRole('region',{name:label,exact:true});await expect(region.locator('tbody tr').first()).toBeVisible({timeout:18000});assert.match(await region.locator('tbody tr').first().innerText(),/SYN-HB-NCTDT-20261212/);
   assert.equal(await region.locator('td').first().evaluate(e=>getComputedStyle(e).fontSize),'12px');if(tab==='Kết quả Hội đồng')assert.equal(await region.locator('table').evaluate(e=>getComputedStyle(e).tableLayout),'auto');
   assert.deepEqual(await region.locator('td').first().evaluate(e=>[getComputedStyle(e).paddingLeft,getComputedStyle(e).paddingRight]),['8px','8px']);
   if(tab==='Kết quả Hội đồng'){const row=region.locator('tbody tr').first(),a=await row.getByRole('button',{name:'Điều chỉnh',exact:true}).boundingBox(),b=await row.getByRole('button',{name:'Căn cứ',exact:true}).boundingBox();assert(a&&b&&Math.abs(a.y-b.y)<1&&b.x>=a.x+a.width);}
  }
 }
 stages.push('REAL-SYN-round-three-tables-desktop-mobile');
 stage='formatted-money-cancel';await p.setViewportSize({width:1600,height:1000});const council=p.getByRole('region',{name:'Danh sách Hội đồng',exact:true}),firstRow=council.locator('tbody tr').first(),beforeEdit=await firstRow.innerText(),writes=[];
 const capture=request=>{if(request.url().includes('/api/ctsv/hoc-bong/')&&['POST','PUT','PATCH','DELETE'].includes(request.method()))writes.push(request.method());};p.on('request',capture);
 await firstRow.getByRole('button',{name:'Điều chỉnh',exact:true}).click();const editor=p.getByRole('dialog',{name:'Điều chỉnh số tiền nhận học bổng',exact:true}),money=editor.getByLabel('Số tiền cuối (VND)',{exact:true});await expect(money).toHaveValue((await firstRow.locator('td').nth(12).innerText()).trim());assert((await editor.boundingBox()).width<=460);assert((await money.boundingBox()).width<=280);await money.fill('1234567');await expect(money).toHaveValue('1.234.567');await editor.getByRole('button',{name:'Hủy',exact:true}).click();await expect(editor).toHaveCount(0);assert.equal(await firstRow.innerText(),beforeEdit);assert.deepEqual(writes,[]);p.off('request',capture);stages.push('REAL-money-format-compact-editor-cancel-without-write');
 stage='compact-dialog-backdrop';const evidence=council.getByRole('button',{name:'Căn cứ',exact:true}).first();await evidence.click();const dialog=p.getByRole('dialog',{name:'Căn cứ kết quả tự động',exact:true});await expect(dialog).toBeVisible();assert((await dialog.boundingBox()).width<=680);for(const close of await dialog.getByRole('button',{name:/^Đóng/}).all()){await expect(close).toHaveText('Đóng');await expect(close.locator('svg')).toHaveCount(0);}await p.mouse.click(2,2);await expect(dialog).toHaveCount(0);await expect(evidence).toBeFocused();stages.push('REAL-compact-dialog-plain-close-backdrop-focus');
 stage='remember-round';await p.setViewportSize({width:1600,height:1000});await expect(p.getByRole('button',{name:'Tải lại',exact:true}).locator('svg')).toHaveCount(1);
 await p.locator('aside').getByRole('link',{name:'Tổng quan',exact:true}).click();const management=p.getByRole('button',{name:'Học bổng',exact:true});if(await management.getAttribute('aria-expanded')!=='true')await management.click();await p.locator('aside').getByRole('link',{name:'Đợt xét KKHT',exact:true}).click();await expect(p.getByRole('region',{name:'Danh sách Hội đồng',exact:true})).toBeVisible();assert.equal(new URL(p.url()).searchParams.get('dotXetId'),'3');assert.equal(new URL(p.url()).searchParams.get('lanXetId'),'8');stages.push('REAL-menu-return-restores-round-tab-run');
 await p.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await expect(p.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();await p.locator('aside').getByRole('link',{name:'Tổng quan',exact:true}).click();await p.locator('aside').getByRole('link',{name:'Đợt xét KKHT',exact:true}).click();await expect(p.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();assert.equal(new URL(p.url()).searchParams.get('dotXetId'),null);stages.push('REAL-explicit-back-to-list-clears-round');
 stage='student-direct-denied';const sv=await actor('student');await sv.page.goto(origin+'/quan-ly/hoc-bong/dot-xet');await expect(sv.page.getByRole('heading',{name:'Không có quyền truy cập',exact:true})).toBeVisible();await expect(sv.page.locator('[data-hb-viewport]')).toHaveCount(0);assert.equal((await menu(sv.page)).length,0);stages.push('student-menu-and-direct-route-denied');
 for(const a of actors)assert.deepEqual(a.errors,[]);await writeFile('target/hb-menu-density-dev.json',JSON.stringify({Task:'HB menu/density',Origin:origin,Database:'ctsv_dev',Browser:browser.version(),Stages:stages,Metrics:metrics,Before:before,Real:'launcher/Auth/Foundation/HB/read-only SQL',Viewports:'desktop1600/mobile390; no physical-device claim',Utc:new Date().toISOString()},null,2));console.log('HB menu/density DEV '+stages.length+' stages PASS');
}catch(e){console.error(stage+' FAIL '+safe(e.message));for(const a of actors)console.error(a.role+' '+safe((await a.page.locator('main').ariaSnapshot()).slice(-4500)));const input=createInterface({input:process.stdin,output:process.stdout});for(;;){const line=await input.question('Context retained: eval JSON or stop\n');if(line==='stop'){input.close();break;}try{await new Function('actors','metrics','expect','assert','return (async()=>{'+JSON.parse(line).run+'})()')(actors,metrics,expect,assert);}catch(err){console.error(safe(err.message));}}process.exitCode=1;}
finally{for(const a of actors){try{await a.page.setViewportSize({width:1600,height:1000});await a.page.getByRole('button',{name:'Đăng xuất',exact:true}).click({timeout:3000});}catch{}await a.context.close();}await browser.close();}
