// REAL daily launcher / ctsv_dev. Synthetic configured accounts, existing SYN9810 only.
// No source writes, screenshots, credentials/storage-state files or automatic POST retries.
import {chromium,expect as baseExpect} from '@playwright/test';
import assert from 'node:assert/strict';
import {randomUUID} from 'node:crypto';
import {readFile,writeFile} from 'node:fs/promises';
import {createInterface} from 'node:readline/promises';
import {execFile} from 'node:child_process';
import {promisify} from 'node:util';
import {withTemporaryDeny,verifiedSyntheticGrant} from './hocbong-authz-grant-scope.mjs';
const accounts=JSON.parse(process.env.CTSV_HB_DEV_ACCOUNTS),fixture=JSON.parse(process.env.CTSV_HB_DEV_FIXTURE),published=JSON.parse(process.env.CTSV_HB_DEV_PUBLISHED);
const apply=process.env.CTSV_HB_APPLY_GRANT==='true',prepare=process.env.CTSV_HB_PREPARE_FIXTURE==='true',origin=process.env.CTSV_FRONTEND_ORIGIN,home=process.env.CTSV_DEV_HOME;
for(const key of ['CTSV_HB_DEV_ACCOUNTS','CTSV_HB_DEV_FIXTURE','CTSV_HB_DEV_PUBLISHED','CTSV_HB_APPLY_GRANT','CTSV_HB_PREPARE_FIXTURE'])delete process.env[key];
assert.equal(fixture.Database,'ctsv_dev');assert.equal(fixture.Marker,'SYN-HB-T091A-20261211');assert.equal(published.Marker,fixture.Marker);
const api='/api/ctsv/hoc-bong/quan-ly',adminApi='/api/ctsv/nen-tang/quan-tri/phan-quyen',media='application/vnd.ctsv.hocbong.groups-1+json';
const READ='hocbong.kkht.round.read',CONFIG='hocbong.kkht.config.manage',MANAGE='hocbong.kkht.round.manage',UPLOAD='ctsv.files.uploadDocument';
const browser=await chromium.launch({channel:'chrome',headless:true}),actors=[],passed=[],notVerified=[],state={};
const expect=baseExpect.configure({timeout:20000});
const safe=value=>Object.values(accounts).reduce((text,a)=>text.replaceAll(a.password,'[REDACTED]'),String(value)).replace(/eyJ[A-Za-z0-9_.-]+/g,'[REDACTED_JWT]');
async function actor(role){
 const context=await browser.newContext({viewport:{width:1600,height:1000},acceptDownloads:true}),page=await context.newPage(),value={context,page,token:null,errors:[],paths:[]};actors.push(value);page.setDefaultTimeout(20000);
 page.on('pageerror',e=>value.errors.push(e.message));page.on('request',r=>value.paths.push(new URL(r.url()).pathname));
 page.on('response',async r=>{if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(new URL(r.url()).pathname)&&r.status()===200){const body=await r.json().catch(()=>null);if(body?.accessToken)value.token=body.accessToken;}});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[role].password);
 const response=page.waitForResponse(r=>r.url().endsWith('/dang-nhap')&&r.request().method()==='POST');await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();assert.equal((await response).status(),200);await expect(page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();assert(value.token);return value;
}
async function request(a,path,{method='GET',data,etag,key,accept=media}={}){
 const response=await a.page.request.fetch(origin+path,{method,data,headers:{Authorization:'Bearer '+a.token,Accept:accept,...(data?{'Content-Type':'application/json'}:{}),...(etag?{'If-Match':etag}:{}),...(key?{'Idempotency-Key':key}:{})},maxRetries:0,timeout:30000});
 const type=response.headers()['content-type']??'';return {status:response.status(),headers:response.headers(),body:type.includes('json')?await response.json():null,response};
}
async function get(a,path,accept=media){const result=await request(a,path,{accept});assert.equal(result.status,200,path);return result;}
async function bootstrap(a){return(await get(a,'/api/ctsv/nen-tang/toi/quyen-han','application/json')).body;}
async function step(name,work){if(await work()===false){notVerified.push(name);console.log('HBAZ DEV NOT VERIFIED '+name);return;}passed.push(name);console.log('HBAZ DEV PASS '+name);}
async function refreshUi(a){await a.page.goto(origin+'/quan-ly/hoc-bong/dot-xet');await expect(a.page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();}
try {
 await step('admin-and-specialist-real-login',async()=>{
  state.admin=await actor('admin');state.cv=await actor('specialist');const boot=await bootstrap(state.cv);assert(boot.identity.staffId,'Existing DEV specialist must have a staff profile; never attach a source profile implicitly');state.userId=boot.identity.userId;
  const adminBoot=await bootstrap(state.admin);state.adminUserId=adminBoot.identity.userId;assert(!adminBoot.managementPermissions.HOC_BONG?.includes(READ),'Admin Auth has no implicit HB business permission');
 });
 await step('minimal-canonical-grant-via-public-admin-api',async()=>{
  const grants=(await get(state.admin,adminApi+'/cap-quyen?userId='+state.userId+'&roleCode=cv_ctsv&moduleCode=HOC_BONG&status=ACTIVE','application/json')).body.items;
  assert(grants.length<=1,'Unexpected overlapping canonical DEV grant; inspect without changing it');
  if(grants.length){state.grantId=grants[0].grantId;try{state.grantReceipt=JSON.parse(await readFile(home+'/hocbong-hbaz-grant.json','utf8'));}catch(error){if(error.code!=='ENOENT')throw error;}}
  else {
   assert(apply,'No canonical DEV grant. Review then run Hbaz.Smoke.ps1 -ApplySyntheticGrant; no grant was written.');
   const key=randomUUID(),result=await request(state.admin,adminApi+'/cap-quyen',{method:'POST',key,accept:'application/json',data:{userId:state.userId,roleCode:'cv_ctsv',moduleCode:'HOC_BONG',effectiveFrom:new Date(Date.now()-60000).toISOString(),effectiveTo:null,deniedPermissionCodes:[],reason:'SYN-HBAZ-20261212 DEV canonical specialist rollout'}});
   assert([200,201].includes(result.status),'Grant outcome '+result.status+'; inspect public history before retrying');state.grantId=result.body.grantId;
   state.grantReceipt={Marker:'SYN-HBAZ-20261212',Database:'ctsv_dev',UserId:state.userId,GrantId:state.grantId,RequestId:key};await writeFile(home+'/hocbong-hbaz-grant.json',JSON.stringify(state.grantReceipt,null,2));
  }
  if(state.grantReceipt){const audit=(await get(state.admin,adminApi+'/nhat-ky?targetType=GRANT&targetId='+state.grantId+'&size=100','application/json')).body.items;state.ownedGrant=verifiedSyntheticGrant(state.grantReceipt,state.userId,state.grantId,state.adminUserId,audit);}
  const boot=await bootstrap(state.cv);for(const permission of [READ,CONFIG,MANAGE,UPLOAD])assert(boot.managementPermissions.HOC_BONG.includes(permission));
 });
 if(prepare)await step('owned-synthetic-rule-source-round-fund-worker-export',async()=>{
  const taskRoot=new URL('../../',import.meta.url),rulePath=api+'/kkht/phien-quy-tac';
  let rules=(await get(state.cv,rulePath+'?formatVersion=2','application/json')).body;
  if(!rules.items.length){
   const body=JSON.parse(await readFile(new URL('src/test/resources/fixtures/hocbong/rules/bootstrap-v2.json',taskRoot),'utf8'));body.legalBasis='SYN-HBAZ-20261212 — mẫu quy tắc 1414 để kiểm thử';
   const result=await request(state.cv,rulePath,{method:'POST',accept:'application/json',data:body});assert.equal(result.status,201,'Bootstrap rule: '+result.body?.code);
   rules=(await get(state.cv,rulePath+'?formatVersion=2','application/json')).body;
  }
  assert(rules.items.some(r=>r.decisionNumber==='1414/QĐ-ĐHBK'&&r.version===1),'Approved root rule missing; do not replace user policy');
  const seed=new URL('tools/dev/hocbong/BanXuat.Fixture.ps1',taskRoot);
  const result=await promisify(execFile)('pwsh',['-NoProfile','-File',decodeURIComponent(seed.pathname).replace(/^\/([A-Za-z]:)/,'$1'),'-Apply'],{cwd:decodeURIComponent(taskRoot.pathname).replace(/^\/([A-Za-z]:)/,'$1'),timeout:60000});console.log(result.stdout.trim());
  Object.assign(fixture,JSON.parse(await readFile(home+'/hocbong-t091a-fixture.json','utf8')));
  const existing=await request(state.cv,api+'/kkht/lenh-tao-dot/'+fixture.RoundRequestId,{accept:'application/json'});let roundId;
  if(existing.status===404){
   const catalog=(await get(state.cv,api+'/kkht/pham-vi-nguon?semesterId='+fixture.SemesterId+'&cohortId='+fixture.CohortId+'&facultyId='+fixture.FacultyId+'&internalMajorId='+fixture.InternalMajorId)).body;assert.equal(catalog.items.length,1);assert(catalog.items[0].selectable);
   const made=await request(state.cv,api+'/kkht/dot-xet',{method:'POST',key:fixture.RoundRequestId,data:{semesterId:fixture.SemesterId,catalogRevision:catalog.catalogRevision,scope:{mode:'groups',groups:[{cohortId:fixture.CohortId,internalMajorId:fixture.InternalMajorId}]},ruleVersionId:fixture.RuleVersionId,applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'}});assert([200,201].includes(made.status),'Round creation '+made.body?.code);roundId=made.body.id;
  }else{assert.equal(existing.status,200);roundId=existing.body.roundId;}
  const roundPath=api+'/kkht/dot-xet/'+roundId,funds=(await get(state.cv,roundPath+'/quy')).body;assert.equal(funds.groups.length,1);const fundPath=roundPath+'/quy/'+fixture.CohortId+'/'+fixture.InternalMajorId;
  if(funds.groups[0].fund.current===null){
   const preview=(await request(state.cv,fundPath+'/xem-truoc',{method:'POST',data:{roundEtag:funds.roundEtag}}));assert.equal(preview.status,200);assert.equal(preview.body.totalTuition,fixture.ExpectedTuition);assert.equal(preview.body.budget,fixture.ExpectedBudget);
   const confirmed=await request(state.cv,fundPath,{method:'PUT',etag:preview.body.fundEtag,data:{roundEtag:funds.roundEtag,previewRevision:preview.body.previewRevision}});assert.equal(confirmed.status,200);
  }else assert.equal(funds.groups[0].fund.current.budget,fixture.ExpectedBudget);
  const runKey='a091a001-1211-4000-8000-000000000001';let run=await request(state.cv,roundPath+'/yeu-cau-chay-xet/'+runKey);
  if(run.status===404){
   const context=(await get(state.cv,roundPath+'/ngu-canh-chay-xet')).body;assert(context.canStart,'Owned sample run not ready; no source repair');
   const intent={Database:'ctsv_dev',Marker:fixture.Marker,RoundId:roundId,RoundEtag:context.roundEtag,Body:{requestId:runKey,contextRevision:context.contextRevision,fundRevision:context.fundRevision}};
   const file=home+'/hocbong-hbaz-run-'+roundId+'.json';let saved;
   try{saved=JSON.parse(await readFile(file,'utf8'));assert.equal(saved.RoundId,roundId);assert.equal(saved.Marker,fixture.Marker);assert.equal(saved.Body.requestId,runKey);}catch(error){if(error.code!=='ENOENT')throw error;await writeFile(file,JSON.stringify(intent,null,2),{flag:'wx'});saved=intent;}
   run=await request(state.cv,roundPath+'/lan-xet',{method:'POST',etag:saved.RoundEtag,data:saved.Body});assert([200,202].includes(run.status),'Run submit '+run.body?.code+'; read the existing request before retry');
  }else assert.equal(run.status,200);
  const runPath=roundPath+'/lan-xet/'+run.body.id,deadline=Date.now()+90000;let view;
  do{view=(await get(state.cv,runPath)).body;assert(!['failed','stale'].includes(view.status),'Sample run '+view.status);if(view.status==='succeeded')break;await new Promise(resolve=>setTimeout(resolve,200));}while(Date.now()<deadline);
  assert.equal(view.status,'succeeded');assert(view.resultAvailable);const rows=(await get(state.cv,runPath+'/ket-qua')).body;assert.equal(rows.totalElements,3);assert(rows.items.every(r=>r.studentNumber.startsWith(fixture.Marker)));
  const selectionKey='a091a002-1211-4000-8000-000000000001',selection=await request(state.cv,runPath+'/lua-chon-xuat',{method:'POST',etag:'"'+rows.resultHash+'"',data:{requestId:selectionKey,resultHash:rows.resultHash,selection:{mode:'all'}}});assert([200,201].includes(selection.status));assert.equal(selection.body.selectedCount,2);
  const exportKey='a091a003-1211-4000-8000-000000000001',exports=runPath+'/ban-xuat';let exported=await request(state.cv,exports+'/lenh/'+exportKey);
  if(exported.status===404){exported=await request(state.cv,exports,{method:'POST',etag:'"'+rows.resultHash+'"',data:{requestId:exportKey,selectionId:selection.body.id,templateVersion:'KKHT-PRE-COUNCIL-1'}});assert([200,201].includes(exported.status));}else assert.equal(exported.status,200);
  const sample={Task:'HBAZ',Database:'ctsv_dev',Marker:fixture.Marker,RoundId:roundId,RunId:run.body.id,SelectionId:selection.body.id,ExportId:exported.body.id,SelectedCount:selection.body.selectedCount};Object.assign(published,sample);await writeFile(home+'/hocbong-hbaz-sample.json',JSON.stringify(sample,null,2));
 });
 await step('menu-to-round-results-and-no-legacy-probe',async()=>{
  // Shared Auth intentionally requires Continue login after a full reload of '/'.
  // Restore the existing cookie session once; do not resubmit the password or change Auth.
  await state.cv.page.goto(origin+'/');await state.cv.page.getByRole('button',{name:'Tiếp tục đăng nhập',exact:true}).click();await expect(state.cv.page.getByRole('button',{name:'Đăng xuất',exact:true})).toBeVisible();const nav=state.cv.page.getByRole('navigation',{name:'Chức năng CTSV',exact:true});await expect(nav.getByRole('link',{name:'Học bổng',exact:true,includeHidden:true})).toBeAttached();const management=nav.getByRole('button',{name:'Quản lý',exact:true});if(await management.getAttribute('aria-expanded')==='false')await management.click();await nav.getByRole('link',{name:'Học bổng',exact:true}).click();await nav.getByRole('link',{name:'Đợt xét KKHT',exact:true}).click();await expect(state.cv.page.getByRole('heading',{name:'Danh sách đợt xét',exact:true})).toBeVisible();assert(state.cv.page.url().includes('/quan-ly/hoc-bong/dot-xet'));
  assert(!state.cv.paths.some(p=>p.endsWith('/toi/nhom-chuc-nang')),'Unified bootstrap must not probe legacy HB capability');
  const lookup=(await get(state.cv,api+'/kkht/lenh-tao-dot/'+fixture.RoundRequestId,'application/json')).body;
  const rounds=(await get(state.cv,api+'/kkht/dot-xet?semesterId='+fixture.SemesterId)).body;assert(rounds.items.some(r=>r.id===lookup.roundId));
  state.root=api+'/kkht/dot-xet/'+lookup.roundId;state.base=state.root+'/lan-xet/'+published.RunId;
  state.round=(await get(state.cv,state.root)).body;state.results=(await get(state.cv,state.base+'/ket-qua')).body;assert.equal(state.results.totalElements,3);assert.equal(state.results.items.filter(r=>r.status==='DAT').length,2);
  await state.cv.page.goto(origin+'/quan-ly/hoc-bong/dot-xet?hocKyId='+fixture.SemesterId+'&dotXetId='+lookup.roundId+'&manHinh=chay-xet&lanXetId='+published.RunId);await expect(state.cv.page.getByRole('heading',{name:'Chạy xét và lịch sử',exact:true})).toBeVisible();
 });
 await step('exact-existing-export-xlsx-revision-and-alias-policy',async()=>{
  const exports=(await get(state.cv,state.base+'/ban-xuat')).body;assert(exports.items.length>0);state.exportId=exports.items[0].id;
  const file=await request(state.cv,state.base+'/ban-xuat/'+state.exportId+'/noi-dung',{accept:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'});assert.equal(file.status,200);const bytes=await file.response.body();assert(bytes.length>1000);assert.equal(bytes.subarray(0,2).toString(),'PK');assert(file.headers['content-disposition'].includes('ban-'+state.exportId+'.xlsx'));assert(file.headers['x-authz-revision']);assert.match(file.headers.vary,/Authorization/i);
  await state.cv.page.getByRole('button',{name:'Xem danh sách xuất trước Hội đồng',exact:true}).click();const panel=state.cv.page.getByRole('region',{name:'Xuất trước Hội đồng',exact:true});await expect(panel).toBeVisible();await panel.getByRole('button',{name:'Lịch sử bản xuất',exact:true}).click();const history=state.cv.page.getByRole('dialog',{name:'Lịch sử bản xuất trước Hội đồng',exact:true});await history.getByRole('button',{name:'Xem bản xuất #'+state.exportId,exact:true}).click();const detail=state.cv.page.getByRole('dialog',{name:'Chi tiết bản xuất #'+state.exportId,exact:true});await expect(detail).toBeVisible();const download=state.cv.page.waitForEvent('download');await detail.getByRole('button',{name:'Tải lại Excel bản #'+state.exportId,exact:true}).click();const downloaded=await download;assert.equal(downloaded.suggestedFilename(),`hoc-bong-kkht-dot-${state.round.id}-ban-${state.exportId}.xlsx`);let downloadedSize=0;for await(const chunk of await downloaded.createReadStream())downloadedSize+=chunk.length;assert(downloadedSize>1000);await state.cv.page.keyboard.press('Escape');
  const alias=await get(state.cv,state.root.replace('/quan-ly',''));assert.equal(alias.body.id,state.round.id);assert(!('allowedActions'in alias.body));
 });
 await step('read-only-after-reload-and-restore-owned-grant',async()=>{
  if(!state.ownedGrant){console.log('Existing grant lacks the verified HBAZ synthetic receipt; original DENY choices preserved.');return false;}
  const path=adminApi+'/cap-quyen/'+state.grantId,before=(await get(state.admin,path,'application/json'));const original=before.body.effectiveBreakdown.deniedPermissions;const blocked=[...new Set([...original,CONFIG,MANAGE,UPLOAD])].sort();
  await withTemporaryDeny({before,blocked,read:()=>get(state.admin,path,'application/json'),write:async(deniedPermissionCodes,etag,stage)=>{const result=await request(state.admin,path+'/ngoai-le-chan',{method:'PUT',etag,accept:'application/json',data:{deniedPermissionCodes,reason:'SYN-HBAZ-20261212 '+stage+' read-only smoke'}});assert.equal(result.status,200);},work:async()=>{
   const boot=await bootstrap(state.cv);assert.deepEqual(boot.managementPermissions.HOC_BONG,[READ]);
   const denied=await request(state.cv,api+'/kkht/phien-quy-tac',{method:'POST',data:{},accept:'application/json'});assert.equal(denied.status,403);assert(denied.body.authzAction);
   await refreshUi(state.cv);await expect(state.cv.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toHaveCount(0);assert.equal((await get(state.cv,state.root)).body.id,state.round.id);
  }});
  for(const permission of [READ,CONFIG,MANAGE,UPLOAD])assert((await bootstrap(state.cv)).managementPermissions.HOC_BONG.includes(permission));
 });
 await step('student-menu-direct-route-api-denied',async()=>{
  state.sv=await actor('student');const boot=await bootstrap(state.sv);assert(!boot.managementPermissions.HOC_BONG?.includes(READ));await expect(state.sv.page.getByRole('navigation',{name:'Chức năng CTSV',exact:true}).getByRole('link',{name:'Học bổng',exact:true})).toHaveCount(0);
  await state.sv.page.goto(origin+'/quan-ly/hoc-bong/dot-xet');await expect(state.sv.page.getByText(/không có quyền|không được phép/i).first()).toBeVisible();assert.equal((await request(state.sv,state.root)).status,403);assert.equal((await request(state.sv,state.root.replace('/quan-ly',''))).status,403);
  assert.equal((await request(state.sv,state.base+'/ban-xuat/'+state.exportId+'/noi-dung',{accept:'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'})).status,403);
 });
 for(const a of actors)assert.deepEqual(a.errors,[]);console.log('HBAZ_DEV_RESULT '+JSON.stringify({Database:'ctsv_dev',Backend:'REAL',Auth:'REAL',Foundation:'REAL',Storage:'not used',passed,notVerified,GrantId:state.grantId,readOnlyVerified:!!state.ownedGrant}));
} catch(error) {
 for(let index=0;index<actors.length;index++){const a=actors[index];console.error('HBAZ DOM '+JSON.stringify({actor:index,url:a.page.url(),headings:await a.page.getByRole('heading').allTextContents(),navigation:await a.page.getByRole('navigation',{name:'Chức năng CTSV',exact:true}).innerText().catch(()=>'(not present)')}));}
 console.error(safe(error.stack??error));console.error('HBAZ DEV failed. Context retained; inspect state before retrying any write. Press Enter to close after diagnosis.');
 const input=createInterface({input:process.stdin,output:process.stdout});await input.question('');input.close();process.exitCode=1;
} finally {for(const a of actors)await a.context.close();await browser.close();}
