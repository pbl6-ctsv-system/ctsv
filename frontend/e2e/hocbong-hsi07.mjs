// HSI-07 browser regression: synthetic HTTP STUB, no DB or credential storage.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {createInterface} from 'node:readline/promises';
import {semester,group,scope,round,check} from '../tests/fixtures/hocbong-grouped.mjs';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'https://127.0.0.1:5173',path='/hoc-bong/kkht/dot-xet',base='/api/ctsv/hoc-bong',media='application/vnd.ctsv.hocbong.groups-1+json';
const rule={...JSON.parse(await readFile(new URL('../tests/fixtures/hocbong-rule-v2.json',import.meta.url),'utf8')),id:'901',formatVersion:2,version:2,status:'used',usedAt:'2026-12-02T00:00:00Z',editable:false,lockReason:'USED',calculation:{tuitionBasis:'ACTUAL_PAID_TUITION',levelOrder:['A','B','C'],rankingOrder:['ACADEMIC_AVERAGE_DESC','CONDUCT_SCORE_DESC'],fallback:'HIGHEST_ELIGIBLE',rounding:{stage:'FINAL_AMOUNT',scale:0,mode:'HALF_UP'}}};
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
async function run(id,fn){
 const cases=process.argv[2]??process.env.CTSV_HB_CASE;if(cases&&!cases.split(',').some(k=>id.includes(k)))return;
 const context=await browser.newContext({viewport:{width:1280,height:900}}),page=await context.newPage();page.setDefaultTimeout(7000);
 const s={round:structuredClone(round),tag:'"grouped-v1"',rows:true,calls:[],errors:[],postMode:'ok',postCount:0,putMode:'ok',checkMode:'ok',student:false,legacy:null,receipt:false,catalogError:false};
 page.on('pageerror',e=>s.errors.push(e.message));
 await page.route(u=>u.pathname.startsWith('/api/'),async route=>{
  const req=route.request(),u=new URL(req.url()),p=u.pathname,method=req.method(),h=await req.allHeaders();
  const send=(body,status=200,extra={})=>route.fulfill({status,json:body,headers:{ETag:s.tag,...extra}}).catch(()=>{});
  if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(p))return send({accessToken:'synthetic-hsi07',expiresIn:900});
  if(p==='/api/xac-thuc/dang-xuat')return route.fulfill({status:204});
  if(p==='/api/xac-thuc/toi')return send({accountId:'synthetic',username:'SYNTHETIC',functions:[]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return send({student:s.student,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p===base+'/toi/nhom-chuc-nang')return send({student:s.student,specialist:!s.student});
  s.calls.push({path:p,query:u.search,method,query:Object.fromEntries(u.searchParams),accept:h.accept,tag:h['if-match'],key:h['idempotency-key'],body:method==='POST'||method==='PUT'?req.postDataJSON():null});
  if(s.student)return send({code:'FORBIDDEN'},403);
  if(p===base+'/kkht/dot-xet/701/ngu-canh-chay-xet')return send({roundEtag:s.tag,contextRevision:scope.catalogRevision,fundRevision:null,canStart:false,blockingReasons:['RUN_ENGINE_UNAVAILABLE'],activeRunId:null,latestRunId:null});
  if(p===base+'/hoc-ky/mac-dinh')return send({semester,reason:null});
  if(p===base+'/hoc-ky')return send({items:[semester],page:0,size:20,totalElements:1});
  if(p===base+'/hoc-ky/'+semester.id)return send(semester);
  if(p===base+'/kkht/phien-quy-tac')return send({items:[rule],page:0,size:100,totalElements:1});
  if(p===base+'/kkht/phien-quy-tac/901')return send(rule);
  if(p===base+'/kkht/pham-vi-nguon')return s.catalogError?send({code:'SCOPE_SOURCE_UNAVAILABLE'},503):send({formatVersion:5,catalogRevision:scope.catalogRevision,items:[{group,selectable:true,unavailableReason:null}],page:0,size:100,totalElements:1});
  if(p.startsWith(base+'/kkht/lenh-tao-dot/'))return s.receipt?send({requestId:p.split('/').at(-1),roundId:'701'}):send({code:'NOT_FOUND'},404);
  if(p===base+'/kkht/dot-xet'&&method==='POST'){
   s.postCount++;s.rows=true;s.receipt=true;if(s.postMode==='abort')return route.abort('failed');
   return send(s.round,201,{'Idempotency-Replayed':'false'});
  }
  if(p===base+'/kkht/dot-xet'){
   const items=s.rows?[{id:'701',semesterId:semester.id,number:s.round.number,name:s.round.name,status:'draft',inputModel:s.legacy?'LEGACY':'GROUPED'}]:[];return send({items,page:0,size:20,totalElements:items.length});
  }
  if(p===base+'/kkht/dot-xet/701'&&method==='PUT'){
   if(s.putMode==='conflict'){s.tag='"grouped-v2"';return send({code:'VERSION_CONFLICT'},412);}
   const b=req.postDataJSON();s.round={...s.round,ruleVersionId:b.ruleVersionId,applyGraduationEligibility:b.applyGraduationEligibility,programTypeFilter:b.programTypeFilter,inputRevision:s.round.inputRevision+1};s.tag='"grouped-v3"';return send(s.round);
  }
  if(p===base+'/kkht/dot-xet/701')return send(s.legacy??s.round);
  if(p===base+'/kkht/dot-xet/701/kiem-tra-du-lieu'){
   if(s.checkMode==='stale')return send({code:'VERSION_CONFLICT'},412);
   if(s.checkMode==='unavailable')return send({code:'DEPENDENCY_UNAVAILABLE'},503);
   const only=u.searchParams.get('notAssessed')==='true',students=only?[check.students[1]]:check.students;
   return send({...check,context:{round:s.round,roundEtag:s.tag,scope:s.round.scope},students,totalElements:students.length,...(s.checkMode==='missing'?{canUseData:false,tuitionTotal:null,errorCount:2,errors:[{studentId:'1001',field:'graduationEligible',code:'MISSING_VALUE'},{studentId:'1002',field:'tuition',code:'AMBIGUOUS_TUITION'}]}:{})});
  }
  if(!p.startsWith(base))return send({code:'FORBIDDEN'},403);
  throw new Error('Unexpected fixture request '+p);
 });
 const open=async(query='?hocKyId='+semester.id)=>{await page.goto(origin+path+query);const restore=page.getByRole('button',{name:'Tiếp tục đăng nhập',exact:true});if(await restore.isVisible())await restore.click();await expect(page.getByRole('main').getByRole('heading',{level:1})).toBeVisible();};
 const configure=async()=>{await page.getByLabel('Quyết định',{exact:true}).selectOption(rule.decisionNumber);await page.getByLabel('Phiên quy tắc',{exact:true}).selectOption(rule.id);await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption('false');await page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption('KHONG_LOC');};
 const addGroup=async()=>{await page.getByLabel('Khóa',{exact:true}).selectOption(group.cohortId);await page.getByLabel('Khoa',{exact:true}).selectOption(group.facultyId);await page.getByLabel('Ngành',{exact:true}).selectOption(group.internalMajorId);await expect(page.getByText('Toàn bộ 2 CTĐT của nhóm:',{exact:true})).toBeVisible();await expect(page.getByRole('checkbox')).toHaveCount(0);await page.getByRole('button',{name:'Thêm nhóm',exact:true}).click();};
 try{await fn({page,s,open,configure,addGroup});assert.deepEqual(s.errors,[]);console.log(id+' PASS HTTP STUB');passed++;await context.close();}
 catch(e){console.error(id+' FAIL '+e.message);console.error((await page.locator('body').ariaSnapshot().catch(()=>'(page unavailable)')).slice(-9000));
  // Keep the failed browser/context for investigation; no screenshot/storage-state files.
  const input=createInterface({input:process.stdin,output:process.stdout});
  for(;;){const line=await input.question('HSI07 retained context: eval JSON {"run":"return ..."}, or stop\n');if(line==='stop'){input.close();throw e;}try{const c=JSON.parse(line);console.log(await new Function('page','s','expect','return (async()=>{'+c.run+'})()')(page,s,expect));}catch(err){console.error(err.message);}}
 }
}
try{
 await run('HSI07-B01-create-whole-group-readback',async({page,s,open,addGroup,configure})=>{s.rows=false;await open();await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await addGroup();await configure();await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(page.getByRole('button',{name:'Đến quỹ nhóm',exact:true})).toBeVisible();const post=s.calls.find(c=>c.method==='POST'&&c.path.endsWith('/dot-xet'));assert.equal(post.accept,media);assert.deepEqual(post.body.scope,{mode:'groups',groups:[{cohortId:'101',internalMajorId:'401'}]});assert.equal(post.body.semesterId,semester.id);assert.equal(s.calls.filter(c=>c.path.endsWith('/kiem-tra-du-lieu')).length,0);await page.getByRole('button',{name:'Xem phạm vi và cấu hình',exact:true}).click();await expect(page.getByText('CTĐT B (KS)',{exact:false})).toBeVisible();await page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await expect(page.getByRole('region',{name:'Danh sách đợt xét',exact:true})).toBeVisible();assert(s.calls.filter(c=>c.path===base+'/kkht/dot-xet'&&c.method==='GET').every(c=>!new URLSearchParams(c.query).has('number')));});
 await run('HSI07-B05-create-unknown-receipt-no-duplicate',async({page,s,open,addGroup,configure})=>{s.rows=false;s.postMode='abort';await open();await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await addGroup();await configure();await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(page.getByRole('button',{name:'Kiểm tra kết quả tạo đợt',exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Gửi lại cùng yêu cầu',exact:true})).toBeDisabled();await page.getByRole('button',{name:'Kiểm tra kết quả tạo đợt',exact:true}).click();await expect(page.getByRole('button',{name:'Đến quỹ nhóm',exact:true})).toBeVisible();assert.equal(s.postCount,1);});
 await run('HSI07-B06-edit-conflict-explicit-compare',async({page,s,open})=>{await open('?hocKyId='+semester.id+'&dotXetId=701');await page.getByRole('navigation',{name:'Các phần của đợt xét',exact:true}).getByRole('link',{name:'Tổng quan',exact:true}).click();await page.getByRole('button',{name:'Xem phạm vi và cấu hình',exact:true}).click();await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption('true');s.putMode='conflict';await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await expect(page.getByText(/Đợt đã thay đổi\. Lựa chọn của bạn được giữ/)).toBeVisible();assert.equal(s.calls.filter(c=>c.method==='PUT').length,1);await page.getByRole('button',{name:'Tải bản mới để đối chiếu',exact:true}).click();await expect(page.getByRole('button',{name:'Giữ lựa chọn và dùng bản mới',exact:true})).toBeVisible();await page.getByRole('button',{name:'Giữ lựa chọn và dùng bản mới',exact:true}).click();await expect(page.getByLabel('Điều kiện tốt nghiệp',{exact:true})).toHaveValue('true');s.putMode='ok';await page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await expect(page.getByRole('region',{name:'Cấu hình đã lưu'})).toContainText('Áp dụng');assert.equal(s.calls.filter(c=>c.method==='PUT').at(-1).tag,'"grouped-v2"');});
 await run('HSI07-B07-old-url-alias-history',async({page,open})=>{await open('?hocKyNguonId='+semester.id+'&dotXetId=701');await expect(page).toHaveURL(/hocKyId=9007199254740993&dotXetId=701/);await expect(page.getByRole('button',{name:'Đến quỹ nhóm',exact:true})).toBeVisible();await page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await page.goBack();await expect(page.getByRole('button',{name:'Đến quỹ nhóm',exact:true})).toBeVisible();});
 await run('HSI07-B08-desktop-keyboard-error-visible',async({page,s,open})=>{await page.setViewportSize({width:1280,height:900});await open();const picker=page.getByRole('combobox',{name:'Tìm học kỳ',exact:true});await picker.focus();await expect(page.getByRole('option')).toBeVisible();await picker.press('ArrowDown');await picker.press('Enter');await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();s.catalogError=true;await page.getByRole('button',{name:'Làm mới danh mục nhóm',exact:true}).click();await expect(page.getByRole('alert')).toBeVisible();const box=await page.getByRole('alert').boundingBox();assert(box.y>=0&&box.y<900);s.catalogError=false;await page.getByRole('button',{name:'Làm mới danh mục nhóm',exact:true}).click();await expect(page.getByLabel('Khóa',{exact:true})).toBeEnabled();assert(await page.evaluate(()=>document.documentElement.scrollWidth<=window.innerWidth));});
 await run('HSI07-B09-student-direct-url-denied',async({page,s,open})=>{s.student=true;await page.goto(origin+path+'?hocKyId='+semester.id+'&dotXetId=701');await expect(page.getByText(/không có quyền|không được phép/i).first()).toBeVisible();await expect(page.getByRole('button',{name:'Kiểm tra dữ liệu sinh viên',exact:true})).toHaveCount(0);assert(!s.calls.some(c=>c.path.includes('/kiem-tra-du-lieu')));});
 await run('HSI07-B10-canonical-scope4-explicit-reselect',async({page,s,open})=>{s.legacy={id:'701',inputModel:'LEGACY',legacyFoundation:{...round,inputModel:'FOUNDATION',scope:{...scope,formatVersion:4,groups:[{programName:'CTĐT lịch sử'}]}}};await open('?dotXetId=701');await expect(page.getByText('CTĐT lịch sử',{exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Kiểm tra dữ liệu sinh viên',exact:true})).toHaveCount(0);await page.getByRole('button',{name:'Chọn lại nhóm và cấu hình',exact:true}).click();await expect(page.getByText('Đã chọn 0 nhóm.',{exact:true})).toBeVisible();await expect(page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true})).toBeDisabled();assert.equal(s.calls.filter(c=>c.method!=='GET').length,0);});
 await run('HSI07-B12-desktop-back-visible-on-long-round-form',async({page,s,open})=>{await open();await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await page.getByRole('form',{name:'Tạo đợt xét KKHT',exact:true}).getByRole('button',{name:'Tạo đợt xét',exact:true}).scrollIntoViewIfNeeded();const back=page.getByRole('region',{name:'Tạo đợt xét',exact:true}).getByRole('button',{name:'Quay lại danh sách',exact:true}),box=await back.boundingBox();assert(box.y>=0&&box.y+box.height<=900);await back.click();await expect(page.getByRole('region',{name:'Danh sách đợt xét',exact:true})).toBeVisible();assert.equal(s.calls.filter(c=>c.method!=='GET').length,0);});
 console.log(`HSI07 browser ${passed} PASS, HTTP STUB; no DB/G8 claim`);
}finally{await browser.close();}
