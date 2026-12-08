import test from 'node:test';
import assert from 'node:assert/strict';
import {MockApiClient} from '../src/mock/MockApiClient.ts';
import {MockAuthzBackend} from '../src/mock/authz/MockAuthzBackend.ts';
import {MockSyncBackend} from '../src/mock/sync/MockSyncBackend.ts';
const SYNC='/api/ctsv/nen-tang/quan-tri/dong-bo',AUTHZ='/api/ctsv/nen-tang/quan-tri/phan-quyen';
const code=(status,errorCode)=>error=>error.problem?.status===status&&error.problem?.errorCode===errorCode;
const get=(client,path)=>client.request({method:'GET',path});
const activate=(client,body,key=crypto.randomUUID())=>client.request({method:'POST',path:SYNC+'/goi',body,headers:{'Idempotency-Key':key}});
function setup(t){t.mock.timers.enable({apis:['Date','setTimeout'],now:Date.parse('2026-12-02T03:00:00Z')});const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),client=new MockApiClient('100',{},auth,sync);t.after(()=>sync.close());return {auth,sync,client};}
const finish=t=>{for(let i=0;i<100;i++)t.mock.timers.tick(250);};

test('Sync chỉ nhận UUID v4 chữ thường; sai key không tạo gói, nhận đầu/replay trả header false/true',async t=>{
 const {client}=setup(t);const before=(await get(client,SYNC+'/trang-thai')).data.groups.length;
 for(const key of ['abcdefghijklmnop','AAAAAAAA-AAAA-4AAA-8AAA-AAAAAAAAAAAA','aaaaaaaa-aaaa-3aaa-8aaa-aaaaaaaaaaaa','aaaaaaaa-aaaa-4aaa-7aaa-aaaaaaaaaaaa',undefined]){
  await assert.rejects(client.request({method:'POST',path:SYNC+'/goi',body:{scope:'DRL',mode:'auto'},headers:key?{'Idempotency-Key':key}:{}}),code(400,'VALIDATION_ERROR'));
  assert.equal((await get(client,SYNC+'/trang-thai')).data.groups.length,before);
 }
 const key='aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa',first=await activate(client,{scope:'DRL',mode:'auto'},key),replay=await activate(client,{scope:'DRL',mode:'auto'},key);
 assert.equal(first.headers['idempotency-replayed'],'false');assert.equal(replay.headers['idempotency-replayed'],'true');assert.equal(first.data.groupId,replay.data.groupId);
});

test('Admin có grant hữu hạn vẫn đổi DENY sync của mình; giữ nguyên hạn và vẫn chặn tự đặt hạn/protected',async t=>{
 const {client,auth,sync}=setup(t);const admin2=new MockApiClient('109',{},auth,sync),grant=await get(client,AUTHZ+'/cap-quyen/401'),to=new Date(Date.now()+86400000).toISOString();
 await client.request({method:'PATCH',path:AUTHZ+'/cap-quyen/401',headers:{'If-Match':grant.headers.etag},body:{effectiveTo:to,reason:'Phân công quản trị có thời hạn'}});
 let current=await get(admin2,AUTHZ+'/cap-quyen/401');const saved=await admin2.request({method:'PUT',path:AUTHZ+'/cap-quyen/401/ngoai-le-chan',headers:{'If-Match':current.headers.etag},body:{deniedPermissionCodes:[],reason:'Giao thêm vận hành đồng bộ'}});
 assert.equal(saved.data.effectiveTo,to);assert.ok(saved.data.effectiveBreakdown.effectivePermissions.includes('ctsv.sync.manage'));
 current=await admin2.request({method:'PUT',path:AUTHZ+'/cap-quyen/401/ngoai-le-chan',headers:{'If-Match':saved.headers.etag},body:{deniedPermissionCodes:['ctsv.sync.manage'],reason:'Phân tách quyền đồng bộ riêng'}});
 assert.ok(!current.data.effectiveBreakdown.effectivePermissions.includes('ctsv.sync.manage'));
 await assert.rejects(admin2.request({method:'PATCH',path:AUTHZ+'/cap-quyen/401',headers:{'If-Match':current.headers.etag},body:{effectiveTo:new Date(Date.now()+2*86400000).toISOString(),reason:'Không được tự đổi hạn quản trị'}}),code(409,'SELF_LOCKOUT_FORBIDDEN'));
 await assert.rejects(admin2.request({method:'PUT',path:AUTHZ+'/cap-quyen/401/ngoai-le-chan',headers:{'If-Match':current.headers.etag},body:{deniedPermissionCodes:['ctsv.roles.manage'],reason:'Không được chặn quyền bảo vệ'}}),code(409,'PROTECTED_PERMISSION_LOCKED'));
});

