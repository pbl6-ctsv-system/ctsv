// T03.3k: daily dev.ps1 launcher, genuine HTTPS/JWT/SQL. No route interception or token storage.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {readFile,writeFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
import {createInterface} from 'node:readline/promises';
const base='/api/ctsv/hoc-bong',api=base+'/kkht',route='/hoc-bong/kkht/dot-xet';
const keys=['ruleVersionId','applyGraduationEligibility','programTypeFilter'];
export function stages(s){
 const url=(source,root)=>s.origin+route+'?hocKyNguonId='+source+(root?'&dotXetId='+root:'');
 const read=async(actor,path,options={})=>{
  const response=await actor.page.request.fetch(s.origin+path,{...options,headers:{Authorization:'Bearer '+actor.token,...options.headers},maxRetries:0});
  return{status:response.status(),etag:response.headers().etag,body:response.headers()['content-type']?.includes('json')?await response.json():null};
 };
 const get=async(actor,path)=>{const r=await read(actor,path);assert.equal(r.status,200,path);return r;};
 const rootContext=async id=>{const root=await get(s.cv,api+'/dot-xet/'+id),scope=await get(s.cv,api+'/dot-xet/'+id+'/pham-vi');assert.equal(root.etag,scope.body.roundEtag);return{...root,scope:scope.body.scope};};
 const configure=async(page,graduation,type)=>{
  await page.getByLabel('Quyết định',{exact:true}).selectOption('1414/QĐ-ĐHBK');await page.getByLabel('Phiên quy tắc',{exact:true}).selectOption(s.rule.id);
  await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption(String(graduation));await page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption(type);
 };
 const displayed=async()=>{await expect(s.cv.page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true})).toBeVisible();};
 const actor=async role=>{
  const context=await s.browser.newContext({viewport:{width:1280,height:900},ignoreHTTPSErrors:false}),page=await context.newPage();s.contexts.push(context);page.setDefaultTimeout(10000);
  const result={page,context,token:null};page.on('response',async response=>{const p=new URL(response.url()).pathname;s.network??=[];if(p.startsWith('/api/xac-thuc/')||p.endsWith('/toi/nhom-chuc-nang')||p.endsWith('/toi/quyen-giao-dien'))s.network.push({path:p,status:response.status()});if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(p)&&response.status()===200){const b=await response.json().catch(()=>null);if(b?.accessToken)result.token=b.accessToken;}});
  await page.goto(s.origin);await expect(page.getByRole('heading',{name:'Đăng nhập CTSV',exact:true})).toBeVisible();
  await page.getByLabel('Tên đăng nhập',{exact:true}).fill(s.accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(s.accounts[role].password);
  const pending=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.request().method()==='POST');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();const login=await pending;assert.equal(login.status(),200);
  result.token=(await login.json()).accessToken;assert(result.token);await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();return result;
 };
 return[
  ['login-and-policy',async()=>{
   s.cv??=await actor('specialist');const capability=await get(s.cv,base+'/toi/nhom-chuc-nang');assert.equal(capability.body.specialist,true);
   const source=await get(s.cv,base+'/hoc-ky-nguon/'+s.fixture.sourceSemesterId);assert(source.body.name.includes('SYN HB 0.5'));assert.equal(source.body.code,'8810');
   const catalog=await get(s.cv,api+'/pham-vi-nguon?sourceSemesterId='+s.fixture.sourceSemesterId+'&nationalMajorId='+s.fixture.nationalMajorId+'&page=0&size=100');assert.equal(catalog.body.formatVersion,3);assert.deepEqual(catalog.body.items.map(x=>x.programId).sort(),[s.fixture.programA,s.fixture.programB].sort());assert(!catalog.body.items.some(x=>x.programId===s.fixture.programFuture));assert(catalog.body.items.every(x=>!('cohortId' in x)&&!('studentCount' in x)));
   const template=JSON.parse(await readFile(new URL('../../src/test/resources/fixtures/hocbong/rules/bootstrap-v2.json',import.meta.url),'utf8'));template.legalBasis=s.fixture.marker+' · mẫu quyết định1414 thực hành';
   const list=await get(s.cv,api+'/phien-quy-tac?formatVersion=2&page=0&size=100');const owned=list.body.items.filter(x=>x.legalBasis===template.legalBasis);
   assert(owned.length<=1);if(owned.length)s.rule=owned[0];else{assert.equal(list.body.totalElements,0,'An existing real rule2 is not a synthetic bootstrap; no overwrite');const created=await read(s.cv,api+'/phien-quy-tac',{method:'POST',data:template});assert.equal(created.status,201);s.rule=created.body;}
   assert.equal(s.rule.formatVersion,2);for(const key of ['decisionNumber','legalBasis','effectiveFrom','effectiveTo','parentVersionId','conditions','levels'])assert.deepEqual(s.rule[key],template[key]);
   s.legacyRule=(await get(s.cv,api+'/phien-quy-tac/'+s.fixture.legacyRuleId)).body;assert.equal(s.legacyRule.formatVersion,1);assert.equal(s.legacyRule.decisionNumber,null);
  }],
  ['discover-create-readback',async()=>{
   const page=s.cv.page,list=await get(s.cv,api+'/dot-xet?sourceSemesterId='+s.fixture.sourceSemesterId+'&page=0&size=20');assert(list.body.items.length<=1);
   if(list.body.items.length){s.root=await rootContext(list.body.items[0].id);assert.equal(s.root.body.ruleVersionId,s.rule.id);await page.goto(url(s.fixture.sourceSemesterId,s.root.body.id));await displayed();return;}
   // Root intentionally offers explicit restore; keep the authenticated workspace for discovery.
   const restore=page.getByRole('button',{name:'Tiếp tục đăng nhập',exact:true});if(await restore.isVisible())await restore.click();
   await page.getByRole('button',{name:/Học bổng/i}).click();await page.getByRole('link',{name:'Đợt xét KKHT',exact:true}).click();
   await page.getByRole('combobox',{name:'Tìm học kỳ',exact:true}).fill('8810');await page.getByRole('option').filter({hasText:'8810'}).click();await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();
   await page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).check();await page.getByLabel('Ngành',{exact:true}).selectOption(s.fixture.nationalMajorId);
   for(const name of ['A','B'])await page.getByRole('checkbox',{name:`CTĐT thực hành ${name} HB 0.5 · Ngành thực hành HB 0.5`,exact:true}).check();
   await configure(page,false,'KHONG_LOC');await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await displayed();s.root=await rootContext(new URL(page.url()).searchParams.get('dotXetId'));
   assert.equal(s.root.body.inputRevision,1);assert.equal(s.root.scope.formatVersion,3);assert.deepEqual(s.root.scope.groups.map(g=>[g.programId,g.studentCount]).sort(),[[s.fixture.programA,1],[s.fixture.programB,1]].sort());
   await expect(page.getByRole('region',{name:'Cấu hình đã lưu'})).toContainText('Không lọc');await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText('1 sinh viên nguồn');
  }],
  ['edit-config-and-list',async()=>{
   const page=s.cv.page;s.change??={before:await rootContext(s.root.body.id)};const before=s.change.before;
   const target={ruleVersionId:s.rule.id,applyGraduationEligibility:!before.body.applyGraduationEligibility,programTypeFilter:before.body.programTypeFilter==='KS'?'CN':'KS'};
   const current=await rootContext(before.body.id);
   if(current.body.inputRevision===before.body.inputRevision+1&&keys.every(k=>current.body[k]===target[k])){s.root=current;await page.goto(url(s.fixture.sourceSemesterId,current.body.id));await displayed();return;}
   assert.equal(current.etag,before.etag,'Fixture changed concurrently; no overwrite');assert.equal(current.body.ruleVersionId,s.rule.id);assert.equal(current.body.status,'draft');
   await page.goto(url(s.fixture.sourceSemesterId,before.body.id));await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();await configure(page,target.applyGraduationEligibility,target.programTypeFilter);await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await displayed();s.root=await rootContext(before.body.id);
   assert.equal(s.root.scope.id,before.scope.id);assert.equal(s.root.body.inputRevision,before.body.inputRevision+1);for(const key of keys)assert.equal(s.root.body[key],target[key]);
   await expect(page.getByRole('region',{name:'Cấu hình đã lưu'})).toContainText(target.applyGraduationEligibility?'Áp dụng':'Không áp dụng');await page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await expect(page.getByRole('row').filter({hasText:s.root.body.name})).toContainText('Nháp');
  }],
  ['legacy-read-and-reselect',async()=>{
   const page=s.cv.page;
   for(const format of [1,2]){
    const id=s.fixture['legacyRound'+format],source=format===1?s.fixture.priorSemesterId:s.fixture.futureSemesterId;const value=await rootContext(id);
    await page.goto(url(source,id));await displayed();
    if(value.scope.formatVersion===format){await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText('Khóa lịch sử SYN');await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText((format===1?'7':'8')+' sinh viên nguồn');assert.equal(value.body.inputRevision,0);}
    else assert.equal(value.scope.formatVersion,3,'Unexpected owned legacy snapshot');
   }
   const prior=await rootContext(s.fixture.legacyRound1);if(prior.scope.formatVersion===3){assert.equal(prior.body.ruleVersionId,s.rule.id);return;}
   assert.equal(prior.scope.formatVersion,1);s.oldScopeId=prior.scope.id;await page.goto(url(s.fixture.priorSemesterId,prior.body.id));await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();await page.getByRole('button',{name:'Chọn lại phạm vi và cấu hình',exact:true}).click();
   await page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).check();await page.getByLabel('Ngành',{exact:true}).selectOption(s.fixture.nationalMajorId);await page.getByRole('checkbox',{name:'CTĐT thực hành A HB 0.5 · Ngành thực hành HB 0.5',exact:true}).check();await configure(page,false,'KHONG_LOC');await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await displayed();
   const after=await rootContext(prior.body.id);assert.equal(after.scope.formatVersion,3);assert.equal(after.body.inputRevision,1);assert.notEqual(after.scope.id,s.oldScopeId);assert.equal(after.body.ruleVersionId,s.rule.id);assert.equal((await get(s.cv,api+'/phien-quy-tac/'+s.fixture.legacyRuleId)).body.usedAt,s.legacyRule.usedAt);
  }],
  ['retired-api-and-sequence',async()=>{
   for(const [method,suffix] of [['GET',''],['GET','/nguon?kind=PROGRAM'],['GET','/7'],['POST',''],['PUT','/7'],['DELETE','/7']])assert.equal((await read(s.cv,api+'/to-hop-dao-tao'+suffix,{method,...(['POST','PUT'].includes(method)?{data:{}}:{})})).status,404,method+' retired');
   const catalog=await get(s.cv,api+'/pham-vi-nguon?sourceSemesterId='+s.fixture.sourceSemesterId+'&page=0&size=100');
   const second=await read(s.cv,api+'/dot-xet',{method:'POST',headers:{'Idempotency-Key':crypto.randomUUID()},data:{sourceSemesterId:s.fixture.sourceSemesterId,catalogRevision:catalog.body.catalogRevision,scope:{mode:'groups',groups:[{nationalMajorId:s.fixture.nationalMajorId,programId:s.fixture.programA}]},ruleVersionId:s.rule.id,applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'}});assert.equal(second.status,409);assert.equal(second.body.code,'ROUND_SEQUENCE_NOT_READY');
  }],
  ['student-denied-and-mobile',async()=>{
   s.sv??=await actor('student');await s.sv.page.goto(url(s.fixture.sourceSemesterId,s.root.body.id));await expect(s.sv.page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();assert.equal((await read(s.sv,api+'/dot-xet/'+s.root.body.id)).status,403);await expect(s.sv.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toHaveCount(0);
   await s.cv.page.setViewportSize({width:360,height:800});await s.cv.page.goto(url(s.fixture.sourceSemesterId,s.root.body.id));await displayed();assert(await s.cv.page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));await expect(s.cv.page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText('CTĐT thực hành A HB 0.5');
  }]
 ];
}
if(process.argv[1]&&import.meta.url===pathToFileURL(process.argv[1]).href){
 const accounts=JSON.parse(process.env.CTSV_HB_DEV_ACCOUNTS),fixture=JSON.parse(process.env.CTSV_HB_DEV_FIXTURE);delete process.env.CTSV_HB_DEV_ACCOUNTS;delete process.env.CTSV_HB_DEV_FIXTURE;
 const origin=process.env.CTSV_FRONTEND_ORIGIN;assert.match(origin,/^https:\/\/127\.0\.0\.1:[1-9][0-9]{0,4}$/);assert.equal(fixture.database,'ctsv_dev');assert.equal(fixture.marker,'SYN-HB-V05-20261130');
 const browser=await chromium.launch(process.env.CTSV_CHROME_PATH?{executablePath:process.env.CTSV_CHROME_PATH,headless:true}:{channel:'chrome',headless:true});const state={accounts,fixture,origin,browser,contexts:[]},passed=[];let index=0,work=stages(state);
 const safe=value=>{let text=String(value).replace(/eyJ[A-Za-z0-9_.-]+/g,'[TOKEN]');for(const a of Object.values(accounts))text=text.replaceAll(a.password,'[SECRET]');return text;};
 try{
  while(index<work.length){const [name,run]=work[index];try{await run();passed.push(name);console.log(name+' PASS (DEV HTTPS/JWT/SQL REAL)');index++;}catch(e){console.error(name+' FAIL: '+safe(e.message));if(process.env.CTSV_HB_KEEP_ON_FAILURE!=='1')throw e;console.error('Context preserved. Enter retry after diagnosis/fix, or stop. Writes are checked before retry.');const input=createInterface({input:process.stdin,output:process.stdout});const answer=await input.question('');input.close();if(answer.trim()!=='retry')throw e;work=(await import(import.meta.url+'?retry='+Date.now())).stages(state);}}
  await writeFile(process.env.CTSV_DEV_HOME+'/hocbong-v05-smoke.json',JSON.stringify({when:new Date().toISOString(),origin,database:'ctsv_dev',marker:fixture.marker,passed,rootId:state.root.body.id,inputRevision:state.root.body.inputRevision,scopeId:state.root.scope.id,real:'daily launcher HTTPS/JWT/HB/Foundation/SQL; no mocks'},null,2));
  for(const a of [state.cv,state.sv]){await a.page.getByRole('button',{name:'Đăng xuất',exact:true}).click();await expect(a.page.getByRole('heading',{name:'Đăng nhập CTSV',exact:true})).toBeVisible();a.token=null;}
  console.log(passed.length+' DEV stages PASS; no reset/CSV overwrite/engine proof.');
 }catch(e){console.error(safe(e.message));process.exitCode=1;}finally{await browser.close();}
}
