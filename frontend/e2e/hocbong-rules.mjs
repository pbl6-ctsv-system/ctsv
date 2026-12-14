// T03.4 browser contract/UX tests. All API responses STUB; no SQL/DEV business writes.
import {createRequire} from 'node:module';
const {chromium,expect}=createRequire(import.meta.url)('@playwright/test');
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
const template=JSON.parse(await readFile(new URL('../tests/fixtures/hocbong-rule-v2.json',import.meta.url),'utf8'));
const route='/quan-ly/hoc-bong/quy-tac',base='/api/ctsv/hoc-bong/kkht/phien-quy-tac';
const runtime=globalThis.process??{env:{},argv:[]};
const origin=runtime.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5174';
export async function fixture(browser){
 const context=await browser.newContext({viewport:{width:1280,height:950},ignoreHTTPSErrors:false}),page=await context.newPage();page.setDefaultTimeout(8000);
 const root={...template,id:'2',version:2,status:'used',usedAt:'2026-11-30T00:00:00Z',editable:false,lockReason:'USED'};
 const child={...template,id:'3',version:3,decisionNumber:'SYN Quyết định mới',parentVersionId:'2',status:'draft',usedAt:null,editable:true,lockReason:null};
 const legacy={...template,id:'1',version:1,formatVersion:1,decisionNumber:null,parentVersionId:null,conditions:{academicAverageMin:'7.00',withinStandardDuration:true},editable:false,lockReason:'LEGACY_FORMAT'};
 const state={rows:[child,root],legacy:[legacy],student:false,posts:[],puts:[],lost:false,rejectPut:null,listError:false,readError:false,pageErrors:[]};
 const tags=new Map([['2','"r2"'],['3','"r3"'],['1','"r1"']]);page.on('pageerror',e=>state.pageErrors.push(e.message));
 await page.route(url=>url.pathname.startsWith('/api/'),async intercepted=>{
  const request=intercepted.request(),url=new URL(request.url()),p=url.pathname.replace('/api/ctsv/hoc-bong/quan-ly/','/api/ctsv/hoc-bong/'),method=request.method();
  const send=(json,status=200,headers={})=>intercepted.fulfill({status,json:json&&typeof json==='object'?{...json,allowedActions:state.student?[]:json.formatVersion===2?['rule.inherit',...(json.editable?['rule.update']:[])]:Array.isArray(json.items)?['rule.create']:[]}:json,headers});
  if(p==='/api/xac-thuc/lam-moi-token'||p==='/api/xac-thuc/dang-nhap')return send({accessToken:'synthetic-t034',expiresIn:900});
  if(p==='/api/xac-thuc/toi')return send({accountId:'SYN034',username:'SYN034',functions:[]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-han')return send({authzRevision:'SYN034',identity:{userId:'81',studentId:state.student?'91':null,staffId:state.student?null:'91'},authFunctions:['ctsv.access'],platformPermissions:[],managementPermissions:state.student?{}:{HOC_BONG:['hocbong.kkht.round.read','hocbong.kkht.config.manage']},contextualAreas:{},degradedModules:[]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return send({student:state.student,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p==='/api/ctsv/hoc-bong/toi/nhom-chuc-nang')return send({student:state.student,specialist:!state.student});
  if(state.student)return send({code:'FORBIDDEN'},403);
  if(p===base&&method==='GET'){
   if(state.listError)return send({code:'DEPENDENCY_UNAVAILABLE'},503);
   const rows=url.searchParams.get('formatVersion')==='1'?state.legacy:state.rows,pageIndex=Number(url.searchParams.get('page')),size=Number(url.searchParams.get('size'));
   return send({items:rows.slice(pageIndex*size,(pageIndex+1)*size),page:pageIndex,size,totalElements:rows.length});
  }
  if(p===base&&method==='POST'){
   const c=request.postDataJSON();state.posts.push(c);assert.equal(request.headers()['idempotency-key'],undefined);
   assert.deepEqual(Object.keys(c).sort(),['conditions','decisionNumber','effectiveFrom','effectiveTo','legalBasis','levels','parentVersionId']);
   const parent=state.rows.find(row=>row.id===c.parentVersionId);
   const row={...template,...c,id:String(4+state.posts.length),version:Math.max(0,...state.rows.map(r=>r.version))+1,status:'draft',usedAt:null,editable:true,lockReason:null};
   if(parent&&parent.lockReason!=='USED'){parent.editable=false;parent.lockReason='HAS_DESCENDANTS';}
   state.rows.unshift(row);tags.set(row.id,'"new'+row.id+'"');
   if(state.lost)return intercepted.abort('failed');
   return send(row,201,{ETag:tags.get(row.id),Location:base+'/'+row.id});
  }
  if(p.startsWith(base+'/')){
   const id=p.slice(base.length+1),row=[...state.rows,...state.legacy].find(v=>v.id===id);
   if(!row)return send({code:'NOT_FOUND'},404);
   if(method==='PUT'){
    const c=request.postDataJSON();state.puts.push({c,tag:request.headers()['if-match']});
    if(state.rejectPut){const code=state.rejectPut;state.rejectPut=null;tags.set(id,'"changed"');if(code==='RULE_HAS_DESCENDANTS'){row.editable=false;row.lockReason='HAS_DESCENDANTS';}return send({code},code==='VERSION_CONFLICT'?412:409);}
    if(request.headers()['if-match']!==tags.get(id))return send({code:'VERSION_CONFLICT'},412);
    Object.assign(row,c);tags.set(id,'"updated'+state.puts.length+'"');if(state.failReadback)state.listError=true;return send(row,200,{ETag:tags.get(id)});
   }
   if(state.readError)return send({code:'DEPENDENCY_UNAVAILABLE'},503);
   if(state.readHold&&state.puts.length&&id==='3'){state.readbackStarted=true;await state.readHold;}
   return send(row,200,{ETag:tags.get(id)});
  }
  return send({code:'NOT_FOUND'},404);
 });
 const open=async id=>{await page.goto(origin+route+(id?'?phienQuyTacId='+id:''));await expect(page.getByRole('heading',{name:'Quyết định và phiên quy tắc',exact:true})).toBeVisible();};
 const inherit=async(id='2')=>{await open(id);await page.getByRole('button',{name:'Tạo phiên kế thừa',exact:true}).click();await page.getByLabel('Số quyết định',{exact:true}).fill('SYN quyết định kế thừa');await page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('SYN căn cứ mới');};
 return{page,context,state,open,inherit,tags};
}
export const cases={
 'create-readback':async t=>{
  await t.inherit();await t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).uncheck();
  await t.page.getByLabel('Hệ số học phí mức A',{exact:true}).fill('1,6');
  await t.page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();
  await expect(t.page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên 4');
  await expect(t.page.getByRole('button',{name:/SYN quyết định kế thừa · Phiên 4/})).toBeVisible();
  assert.equal(t.state.posts.length,1);assert.equal(t.state.posts[0].parentVersionId,'2');assert(!t.state.posts[0].conditions.some(c=>c.type==='GRADUATION_ELIGIBLE'));assert.equal(t.state.posts[0].levels.A.tuitionMultiplier,'1.6000');
 },
 'edit-readback':async t=>{
  await t.open('3');await t.page.getByRole('button',{name:'Sửa phiên',exact:true}).click();
  await expect(t.page.getByLabel('Số quyết định',{exact:true})).not.toBeEditable();
  await t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('SYN đã sửa');
  await t.page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();await expect(t.page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên 3');
  await expect(t.page.getByText('SYN đã sửa',{exact:true})).toBeVisible();assert.equal(t.state.puts[0].tag,'"r3"');assert.equal(t.state.puts[0].c.parentVersionId,'2');
 },
 'validation-mobile':async t=>{
  await t.inherit();await t.page.setViewportSize({width:390,height:844});
  await t.page.getByLabel('Điểm HB mức A',{exact:true}).fill('6');await t.page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();
  await expect(t.page.getByRole('alert')).toContainText('Ngưỡng điểm A > B > C');
  assert.equal(t.state.posts.length,0);await t.page.getByLabel('Điểm HB mức A',{exact:true}).fill('9');
  await t.page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();await expect(t.page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên 4');
  assert.equal(await t.page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);
 },
 'unknown-post-no-duplicate':async t=>{
  t.state.lost=true;await t.inherit();await t.page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();
  await expect(t.page.getByRole('alert')).toContainText('Chưa xác nhận được kết quả ghi');assert.equal(t.state.posts.length,1);
  await expect(t.page.getByRole('button',{name:'Tạo phiên mới',exact:true})).toHaveCount(0);
  await t.page.getByRole('button',{name:'Đối chiếu danh mục trước khi tạo lại',exact:true}).click();
  await t.page.getByRole('button',{name:'Mở SYN quyết định kế thừa · Phiên 4',exact:true}).click();
  await expect(t.page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên 4');assert.equal(t.state.posts.length,1);
 },
 'stale-tag-explicit-adoption':async t=>{
  t.state.rejectPut='VERSION_CONFLICT';await t.open('3');await t.page.getByRole('button',{name:'Sửa phiên',exact:true}).click();
  await t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('SYN giữ dữ liệu');
  await t.page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();await t.page.getByRole('button',{name:'Tải bản mới để đối chiếu',exact:true}).click();
  await t.page.getByRole('button',{name:'Giữ dữ liệu nhập và dùng bản mới',exact:true}).click();
  await expect(t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true})).toHaveValue('SYN giữ dữ liệu');
  await t.page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();await expect(t.page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên 3');assert.equal(t.state.puts[1].tag,'"changed"');
 },
 'parent-lock-after-open':async t=>{
  t.state.rejectPut='RULE_HAS_DESCENDANTS';await t.open('3');await t.page.getByRole('button',{name:'Sửa phiên',exact:true}).click();
  await t.page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();await t.page.getByRole('button',{name:'Tải bản mới để đối chiếu',exact:true}).click();
  await expect(t.page.getByRole('button',{name:'Giữ dữ liệu nhập và dùng bản mới',exact:true})).toHaveCount(0);
  await t.page.getByRole('button',{name:'Mở bản đang lưu',exact:true}).click();await expect(t.page.getByRole('button',{name:'Sửa phiên',exact:true})).toHaveCount(0);
  await expect(t.page.getByText(/Phiên đã có phiên con nên/)).toBeVisible();assert.equal(t.state.puts.length,1);
 },
 'legacy-readonly':async t=>{
  await t.open();await t.page.getByLabel('Danh mục',{exact:true}).selectOption('1');
  await t.page.getByRole('button',{name:/Quy tắc lịch sử · Phiên 1/}).click();
  await expect(t.page.getByRole('button',{name:'Tạo phiên kế thừa',exact:true})).toHaveCount(0);
  await expect(t.page.getByText('Quy tắc lịch sử chỉ được đọc.',{exact:false})).toBeVisible();
 },
 'empty-bootstrap':async t=>{
  t.state.rows=[];await t.open();await t.page.getByRole('button',{name:'Chuẩn bị bộ quy tắc 1414',exact:true}).click();
  await expect(t.page.getByLabel('Số quyết định',{exact:true})).toHaveValue('1414/QĐ-ĐHBK');await expect(t.page.getByLabel('Điểm HB mức A',{exact:true})).toBeDisabled();
  await t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('SYN bootstrap');await t.page.getByLabel('Hiệu lực từ',{exact:true}).fill('2026-01-01');
  await t.page.getByRole('button',{name:'Tạo bộ quy tắc 1414',exact:true}).click();await expect(t.page.getByRole('status').filter({hasText:'Đã tải lại phiên'})).toContainText('Đã tải lại phiên 1');assert.equal(t.state.posts[0].parentVersionId,null);
 },
 'list-error-retry':async t=>{
  t.state.listError=true;await t.open();await expect(t.page.getByRole('alert')).toBeVisible();await expect(t.page.getByText('Chưa có phiên trong danh mục này.',{exact:true})).toHaveCount(0);
  t.state.listError=false;await t.page.getByRole('button',{name:'Làm mới danh mục',exact:true}).click();await expect(t.page.getByRole('button',{name:/SYN Quyết định mới · Phiên 3/})).toBeVisible();
 },
 'student-denied':async t=>{
  t.state.student=true;await t.page.goto(origin+route);await expect(t.page.getByRole('button',{name:'Tạo phiên kế thừa',exact:true})).toHaveCount(0);
  await expect(t.page.getByText(/không có quyền|không được phép/i)).toBeVisible();
 },
 'mobile-linked-error':async t=>{
  await t.inherit();await t.page.setViewportSize({width:390,height:844});
  await t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('');
  await t.page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();
  const field=t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true});
  await expect(field).toBeFocused();const described=await field.getAttribute('aria-describedby');assert(described);
  const message=t.page.getByRole('alert');await expect(message).toContainText('Nhập căn cứ áp dụng');assert.equal(await message.getAttribute('id'),described);
  const box=await message.boundingBox();assert(box&&box.y>=0&&box.y+box.height<=844);assert.equal(t.state.posts.length,0);
 },
 'saved-cancel-refreshes-detail':async t=>{
  await t.open('3');await t.page.getByRole('button',{name:'Sửa phiên',exact:true}).click();
  await t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('SYN đã ghi khi readback lỗi');t.state.failReadback=true;
  await t.page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();await expect(t.page.getByRole('alert')).toContainText('Phiên đã được ghi');
  t.state.listError=false;await t.page.getByRole('button',{name:'Quay lại chi tiết',exact:true}).click();
  await expect(t.page.getByText('SYN đã ghi khi readback lỗi',{exact:true})).toBeVisible();assert.equal(t.state.puts.length,1);
 },
 'back-ignores-delayed-readback':async t=>{
  await t.open('2');await t.page.getByRole('button',{name:/SYN Quyết định mới · Phiên 3/}).click();
  await t.page.getByRole('button',{name:'Sửa phiên',exact:true}).click();
  await t.page.getByLabel('Căn cứ / nội dung quyết định',{exact:true}).fill('SYN delayed');
  let release;t.state.readHold=new Promise(resolve=>release=resolve);
  const readback=t.page.waitForResponse(r=>new URL(r.url()).pathname===base+'/3'&&r.request().method()==='GET'&&t.state.puts.length>0);
  await t.page.getByRole('button',{name:'Lưu thay đổi',exact:true}).click();await expect.poll(()=>!!t.state.readbackStarted).toBe(true);
  await t.page.goBack();await expect(t.page.getByRole('heading',{name:'Quyết định 1414/QĐ-ĐHBK · Phiên 2',exact:true})).toBeVisible();
  release();await readback;await t.page.evaluate(()=>new Promise(resolve=>requestAnimationFrame(()=>requestAnimationFrame(resolve))));
  await expect(t.page).toHaveURL(/phienQuyTacId=2$/);await expect(t.page.getByRole('heading',{name:'Quyết định 1414/QĐ-ĐHBK · Phiên 2',exact:true})).toBeVisible();
 },
};
export async function run(){
 const browser=await chromium.launch({channel:'chrome',headless:true});let count=0;
 try{for(const [name,work] of Object.entries(cases)){
  const t=await fixture(browser);try{await work(t);assert.deepEqual(t.state.pageErrors,[]);console.log(name+' PASS (HTTP STUB)');count++;await t.context.close();}
  catch(e){console.error(name+' FAIL: '+e.message);globalThis.hbRuleFailure={browser,t,error:e};throw e;}
 }console.log(count+' T03.4 browser cases PASS');}finally{if(!globalThis.hbRuleFailure)await browser.close();}
}
if(runtime.argv[1]&&import.meta.url===pathToFileURL(runtime.argv[1]).href)await run();
