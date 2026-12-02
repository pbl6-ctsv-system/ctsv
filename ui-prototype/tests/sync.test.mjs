import test from 'node:test';
import assert from 'node:assert/strict';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
import { createIdempotencyKey } from '../src/shared/api/ApiClient.ts';
const base='/api/ctsv/nen-tang/quan-tri/dong-bo';
const request=(client,path,method='GET',body,headers)=>client.request({method,path:base+path,body,headers,contextPath:'/quan-tri/dong-bo'});
const post=(client,body,key=createIdempotencyKey())=>request(client,'/goi','POST',body,{'Idempotency-Key':key});
test('Catalogue Đồng bộ có đủ26 tài nguyên chia đúng10+5+11, plan15/26 theo DAG FK',async()=>{
 const c=new MockApiClient('100'),snapshot=(await request(c,'/trang-thai')).data;
 assert.equal(snapshot.resources.length,26);
 assert.deepEqual(['DRL_CORE','DRL_PARENT','OTHER'].map(category=>snapshot.resources.filter(r=>r.category===category).length),[10,5,11]);
 assert.deepEqual(snapshot.resources.filter(r=>r.category==='DRL_CORE').map(r=>r.resourceCode).sort(),['academic-results','class-advisors','classes','cohorts','conduct-class-assignments','plans','programs','staff','students','units']);
 const drl=(await request(c,'/ke-hoach?scope=DRL')).data,all=(await request(c,'/ke-hoach?scope=ALL')).data;
 assert.equal(drl.resources.length,15);assert.equal(all.resources.length,26);
 for(const plan of [drl,all]){
  const order=plan.resources.map(r=>r.resourceCode);assert.equal(new Set(order).size,order.length);
  for(const row of plan.resources)for(const parent of row.dependsOn)assert.ok(order.indexOf(parent)<order.indexOf(row.resourceCode),parent+' before '+row.resourceCode);
 }
 const order=drl.resources.map(r=>r.resourceCode);
 assert.ok(order.indexOf('national-majors')<order.indexOf('internal-majors'));
 assert.ok(order.indexOf('internal-majors')<order.indexOf('programs'));
 assert.ok(order.indexOf('staff')<order.indexOf('class-advisors'));
 assert.ok(order.indexOf('students')<order.indexOf('conduct-class-assignments'));
});
import { MockAuthzBackend } from '../src/mock/authz/MockAuthzBackend.ts';
import { MockSyncBackend } from '../src/mock/sync/MockSyncBackend.ts';
const error=(status,code)=>e=>e.problem?.status===status&&e.problem?.errorCode===code;
const setup=t=>{t.mock.timers.enable({apis:['setTimeout','Date'],now:Date.parse('2026-12-02T03:00:00Z')});const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth);const c=new MockApiClient('100',{},auth,sync);t.after(()=>sync.close());return {c,auth,sync};};
const finish=t=>{for(let i=0;i<100;i++)t.mock.timers.tick(250);};
const overview=async c=>(await request(c,'/trang-thai')).data;
test('Phục hồi gói lỗi: retry đúng phần chưa đạt, auto incremental/full, giữ nguyên gói cũ, mở Đường đọc 1 đủ15/15',async t=>{
 const {c}=setup(t),before=await overview(c),old=before.groups[0];assert.equal(before.readiness.completed,13);assert.equal(before.readiness.ready,false);
 const plan=(await request(c,'/ke-hoach?scope=DRL&retryOfGroupId='+old.groupId)).data;
 assert.deepEqual(plan.resources.map(r=>r.resourceCode),['staff','class-advisors']);assert.deepEqual(plan.resources.map(r=>r.mode),['incremental','full']);
 const next=(await post(c,{scope:'DRL',mode:'auto',retryOfGroupId:old.groupId,planToken:plan.planToken})).data;
 assert.equal((await overview(c)).readiness.ready,false);finish(t);
 const after=await overview(c);assert.equal(after.readiness.completed,15);assert.equal(after.readiness.ready,true);
 assert.equal(after.groups.find(g=>g.groupId===next.groupId).status,'SUCCESS');assert.deepEqual(after.groups.find(g=>g.groupId===old.groupId).items,old.items);
});
test('Khóa trọn phạm vi + Idempotency-Key: nhận lại cùng group, chặn key khác payload, trùng phạm vi và chạy lẻ thiếu cha',async t=>{
 const {c}=setup(t);await assert.rejects(post(c,{scope:'SINGLE',resourceCode:'class-advisors',mode:'auto'}),error(409,'SYNC_PARENT_NOT_READY'));
 const key=createIdempotencyKey(),body={scope:'DRL',mode:'auto'};const first=await post(c,body,key),again=await post(c,body,key);assert.equal(first.data.groupId,again.data.groupId);
 await assert.rejects(post(c,{...body,scope:'ALL'},key),error(409,'IDEMPOTENCY_KEY_REUSED'));
 await assert.rejects(post(c,{scope:'ALL',mode:'auto'}),error(409,'SYNC_SCOPE_BUSY'));
 t.mock.timers.tick(500);await assert.rejects(post(c,{scope:'SINGLE',resourceCode:'units',mode:'auto'}),error(409,'SYNC_SCOPE_BUSY'));
 const independent=await post(c,{scope:'SINGLE',resourceCode:'rooms',mode:'auto'});assert.equal(independent.status,202);
 await assert.rejects(request(c,'/goi','POST',body,{}),error(400,'VALIDATION_ERROR'));finish(t);
});
test('SOURCE_EPOCH_CHANGED trước lượt: giữ checkpoint cũ nhưng chặn đọc, không tạo export giả, bỏ qua con DAG và chạy tiếp nhánh độc lập',async t=>{
 const {c}=setup(t);await request(c,'/mo-phong','POST',{scenario:'EPOCH_CHANGED'});const g=(await post(c,{scope:'DRL',mode:'auto'})).data;finish(t);
 const after=await overview(c),programs=after.resources.find(r=>r.resourceCode==='programs');assert.ok(programs.lastSuccessAt);assert.equal(programs.ready,false);assert.equal(programs.issue.code,'SOURCE_EPOCH_CHANGED');
 const group=after.groups.find(x=>x.groupId===g.groupId);assert.equal(group.items.find(r=>r.resourceCode==='programs').runId,null);
 for(const code of ['classes','students','academic-results','conduct-class-assignments','class-advisors'])assert.equal(group.items.find(r=>r.resourceCode===code).status,'SKIPPED');
 assert.equal(group.items.find(r=>r.resourceCode==='staff').status,'SUCCESS');
 const history=(await request(c,'/lich-su?groupId='+g.groupId+'&size=100')).data.items;
 assert.equal(history.find(r=>r.resourceCode==='programs').kind,'PRE_RUN');assert.equal(history.some(r=>r.resourceCode==='programs'&&r.kind==='EXPORT_RUN'),false);
 assert.equal(after.readiness.ready,false);await request(c,'/mo-phong','POST',{scenario:'RECOVERY'});
 const plan=(await request(c,'/ke-hoach?scope=DRL&retryOfGroupId='+g.groupId)).data;assert.deepEqual(plan.resources.map(r=>r.resourceCode),['programs','classes','students','academic-results','conduct-class-assignments','class-advisors']);
 await post(c,{scope:'DRL',mode:'auto',retryOfGroupId:g.groupId});finish(t);assert.equal((await overview(c)).readiness.ready,true);
});
test('Worker gián đoạn: đóng ownership trước khi trả khóa, lưu INTERRUPTED và cho phép retry thủ công',async t=>{
 const {c}=setup(t);await request(c,'/mo-phong','POST',{scenario:'INTERRUPTED'});const g=(await post(c,{scope:'DRL',mode:'auto'})).data;finish(t);
 const after=await overview(c),group=after.groups.find(x=>x.groupId===g.groupId);assert.equal(group.status,'INTERRUPTED');assert.equal(after.readiness.ready,false);
 const h=(await request(c,'/lich-su?status=INTERRUPTED&groupId='+g.groupId)).data;assert.ok(h.items.some(x=>x.resourceCode==='students'&&x.runId));assert.ok(group.allowedActions.includes('retry'));
 await request(c,'/mo-phong','POST',{scenario:'RECOVERY'});await post(c,{scope:'DRL',mode:'auto',retryOfGroupId:g.groupId});finish(t);assert.equal((await overview(c)).readiness.ready,true);
});
test('DENY dev.admin2 và Kill-switch dùng state Task2: mọi GET/POST trả403 RELOAD_CAPABILITIES không tạo gói',async t=>{
 const {c,auth,sync}=setup(t),denied=new MockApiClient('109',{},auth,sync);
 for(const [path,method,body] of [['/trang-thai','GET'],['/ke-hoach?scope=ALL','GET'],['/goi','POST',{scope:'ALL',mode:'auto'}],['/lich-su','GET'],['/mo-phong','POST',{scenario:'RECOVERY'}]])await assert.rejects(request(denied,path,method,body,{'Idempotency-Key':createIdempotencyKey()}),e=>e.problem.status===403&&e.problem.authzAction==='RELOAD_CAPABILITIES');
 const p='/api/ctsv/nen-tang/quan-tri/phan-quyen/quyen';const permission=(await c.request({method:'GET',path:p})).data.find(x=>x.permissionCode==='ctsv.sync.manage');
 await c.request({method:'PATCH',path:p+'/ctsv.sync.manage/trang-thai',body:{active:false,reason:'Tạm khóa để kiểm thử liên thông'},headers:{'If-Match':permission.etag}});
 await assert.rejects(request(c,'/trang-thai'),e=>e.problem.errorCode==='FEATURE_DISABLED_BY_KILLSWITCH'&&e.problem.authzAction==='RELOAD_CAPABILITIES');
});
test('Lưu trạng thái vận hành, khởi động lại xác nhận worker đã dừng: không tự replay và không lưu quyền/token',async t=>{
 const {c,auth,sync}=setup(t);let stored='';const persistence={load:()=>stored,save:value=>{stored=value;}};
 const first=new MockSyncBackend(auth,persistence),client=new MockApiClient('100',{},auth,first);t.after(()=>first.close());
 const g=(await post(client,{scope:'ALL',mode:'auto'})).data;t.mock.timers.tick(250);first.close();
 const second=new MockSyncBackend(auth,persistence),next=new MockApiClient('100',{},auth,second);t.after(()=>second.close());const after=await overview(next);
 assert.equal(after.groups.find(x=>x.groupId===g.groupId).status,'INTERRUPTED');assert.ok(!/accessToken|platformPermissions|managementPermissions|password/.test(stored));finish(t);
 assert.equal((await overview(next)).groups.find(x=>x.groupId===g.groupId).status,'INTERRUPTED');assert.equal((await overview(c)).groups.length,1);
});
test('Cha bắc cầu đang chạy chặn đọc/chạy con, và cha không được đổi trong khi con đang chạy',async t=>{
 const {c}=setup(t);await post(c,{scope:'SINGLE',resourceCode:'national-majors',mode:'auto'});
 let students=(await overview(c)).resources.find(r=>r.resourceCode==='students');assert.equal(students.ready,false);assert.ok(!students.allowedActions.includes('run'));
 await assert.rejects(post(c,{scope:'SINGLE',resourceCode:'students',mode:'auto'}),error(409,'SYNC_PARENT_NOT_READY'));finish(t);
 await post(c,{scope:'SINGLE',resourceCode:'students',mode:'auto'});await assert.rejects(post(c,{scope:'SINGLE',resourceCode:'national-majors',mode:'auto'}),error(409,'SYNC_SCOPE_BUSY'));finish(t);
});
test('Chế độ lượt full mới nhất hiện cả khi gián đoạn chưa có checkpoint; SINGLE retry không cần resourceCode lần nữa',async t=>{
 const {c}=setup(t);await request(c,'/mo-phong','POST',{scenario:'EPOCH_CHANGED'});const failed=(await post(c,{scope:'SINGLE',resourceCode:'programs',mode:'auto'})).data;finish(t);
 await request(c,'/mo-phong','POST',{scenario:'RECOVERY'});const plan=(await request(c,'/ke-hoach?scope=SINGLE&retryOfGroupId='+failed.groupId)).data;assert.ok(plan.allowedActions.includes('run'));
 await post(c,{scope:'SINGLE',mode:'auto',retryOfGroupId:failed.groupId});finish(t);
 const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),client=new MockApiClient('100',{},auth,sync);await post(client,{scope:'SINGLE',resourceCode:'rooms',mode:'auto'});t.mock.timers.tick(250);sync.close();
 const room=(await overview(client)).resources.find(r=>r.resourceCode==='rooms');assert.equal(room.status,'INTERRUPTED');assert.equal(room.mode,'full');assert.equal(room.lastSuccessAt,null);
});
test('Gói Toàn bộ chạy đủ26 tài nguyên và lịch sử lọc kết hợp đúng, chặn xác nhận plan cũ',async t=>{
 const {c}=setup(t),plan=(await request(c,'/ke-hoach?scope=ALL')).data;
 assert.deepEqual(plan.resources.map(r=>r.resourceCode).sort(),['units','plans','cohorts','programs','classes','students','academic-results','conduct-class-assignments','staff','class-advisors','ethnicities','nationalities','localities','national-majors','internal-majors','courses','curriculum-items','course-results','recognized-course-results','reference-values','rooms','room-usage','room-locks','room-lock-details','class-merges','student-progress'].sort());
 await request(c,'/mo-phong','POST',{scenario:'INTERRUPTED'});await assert.rejects(post(c,{scope:'ALL',mode:'auto',planToken:plan.planToken}),error(409,'SYNC_PLAN_CHANGED'));
 await request(c,'/mo-phong','POST',{scenario:'RECOVERY'});const g=(await post(c,{scope:'ALL',mode:'auto'})).data;finish(t);
 const after=await overview(c);assert.equal(after.resources.filter(r=>r.ready).length,26);assert.equal(after.groups[0].items.length,26);assert.equal(after.groups[0].startedByUserId,'100');
 const result=(await request(c,'/lich-su?resourceCode=rooms&groupId='+g.groupId+'&status=SUCCESS')).data;assert.equal(result.items.length,1);assert.equal(result.items[0].mode,'full');assert.equal(result.items[0].kind,'EXPORT_RUN');assert.equal(result.items[0].recordCount,122);
});