test('Nhật ký luôn giới hạn cửa sổ90 ngày kể cả thiếu mốc; vẫn tra được một khoảng lịch sử90 ngày',async t=>{
 const {client}=setup(t),initial=Date.now();t.mock.timers.tick(100*86400000);
 assert.equal((await get(client,AUTHZ+'/nhat-ky')).data.items.length,0,'Mặc định không lấy nhật ký quá90 ngày');
 const now=new Date(Date.now()).toISOString(),old=new Date(initial-3600000).toISOString();
 assert.equal((await get(client,AUTHZ+'/nhat-ky?to='+now)).data.items.length,0);
 await assert.rejects(get(client,AUTHZ+'/nhat-ky?from='+old),code(400,'VALIDATION_ERROR'));
 const past=(await get(client,AUTHZ+'/nhat-ky?to='+new Date(initial+3600000).toISOString())).data;assert.equal(past.items.length,1);assert.equal(past.items[0].id,'1');
 await get(client,AUTHZ+'/nhat-ky?from='+new Date(Date.now()-90*86400000).toISOString()+'&to='+now);
 await assert.rejects(get(client,AUTHZ+'/nhat-ky?from='+new Date(Date.now()-90*86400000-1).toISOString()+'&to='+now),code(400,'VALIDATION_ERROR'));
});

test('Retry giữ đúng phần chưa đạt của gói gốc; lỗi gói khác không làm SUCCESS cũ thành gói cần retry',async t=>{
 const {client}=setup(t);const good=(await activate(client,{scope:'ALL',mode:'auto'})).data;finish(t);const before=(await get(client,SYNC+'/goi/'+good.groupId)).data;assert.equal(before.status,'SUCCESS');
 await client.request({method:'POST',path:SYNC+'/mo-phong',body:{scenario:'EPOCH_CHANGED'}});const failed=(await activate(client,{scope:'SINGLE',resourceCode:'programs',mode:'auto'})).data;finish(t);
 const old=(await get(client,SYNC+'/goi/'+good.groupId)).data;assert.deepEqual(old.allowedActions,[]);assert.deepEqual(old.items,before.items);
 const plan=(await get(client,SYNC+'/ke-hoach?scope=ALL&retryOfGroupId='+good.groupId)).data;assert.deepEqual(plan.resources,[]);assert.deepEqual(plan.allowedActions,[]);
 await assert.rejects(activate(client,{scope:'ALL',mode:'auto',retryOfGroupId:good.groupId}),code(409,'SYNC_NOTHING_TO_RETRY'));
 await client.request({method:'POST',path:SYNC+'/mo-phong',body:{scenario:'RECOVERY'}});const retry=(await activate(client,{scope:'SINGLE',mode:'auto',retryOfGroupId:failed.groupId})).data;assert.equal(retry.retryOfGroupId,failed.groupId);assert.deepEqual(retry.items.map(i=>i.resourceCode),['programs']);finish(t);assert.equal((await get(client,SYNC+'/goi/'+retry.groupId)).data.status,'SUCCESS');
});

test('Collection lịch sử Sync có đủ items/page/allowedActions/meta kể cả danh sách rỗng',async t=>{
 const {client}=setup(t);
 for(const query of ['?size=1','?resourceCode=rooms']){
  const data=(await get(client,SYNC+'/lich-su'+query)).data;assert.deepEqual(Object.keys(data).sort(),['allowedActions','items','meta','page']);assert.deepEqual(data.allowedActions,[]);assert.equal(data.meta.moduleCode,'CTSV');assert.ok(Array.isArray(data.items));
 }
});

test('SKIPPED ghi rõ tài nguyên cha gây chặn, không tạo export giả; nhánh độc lập vẫn thành công',async t=>{
 const {client}=setup(t);await client.request({method:'POST',path:SYNC+'/mo-phong',body:{scenario:'EPOCH_CHANGED'}});const group=(await activate(client,{scope:'DRL',mode:'auto'})).data;finish(t);
 const result=(await get(client,SYNC+'/goi/'+group.groupId)).data;
 for(const [resource,parents] of [['classes',['programs']],['students',['programs','classes']],['academic-results',['programs','students']],['conduct-class-assignments',['classes','students']],['class-advisors',['classes']]]){
  const item=result.items.find(i=>i.resourceCode===resource);assert.equal(item.status,'SKIPPED');assert.equal(item.runId,null);for(const parent of parents)assert.ok(item.issue.message.includes(parent),resource+' identifies blocked parent '+parent);
 }
 assert.equal(result.items.find(i=>i.resourceCode==='staff').status,'SUCCESS');
 const history=(await get(client,SYNC+'/lich-su?resourceCode=classes&groupId='+group.groupId)).data.items;assert.equal(history[0].kind,'SKIPPED');assert.equal(history[0].runId,null);assert.ok(history[0].issue.message.includes('programs'));
});

test('Actions Sync dùng camelCase trên overview/resource/group/plan; enum trạng thái vẫn giữ RUNNING/SUCCESS',async t=>{
 const {client}=setup(t),overview=(await get(client,SYNC+'/trang-thai')).data;
 assert.deepEqual(overview.allowedActions,['runDrl','runAll','simulate']);assert.deepEqual(overview.groups[0].allowedActions,['retry']);assert.deepEqual(overview.resources.find(r=>r.resourceCode==='rooms').allowedActions,['run']);
 const plan=(await get(client,SYNC+'/ke-hoach?scope=DRL')).data;assert.deepEqual(plan.allowedActions,['run']);
 const group=(await activate(client,{scope:'DRL',mode:'auto'})).data;assert.equal(group.status,'RUNNING');finish(t);assert.equal((await get(client,SYNC+'/goi/'+group.groupId)).data.status,'SUCCESS');
});
