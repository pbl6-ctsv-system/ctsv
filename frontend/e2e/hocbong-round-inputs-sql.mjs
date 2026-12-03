// Launched only by RoundInputsBrowserSqlIT. The bridge uses the guarded test DB and one rollback TX.
// Auth verification/identity/role lookup and non-HB shell APIs are STUB; HB controllers/services/SQL are real.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const bridge=process.env.CTSV_HB_HTTP_BRIDGE;
assert.match(bridge??'',/^http:\/\/127\.0\.0\.1:[1-9][0-9]{0,4}$/);
const source=process.env.CTSV_HB_SOURCE_ID,major=process.env.CTSV_HB_MAJOR_ID,a=process.env.CTSV_HB_PROGRAM_A,b=process.env.CTSV_HB_PROGRAM_B,future=process.env.CTSV_HB_PROGRAM_FUTURE,rule=process.env.CTSV_HB_RULE_ID;
for(const value of [source,major,a,b,future,rule])assert.match(value??'',/^[1-9][0-9]*$/);
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5174',base='/api/ctsv/hoc-bong',api=base+'/kkht',url=origin+'/hoc-bong/kkht/dot-xet?hocKyNguonId='+source;
const browser=await chromium.launch(process.env.CTSV_CHROME_PATH?{executablePath:process.env.CTSV_CHROME_PATH,headless:true}:{channel:'chrome',headless:true});
const contexts=[];let posts=0,puts=0;
async function actor(student=false){
 const context=await browser.newContext({viewport:{width:1280,height:900}});contexts.push(context);const page=await context.newPage();page.setDefaultTimeout(10000);
 const errors=[];page.on('pageerror',e=>errors.push(e.message));
 await page.route(u=>u.pathname.startsWith('/api/'),async route=>{
  const request=route.request(),u=new URL(request.url()),path=u.pathname;
  if(path.startsWith(base+'/')){
   if(path===api+'/dot-xet'&&request.method()==='POST')posts++;
   if(path.startsWith(api+'/dot-xet/')&&request.method()==='PUT')puts++;
   const response=await route.fetch({url:bridge+path+u.search,maxRetries:0});return route.fulfill({response});
  }
  const send=json=>route.fulfill({status:200,json});
  if(path==='/api/xac-thuc/lam-moi-token')return send({accessToken:student?'hi-student':'hi-specialist',expiresIn:900});
  if(path==='/api/xac-thuc/toi')return send({accountId:student?'hi-sv':'hi-cv',username:student?'SYN Sinh viên':'SYN Chuyên viên',functions:[]});
  if(path==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return send({student,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(path==='/api/xac-thuc/dang-xuat')return route.fulfill({status:204});
  return route.fulfill({status:404,json:{code:'NOT_FOUND'}});
 });
 const get=async path=>{const r=await page.request.get(bridge+path,{headers:{Authorization:'Bearer '+(student?'hi-student':'hi-specialist')}});assert.equal(r.status(),200);return{body:await r.json(),etag:r.headers().etag};};
 return{context,page,errors,get};
}
try{
 const cv=await actor();const {page,get}=cv;
 const catalog=await get(api+'/pham-vi-nguon?sourceSemesterId='+source+'&nationalMajorId='+major+'&page=0&size=100');assert.equal(catalog.body.formatVersion,3);assert.deepEqual(catalog.body.items.map(x=>x.programId).sort(),[a,b].sort());assert(!catalog.body.items.some(x=>x.programId===future));assert(catalog.body.items.every(x=>!('cohortId' in x)&&!('studentCount' in x)));
 await page.goto(url);await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).check();await page.getByLabel('Ngành',{exact:true}).selectOption(major);
 await page.getByRole('checkbox',{name:'CTĐT thực hành A · Ngành thực hành HB h/i',exact:true}).check();await page.getByRole('checkbox',{name:'CTĐT thực hành B · Ngành thực hành HB h/i',exact:true}).check();await expect(page.getByText('CTĐT kỳ sau chưa khả dụng',{exact:true})).toHaveCount(0);
 await page.getByLabel('Quyết định',{exact:true}).selectOption('1414/QĐ-ĐHBK');await page.getByLabel('Phiên quy tắc',{exact:true}).selectOption(rule);await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption('false');await page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption('KHONG_LOC');
 await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true})).toBeVisible();
 const id=new URL(page.url()).searchParams.get('dotXetId');assert(id);let root=await get(api+'/dot-xet/'+id),scope=await get(api+'/dot-xet/'+id+'/pham-vi');const scopeId=scope.body.scope.id;
 assert.equal(root.body.inputRevision,1);assert.equal(scope.body.scope.formatVersion,3);assert.deepEqual(scope.body.scope.groups.map(x=>[x.programId,x.studentCount]).sort(),[[a,1],[b,1]].sort());
 await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText('1 sinh viên nguồn');let expected=1;
 for(const graduation of ['false','true'])for(const type of ['CN','KS','KHONG_LOC']){
  await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption(graduation);await page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption(type);await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await expect(page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true})).toBeVisible();
  root=await get(api+'/dot-xet/'+id);scope=await get(api+'/dot-xet/'+id+'/pham-vi');expected++;assert.equal(root.body.inputRevision,expected);assert.equal(root.body.applyGraduationEligibility,graduation==='true');assert.equal(root.body.programTypeFilter,type);assert.equal(scope.body.scope.id,scopeId);assert.equal(root.etag,scope.body.roundEtag);
  await expect(page.getByRole('region',{name:'Cấu hình đã lưu'})).toContainText(graduation==='true'?'Áp dụng':'Không áp dụng');
 }
 const before=root;await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await expect(page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true})).toBeVisible();root=await get(api+'/dot-xet/'+id);assert.equal(root.etag,before.etag);assert.equal(root.body.inputRevision,7);
 await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();await page.getByLabel('Ngành',{exact:true}).selectOption(major);await page.getByRole('checkbox',{name:'CTĐT thực hành B · Ngành thực hành HB h/i',exact:true}).uncheck();await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await expect(page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true})).toBeVisible();
 root=await get(api+'/dot-xet/'+id);scope=await get(api+'/dot-xet/'+id+'/pham-vi');assert.equal(root.body.inputRevision,8);assert.notEqual(scope.body.scope.id,scopeId);assert.equal(scope.body.scope.groups.length,1);assert.equal(scope.body.scope.groups[0].programId,a);
 await page.reload();await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText('CTĐT thực hành A');await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).not.toContainText('CTĐT thực hành B');await expect(page.getByRole('region',{name:'Cấu hình đã lưu'})).toContainText('Áp dụng');
 await page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await expect(page.getByRole('row').filter({hasText:root.body.name})).toContainText('Nháp');assert.equal(posts,1);assert.equal(puts,8);assert.deepEqual(cv.errors,[]);
 const sv=await actor(true);await sv.page.goto(url+'&dotXetId='+id);await expect(sv.page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();await expect(sv.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toHaveCount(0);
 const denied=await sv.page.request.get(bridge+api+'/dot-xet/'+id,{headers:{Authorization:'Bearer hi-student'}});assert.equal(denied.status(),403);assert.deepEqual(sv.errors,[]);
 console.log('HB-HI SQL browser PASS: catalogue cutoff, group create, six choices/readback, config-only scope retained, no-op tag, scope replacement/reload/list, student UI/API403. POST1 PUT8; counter8. Auth/identity/roles STUB; production HB and SQL REAL; outer transaction ROLLBACK.');
}catch(e){console.error(e.message);for(const context of contexts)for(const page of context.pages())console.error(await page.locator('body').innerText());process.exitCode=1;}finally{await browser.close();}
