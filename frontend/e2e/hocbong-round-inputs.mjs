// T03.3h/i browser acceptance. HTTP STUB only; no SQL/DEV writes or credentials.
// Exported runner keeps the current browser context available for diagnosis and in-memory visual review.
import {createRequire} from 'node:module';
const {chromium,expect}=createRequire(import.meta.url)('@playwright/test');
import assert from 'node:assert/strict';
import {readFile} from 'node:fs/promises';
import {pathToFileURL} from 'node:url';
// Normalize Playwright values across the persistent REPL VM boundary.
const same=(a,b)=>assert.deepEqual(JSON.parse(JSON.stringify(a)),JSON.parse(JSON.stringify(b)));
const runtime=globalThis.process??{env:{},argv:[]};
const origin=runtime.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5174',api='/api/ctsv/hoc-bong',path='/hoc-bong/kkht/dot-xet?hocKyNguonId=21';
const revision='A'.repeat(43),secondRevision='B'.repeat(42)+'A';
const ruleFixture=JSON.parse(await readFile(new URL('../tests/fixtures/hocbong-rule-v2.json',import.meta.url),'utf8'));
const rules=[{...ruleFixture,id:'301',version:15,decisionNumber:'1414/QĐ-ĐHBK',status:'used',usedAt:'2026-11-30T00:00:00Z',editable:false,lockReason:'USED'},{...ruleFixture,id:'302',version:16,decisionNumber:'SYN Quyết định kế thừa',parentVersionId:'301',conditions:ruleFixture.conditions.filter(c=>!['GRADUATION_ELIGIBLE','PROGRAM_TYPE'].includes(c.type))}].reverse();
const term={sourceSemesterId:'21',code:'2510',name:'Học kỳ 1',academicYear:'2025-2026',semesterOrder:1,startDate:'2025-09-01',endDate:null,scholarshipSemesterId:'501',selectable:true,unavailableReason:null};
const programmes=Array.from({length:24},(_,i)=>({nationalMajorId:i<22?'101':'102',nationalMajorCode:i<22?'7480201':'7520207',nationalMajorName:i<22?'Công nghệ thông tin':'Kỹ thuật điện tử',programId:String(201+i),programCode:'CT'+String(i+1).padStart(2,'0'),programName:'Chương trình '+String(i+1).padStart(2,'0'),programType:i%2?'KS':'CN',startSemesterId:'99',startSemesterCode:i%2?'2420':'2510'}));
const initial={id:'1001',sourceSemesterId:'21',number:1,name:'2025/2026 - Học kỳ 1 - Đợt 1',status:'draft',createdBy:'301',semester:{id:'501',academicYear:'2025-2026',semesterOrder:1,startDate:term.startDate,endDate:null,status:'draft'},opensAt:null,closedAt:null,tuitionSnapshotAt:null,ruleVersionId:'301',applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC',inputRevision:1};
const saved=(groups=programmes,mode='all',n=1)=>({formatVersion:3,id:String(600+n),revision:n,mode,catalogRevision:revision,membershipRevision:revision,groups:groups.map(g=>({...g,studentCount:3})),createdAt:'2026-11-30T00:00:00Z',createdBy:'301'});
async function fixture(browser){
 const context=await browser.newContext({viewport:{width:1280,height:900}}),page=await context.newPage();page.setDefaultTimeout(7000);
 const state={student:false,row:null,scope:null,etag:'"v1"',posts:[],puts:[],key:null,history:[],reject:null,revision,programmes:[...programmes],catalogStatus:200,ruleStatus:200,lost:false,lookupMissing:false,searches:[],errors:[]};
 page.on('pageerror',e=>state.errors.push(e.message));
 await page.route(u=>u.pathname.startsWith('/api/'),async route=>{
  const request=route.request(),u=new URL(request.url()),p=u.pathname,method=request.method();
  const send=(json,status=200,headers={})=>route.fulfill({status,json,headers});
  if(p==='/api/xac-thuc/lam-moi-token'||p==='/api/xac-thuc/dang-nhap')return send({accessToken:'synthetic-hi',expiresIn:900});
  if(p==='/api/xac-thuc/toi')return send({accountId:'synthetic',username:'SYN-HB-HI',functions:[]});
  if(p==='/api/ctsv/nen-tang/toi/quyen-giao-dien')return send({student:state.student,mghpSpecialist:false,ctsvRoleAdmin:false});
  if(p===api+'/toi/nhom-chuc-nang')return send({student:state.student,specialist:!state.student});
  if(state.student)return send({code:'FORBIDDEN'},403);
  if(p===api+'/hoc-ky-nguon/mac-dinh')return send({semester:term,reason:null});
  if(p===api+'/hoc-ky-nguon/21')return send(term);
  if(p===api+'/hoc-ky-nguon'){state.searches.push(u.searchParams.get('q'));return send({items:[term],page:0,size:20,totalElements:1});}
  if(p===api+'/kkht/pham-vi-nguon'){
   if(state.catalogStatus!==200)return send({code:'SCOPE_SOURCE_UNAVAILABLE'},state.catalogStatus);
   const page=Number(u.searchParams.get('page')),size=Number(u.searchParams.get('size'));
   assert(!u.searchParams.has('cohortId')&&!u.searchParams.has('majorId'));
   return send({formatVersion:3,catalogRevision:state.revision,items:state.programmes.slice(page*size,(page+1)*size),page,size,totalElements:state.programmes.length});
  }
  if(p===api+'/kkht/phien-quy-tac'){
   if(state.ruleStatus!==200)return send({code:'DEPENDENCY_UNAVAILABLE'},state.ruleStatus);
   assert.equal(u.searchParams.get('formatVersion'),'2');const page=Number(u.searchParams.get('page')),size=Number(u.searchParams.get('size'));
   return send({items:rules.slice(page*size,(page+1)*size),page,size,totalElements:rules.length});
  }
  if(p.startsWith(api+'/kkht/phien-quy-tac/'))return send(rules.find(r=>p.endsWith('/'+r.id)));
  if(p.startsWith(api+'/kkht/lenh-tao-dot/'))return state.row&&p.endsWith('/'+state.key)&&!state.lookupMissing?send({requestId:state.key,roundId:state.row.id}):send({code:'NOT_FOUND'},404);
  if(p===api+'/kkht/dot-xet'&&method==='GET')return send({items:state.row?[{...state.row,semesterId:'501',academicYear:term.academicYear,semesterOrder:1}]:[],page:0,size:20,totalElements:state.row?1:0});
  const apply=body=>{
   const chosen=body.scope.mode==='all'?state.programmes:state.programmes.filter(g=>body.scope.groups.some(v=>v.nationalMajorId===g.nationalMajorId&&v.programId===g.programId));
   assert(chosen.length);same(Object.keys(body).filter(k=>k!=='sourceSemesterId').sort(),['applyGraduationEligibility','catalogRevision','programTypeFilter','ruleVersionId','scope']);
   if(body.scope.mode==='groups')for(const g of body.scope.groups)same(Object.keys(g).sort(),['nationalMajorId','programId']);
   const sameScope=state.scope?.formatVersion===3&&state.scope.mode===body.scope.mode&&state.scope.catalogRevision===body.catalogRevision&&JSON.stringify(state.scope.groups.map(g=>g.programId))===JSON.stringify(chosen.map(g=>g.programId));
   const sameConfig=state.row&&['ruleVersionId','applyGraduationEligibility','programTypeFilter'].every(k=>state.row[k]===body[k]);
   if(!sameScope){if(state.scope)state.history.push(structuredClone(state.scope));state.scope=saved(chosen,body.scope.mode,(state.scope?.revision??0)+1);state.scope.catalogRevision=body.catalogRevision;}
   if(!state.row)state.row={...initial,inputRevision:0};
   if(!sameScope||!sameConfig){state.row={...state.row,ruleVersionId:body.ruleVersionId,applyGraduationEligibility:body.applyGraduationEligibility,programTypeFilter:body.programTypeFilter,inputRevision:state.row.inputRevision+1};state.etag='"v'+(state.row.inputRevision+1)+'"';}
  };
  if(p===api+'/kkht/dot-xet'&&method==='POST'){
   const body=request.postDataJSON(),key=request.headers()['idempotency-key'];state.posts.push({body,key});
   if(state.row&&state.key===key)return send(state.row,200,{ETag:state.etag,'Idempotency-Replayed':'true'});
   if(state.reject)return send({code:state.reject},409);state.key=key;apply(body);
   if(state.lost)return route.abort('failed');return send(state.row,201,{ETag:state.etag,'Idempotency-Replayed':'false',Location:api+'/kkht/dot-xet/1001'});
  }
  if(p===api+'/kkht/dot-xet/1001/pham-vi')return send({roundId:'1001',roundEtag:state.etag,scope:state.scope});
  if(p===api+'/kkht/dot-xet/1001'&&method==='PUT'){
   const body=request.postDataJSON(),tag=request.headers()['if-match'];state.puts.push({body,tag});
   if(state.reject)return send({code:state.reject},state.reject==='VERSION_CONFLICT'?412:409);
   if(tag!==state.etag)return send({code:'VERSION_CONFLICT'},412);apply(body);return send(state.row,200,{ETag:state.etag});
  }
  if(p===api+'/kkht/dot-xet/1001')return send(state.row,200,{ETag:state.etag});
  if(p==='/api/xac-thuc/dang-xuat')return route.fulfill({status:204});
  return send({code:'NOT_FOUND'},404);
 });
 const open=async()=>{await page.goto(origin+path);await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(page.getByRole('status').filter({hasText:'Đang tải phiên quy tắc…'})).toHaveCount(0);};
 const configure=async({graduation='false',type='KHONG_LOC',rule='301'}={})=>{
  await page.getByLabel('Quyết định',{exact:true}).selectOption(rule==='301'?'1414/QĐ-ĐHBK':'SYN Quyết định kế thừa');await page.getByLabel('Phiên quy tắc',{exact:true}).selectOption(rule);
  await page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption(graduation);await page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption(type);
 };
 const seed=()=>{state.row=structuredClone(initial);state.scope=saved();};
 const edit=async()=>{await page.goto(origin+path+'&dotXetId=1001');await page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();};
 const created=async()=>{await expect(page.getByRole('heading',{name:initial.name,exact:true})).toBeVisible();await expect(page.getByRole('region',{name:'Cấu hình đã lưu',exact:true})).toBeVisible();};
 return{context,page,state,open,configure,seed,edit,created};
}
export const cases={
 'select-create-readback':async t=>{
  const {page,state}=t;await t.open();await page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).check();
  await expect(page.getByRole('checkbox')).toHaveCount(0);await expect(page.getByLabel('Quyết định',{exact:true})).toHaveValue('');await expect(page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toBeDisabled();
  await page.getByLabel('Ngành',{exact:true}).selectOption('101');await page.getByRole('checkbox',{name:'Chương trình 01 · Công nghệ thông tin',exact:true}).check();
  await page.getByRole('button',{name:'Trang CTĐT sau',exact:true}).click();await page.getByRole('checkbox',{name:'Chương trình 21 · Công nghệ thông tin',exact:true}).check();
  await page.getByLabel('Ngành',{exact:true}).selectOption('102');await page.getByLabel('Tìm CTĐT',{exact:true}).fill('23');await page.getByRole('checkbox',{name:'Chương trình 23 · Kỹ thuật điện tử',exact:true}).check();
  await page.getByLabel('Tìm CTĐT',{exact:true}).fill('');await page.getByLabel('Ngành',{exact:true}).selectOption('101');await expect(page.getByRole('checkbox',{name:'Chương trình 01 · Công nghệ thông tin',exact:true})).toBeChecked();
  await t.configure();await expect(page.getByRole('table',{name:'Ngưỡng phân loại học bổng'})).toContainText('1,5');await page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await t.created();
  assert.equal(state.posts.length,1);same(state.posts[0].body.scope.groups.map(g=>g.programId),['201','221','223']);assert.equal(state.row.inputRevision,1);
  await expect(page.getByRole('region',{name:'Phạm vi đã lưu'})).toContainText('3 sinh viên nguồn');await expect(page.getByText('Quyết định 1414/QĐ-ĐHBK · Phiên 15',{exact:true})).toBeVisible();
  await page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await expect(page.getByRole('row').filter({hasText:initial.name})).toContainText('Nháp');
 },
 'six-choices-config-only':async t=>{
  t.seed();await t.edit();const scopeId=t.state.scope.id;let expected=1;
  for(const graduation of ['false','true'])for(const type of ['CN','KS','KHONG_LOC']){
   await t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption(graduation);await t.page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption(type);
   await t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await t.created();expected++;
   assert.equal(t.state.row.inputRevision,expected);assert.equal(t.state.scope.id,scopeId);assert.equal(t.state.row.applyGraduationEligibility,graduation==='true');assert.equal(t.state.row.programTypeFilter,type);
   const summary=t.page.getByRole('region',{name:'Cấu hình đã lưu'});await expect(summary).toContainText(graduation==='true'?'Áp dụng':'Không áp dụng');await expect(summary).toContainText(type==='KHONG_LOC'?'Không lọc':type==='CN'?'Cử nhân (CN)':'Kỹ sư (KS)');
   await t.page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true}).click();
  }
  assert.equal(t.state.puts.length,6);
 },
 'no-op':async t=>{t.seed();await t.edit();const tag=t.state.etag;await t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await t.created();assert.equal(t.state.etag,tag);assert.equal(t.state.row.inputRevision,1);assert.equal(t.state.history.length,0);},
 'draft-back-and-live-search':async t=>{
  await t.open();await t.page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).check();await t.page.getByLabel('Ngành',{exact:true}).selectOption('101');await t.page.getByRole('checkbox',{name:'Chương trình 01 · Công nghệ thông tin',exact:true}).check();await t.configure({graduation:'true',type:'KS'});
  await t.page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await t.page.getByRole('combobox',{name:'Tìm học kỳ',exact:true}).fill('2510');await expect.poll(()=>t.state.searches.includes('2510')).toBe(true);assert.equal(new URL(t.page.url()).searchParams.get('hocKyNguonId'),'21');
  await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true})).toHaveValue('true');await expect(t.page.getByLabel('Lọc loại CTĐT',{exact:true})).toHaveValue('KS');await expect(t.page.getByText('Đã chọn 1 CTĐT',{exact:true})).toBeVisible();assert.equal(t.state.posts.length,0);
 },
 'nullable-labels-remain-selectable':async t=>{
  t.state.programmes=t.state.programmes.map((p,i)=>({...p,nationalMajorName:null,nationalMajorCode:null,...(i===0?{programCode:null,programName:null}:{})}));await t.open();await t.page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).check();await t.page.getByLabel('Ngành',{exact:true}).selectOption('101');const option=t.page.getByRole('checkbox',{name:'CTĐT chưa có tên · tham chiếu 201 · Ngành chưa có tên · tham chiếu 101',exact:true});await option.check();await t.configure();await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await t.created();assert.equal(t.state.scope.groups[0].programId,'201');
 },
 'stale-source-preserves-input':async t=>{
  await t.open();await t.page.getByLabel('Toàn bộ CTĐT khả dụng trong học kỳ',{exact:true}).check();await t.configure({graduation:'true',type:'KS'});t.state.reject='SCOPE_SOURCE_CHANGED';
  await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();const alert=t.page.getByRole('alert');await expect(alert).toContainText('Lựa chọn vẫn được giữ');assert((await alert.boundingBox()).y<900);
  await expect(t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true})).toHaveValue('true');await expect(t.page.getByLabel('Lọc loại CTĐT',{exact:true})).toHaveValue('KS');
  t.state.reject=null;t.state.revision=secondRevision;await t.page.getByRole('button',{name:'Tải lại danh mục CTĐT',exact:true}).click();await expect(t.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toBeEnabled();await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await t.created();assert.equal(t.state.posts.length,2);assert.equal(t.state.posts[1].body.catalogRevision,secondRevision);
 },
 'conflict-preserves-scope-and-config':async t=>{
  t.seed();await t.edit();await t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption('true');t.state.reject='VERSION_CONFLICT';await t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();
  t.state.row.programTypeFilter='CN';t.state.etag='"external"';await t.page.getByRole('button',{name:'Tải bản mới để đối chiếu',exact:true}).click();await expect(t.page.getByRole('region',{name:'Cấu hình đã lưu'})).toContainText('Cử nhân (CN)');
  await t.page.getByRole('button',{name:'Giữ lựa chọn và dùng bản mới',exact:true}).click();await expect(t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true})).toHaveValue('true');await expect(t.page.getByLabel('Lọc loại CTĐT',{exact:true})).toHaveValue('KHONG_LOC');
  t.state.reject=null;await t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await t.created();assert.equal(t.state.puts.at(-1).tag,'"external"');assert.equal(t.state.row.applyGraduationEligibility,true);assert.equal(t.state.row.programTypeFilter,'KHONG_LOC');
 },
 'lost-create-recovery':async t=>{
  await t.open();await t.page.getByLabel('Toàn bộ CTĐT khả dụng trong học kỳ',{exact:true}).check();await t.configure();t.state.lost=true;
  await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(t.page.getByRole('button',{name:'Kiểm tra kết quả tạo đợt'})).toBeVisible();assert.equal(t.state.posts.length,1);
  await t.page.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await expect(t.page.getByRole('button',{name:'Kiểm tra kết quả tạo đợt'})).toBeVisible();
  await t.page.getByRole('button',{name:'Kiểm tra kết quả tạo đợt'}).click();await t.created();assert.equal(t.state.posts.length,1);
 },
 'legacy-explicit-reselection':async t=>{
  for(const format of [0,1,2]){
   t.seed();t.state.row={...initial,ruleVersionId:null,applyGraduationEligibility:null,programTypeFilter:null,inputRevision:0};
   t.state.scope=format===0?null:{...saved(),formatVersion:format,groups:[format===1?{cohortId:'501',cohortCode:'Khóa lịch sử',majorId:'501',majorCode:'OLD',majorName:'Ngành nội bộ lịch sử',studentCount:7}:{cohortId:'501',cohortCode:'Khóa lịch sử',nationalMajorId:'101',nationalMajorCode:'N',nationalMajorName:'Ngành quốc gia lịch sử',programId:'201',programCode:'P',programName:'CTĐT lịch sử',programType:null,studentCount:8}]};
   const before=structuredClone(t.state.scope);await t.edit();await expect(t.page.getByRole('group',{name:'Phạm vi xét học bổng',exact:true})).toHaveCount(0);await t.page.getByRole('button',{name:'Chọn lại phạm vi và cấu hình',exact:true}).click();
   await expect(t.page.getByLabel('Quyết định',{exact:true})).toHaveValue('');await expect(t.page.getByLabel('Toàn bộ CTĐT khả dụng trong học kỳ',{exact:true})).not.toBeChecked();
   await t.page.getByLabel('Toàn bộ CTĐT khả dụng trong học kỳ',{exact:true}).check();await t.configure();await t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await t.created();assert.equal(t.state.scope.formatVersion,3);assert.equal(t.state.row.inputRevision,1);if(before)same(t.state.history.at(-1),before);
  }
 },
 'removed-policy-options':async t=>{
  t.seed();await t.edit();await t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption('true');await t.page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption('KS');
  await t.page.getByLabel('Quyết định',{exact:true}).selectOption('SYN Quyết định kế thừa');await t.page.getByLabel('Phiên quy tắc',{exact:true}).selectOption('302');
  await expect(t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true})).toBeDisabled();await expect(t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).locator('option[value=true]')).toHaveJSProperty('disabled',true);await expect(t.page.getByLabel('Lọc loại CTĐT',{exact:true}).locator('option[value=KS]')).toHaveJSProperty('disabled',true);
  await t.page.getByLabel('Điều kiện tốt nghiệp',{exact:true}).selectOption('false');await t.page.getByLabel('Lọc loại CTĐT',{exact:true}).selectOption('KHONG_LOC');await t.page.getByRole('button',{name:'Lưu phạm vi và cấu hình',exact:true}).click();await t.created();assert.equal(t.state.row.ruleVersionId,'302');
 },
 'source-and-rule-failures':async t=>{
  t.state.catalogStatus=503;t.state.ruleStatus=503;await t.open();await expect(t.page.getByRole('alert')).toHaveCount(2);await expect(t.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toBeDisabled();assert.equal(t.state.posts.length,0);
  t.state.catalogStatus=200;t.state.ruleStatus=200;await t.page.getByRole('button',{name:'Tải lại danh mục CTĐT',exact:true}).click();await t.page.getByRole('button',{name:'Tải lại phiên quy tắc',exact:true}).click();await t.page.getByLabel('Toàn bộ CTĐT khả dụng trong học kỳ',{exact:true}).check();await t.configure();await expect(t.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toBeEnabled();
 },
 'student-direct-url':async t=>{t.state.student=true;await t.page.goto(origin+path+'&dotXetId=1001');await expect(t.page.getByText('Bạn không có quyền truy cập trang này.',{exact:true})).toBeVisible();await expect(t.page.getByRole('button',{name:'Tạo đợt xét',exact:true})).toHaveCount(0);await expect(t.page.getByRole('button',{name:'Sửa phạm vi và cấu hình',exact:true})).toHaveCount(0);assert.equal(t.state.posts.length+t.state.puts.length,0);},
 'mobile-keyboard':async t=>{
  await t.page.setViewportSize({width:360,height:800});await t.open();await t.page.getByLabel('Chọn theo Ngành và CTĐT',{exact:true}).focus();await t.page.keyboard.press('Space');await t.page.getByLabel('Ngành',{exact:true}).selectOption('101');
  const checkbox=t.page.getByRole('checkbox',{name:'Chương trình 01 · Công nghệ thông tin',exact:true});await checkbox.focus();await t.page.keyboard.press('Space');await expect(checkbox).toBeChecked();await t.configure();assert(await t.page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
  await t.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();await t.created();assert(await t.page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
 }
};
export async function createRunner(launch={}){
 const browser=await chromium.launch({channel:'chrome',headless:true,...launch});let current=null;
 return{browser,get current(){return current;},async run(name){if(current)await current.context.close();current=await fixture(browser);await cases[name](current);same(current.state.errors,[]);console.log(name+' PASS (HTTP STUB)');return current;},async close(){await browser.close();}};
}
if(runtime.argv[1]&&import.meta.url===pathToFileURL(runtime.argv[1]).href){
 const runner=await createRunner(runtime.env.CTSV_CHROME_PATH?{executablePath:runtime.env.CTSV_CHROME_PATH}:{});try{for(const name of Object.keys(cases)){if(runtime.env.CTSV_HB_CASE&&!name.includes(runtime.env.CTSV_HB_CASE))continue;await runner.run(name);}}catch(e){console.error(e.message);console.error(await runner.current.page.locator('body').innerText());runtime.exitCode=1;}finally{await runner.close();}
}
