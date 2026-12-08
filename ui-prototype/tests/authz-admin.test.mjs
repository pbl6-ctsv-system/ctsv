import test from 'node:test';
import assert from 'node:assert/strict';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
const base = '/api/ctsv/nen-tang/quan-tri/phan-quyen';
const req = (client, path, method = 'GET', body, headers) => client.request({ method, path: base + path, body, headers });
test('3A/3B seed: 11 users, 8 roles, 22 binding ĐRL và đủ ACTIVE/SCHEDULED/ENDED', async () => {
  const client = new MockApiClient('100');
  const users = (await req(client, '/nguoi-dung?size=100')).data;
  assert.equal(users.items.length, 11);
  const roles = (await req(client, '/vai-tro')).data;
  assert.equal(roles.length, 8);
  const grants = (await req(client, '/cap-quyen?size=100')).data;
  assert.deepEqual([...new Set(grants.items.map(g => g.effectiveBreakdown.grantStatus))].sort(), ['ACTIVE','ENDED','SCHEDULED']);
  let count = 0;
  for (const role of roles.filter(r => r.roleCode !== 'admin_ctsv')) {
    const response = await req(client, `/vai-tro/${role.roleCode}/phan-he/DRL/quyen`);
    count += response.data.length;
    if (role.roleCode === 'cv_ctsv') {
      assert.deepEqual(response.data.filter(p => p.defaultDenied).map(p => p.permissionCode), ['drl.signing.reconcile']);
    }
  }
  assert.equal(count, 22);
});

import { createIdempotencyKey, readHeader } from '../src/shared/api/ApiClient.ts';
import { BOOTSTRAP_PATH } from '../src/shared/api/ApiClient.ts';
import { MockAuthzBackend } from '../src/mock/authz/MockAuthzBackend.ts';
const now = () => Date.now();
const body = (overrides = {}) => ({ userId:'103',roleCode:'cv_ctsv',moduleCode:'DRL',effectiveFrom:new Date(now()-60000).toISOString(),reason:'Giao công việc theo quyết định',...overrides });
const create = (client, data = body(), key = createIdempotencyKey()) => req(client,'/cap-quyen','POST',data,{'Idempotency-Key':key});
const errorCode = (status, code) => e => e.problem?.status === status && e.problem?.errorCode === code;
test('3A tạo grant áp defaultDenied, admin không cần staffId; từ chối đích khóa, thiếu staffId và vai trò động', async () => {
  const c = new MockApiClient('100'); const result = await create(c);
  assert.equal(result.status,201); assert.match(readHeader(result.headers,'etag'), /^".+"$/);
  assert.deepEqual(result.data.effectiveBreakdown.deniedPermissions,['drl.signing.reconcile']);
  assert.ok(!result.data.effectiveBreakdown.effectivePermissions.includes('drl.signing.reconcile'));
  const admin = await create(c,body({userId:'110',roleCode:'admin_ctsv',moduleCode:'CTSV'})); assert.equal(admin.status,201);
  await assert.rejects(create(c,body({userId:'110'})),errorCode(422,'STAFF_IDENTITY_REQUIRED'));
  await assert.rejects(create(c,body({userId:'111'})),errorCode(409,'TARGET_ACCOUNT_DISABLED'));
  await assert.rejects(create(c,body({roleCode:'gvcn'})),errorCode(422,'SCOPE_CEILING_VIOLATION'));
});
test('3A POST idempotency replay201, canonical key order, payload khác409, không tạo grant/audit trùng', async () => {
  const c=new MockApiClient('100'),key=createIdempotencyKey(),data=body();
  const first=await create(c,data,key); const again=await create(c,Object.fromEntries(Object.entries(data).reverse()),key);
  assert.equal(again.status,201);assert.equal(again.data.grantId,first.data.grantId);assert.equal(readHeader(again.headers,'idempotency-replayed'),'true');
  await assert.rejects(create(c,{...data,reason:'Một lý do khác hoàn toàn'},key),errorCode(409,'IDEMPOTENCY_KEY_REUSED'));
  const list=(await req(c,'/cap-quyen?userId=103&moduleCode=DRL')).data;assert.equal(list.items.length,1);
});
test('3A strong If-Match: thiếu428, wildcard/weak/unquoted400, stale412 và không đổi state', async () => {
  const c=new MockApiClient('100');const detail=await req(c,'/cap-quyen/412');
  for (const [etag,status,code] of [[undefined,428,'PRECONDITION_REQUIRED'],['*',400,'INVALID_PRECONDITION_HEADER'],['W/"abc"',400,'INVALID_PRECONDITION_HEADER'],['abc',400,'INVALID_PRECONDITION_HEADER'],['"stale"',412,'ETAG_MISMATCH']]) {
    await assert.rejects(req(c,'/cap-quyen/412/ngoai-le-chan','PUT',{deniedPermissionCodes:[],reason:'Giao đủ phạm vi công việc'},etag ? {'If-Match':etag}:{}),errorCode(status,code));
  }
  assert.deepEqual((await req(c,'/cap-quyen/412')).data,detail.data);
  const saved=await req(c,'/cap-quyen/412/ngoai-le-chan','PUT',{deniedPermissionCodes:[],reason:'Giao đủ phạm vi công việc'},{'if-match':readHeader(detail.headers,'etag')});
  assert.ok(saved.data.effectiveBreakdown.effectivePermissions.includes('drl.signing.reconcile'));
  await assert.rejects(req(c,'/cap-quyen/412/ngoai-le-chan','PUT',{deniedPermissionCodes:[],reason:'Lưu với phiên bản cũ'},{'If-Match':readHeader(detail.headers,'etag')}),errorCode(412,'ETAG_MISMATCH'));
});
test('3A SoD chặn giao khoảng, cho phép liền kề; SCHEDULED hủy [t,t), ENDED không sửa', async () => {
  const c=new MockApiClient('100');const from=new Date(now()+86400000).toISOString(),to=new Date(now()+2*86400000).toISOString();
  const first=await create(c,body({effectiveFrom:from,effectiveTo:to}));
  await assert.rejects(create(c,body({effectiveFrom:from,effectiveTo:to})),errorCode(409,'GRANT_TIME_OVERLAP'));
  await create(c,body({effectiveFrom:to,effectiveTo:new Date(now()+3*86400000).toISOString(),roleCode:'pho_truong_phong'}));
  const ended=await req(c,`/cap-quyen/${first.data.grantId}/thu-hoi`,'POST',{reason:'Hủy lịch phân công mới'},{'If-Match':readHeader(first.headers,'etag')});
  assert.equal(ended.data.effectiveFrom,ended.data.effectiveTo);assert.equal(ended.data.effectiveBreakdown.grantStatus,'ENDED');
  await assert.rejects(req(c,`/cap-quyen/${first.data.grantId}`,'PATCH',{reason:'Không được mở lại',clearEffectiveTo:true},{'If-Match':readHeader(ended.headers,'etag')}),errorCode(409,'GRANT_ALREADY_ENDED'));
});
test('3B fail-closed giữ DENY ngoài template rồi bật lại vẫn bị chặn; không tác động module khác', async () => {
  const c=new MockApiClient('100');const p='/vai-tro/cv_ctsv/phan-he/DRL/quyen';const matrix=await req(c,p);
  const codes=matrix.data.map(x=>x.permissionCode);const before=(await req(c,'/vai-tro/cv_ctsv/phan-he/MGHP/quyen')).data;
  const saved=await req(c,p,'PUT',{permissionCodes:codes.filter(x=>x!=='drl.signing.reconcile'),reason:'Tạm bỏ đối soát khỏi template'},{'If-Match':readHeader(matrix.headers,'etag')});
  const detail=(await req(c,'/cap-quyen/412')).data;assert.ok(detail.effectiveBreakdown.inactiveDeniedPermissions.includes('drl.signing.reconcile'));
  await req(c,p,'PUT',{permissionCodes:codes,reason:'Khôi phục quyền đối soát trong template'},{'If-Match':readHeader(saved.headers,'etag')});
  assert.ok(!(await req(c,'/cap-quyen/412')).data.effectiveBreakdown.effectivePermissions.includes('drl.signing.reconcile'));
  assert.deepEqual((await req(c,'/vai-tro/cv_ctsv/phan-he/MGHP/quyen')).data,before);
});
test('3C khóa protected role/permission và cho phép tắt sync; revision mới đổi bootstrap không logout', async () => {
  const c=new MockApiClient('100');const roles=(await req(c,'/vai-tro')).data,permissions=(await req(c,'/quyen')).data;
  const admin=roles.find(r=>r.roleCode==='admin_ctsv'),protectedPermission=permissions.find(p=>p.permissionCode==='ctsv.roles.manage'),sync=permissions.find(p=>p.permissionCode==='ctsv.sync.manage');
  await assert.rejects(req(c,'/vai-tro/admin_ctsv/trang-thai','PATCH',{active:false,reason:'Không cho khóa quản trị'},{'If-Match':admin.etag}),errorCode(409,'PROTECTED_ROLE_LOCKED'));
  await assert.rejects(req(c,'/quyen/ctsv.roles.manage/trang-thai','PATCH',{active:false,reason:'Không cho khóa quyền nền'},{'If-Match':protectedPermission.etag}),errorCode(409,'PROTECTED_PERMISSION_LOCKED'));
  const old=(await c.request({method:'GET',path:BOOTSTRAP_PATH})).data.authzRevision;
  const response=await req(c,'/quyen/ctsv.sync.manage/trang-thai','PATCH',{active:false,reason:'Tạm dừng quản trị đồng bộ'},{'If-Match':sync.etag});
  assert.notEqual(readHeader(response.headers,'x-authz-revision'),old);
  const snapshot=(await c.request({method:'GET',path:BOOTSTRAP_PATH})).data;assert.ok(!snapshot.platformPermissions.includes('ctsv.sync.manage'));assert.ok(snapshot.platformPermissions.includes('ctsv.roles.manage'));
});
test('4 khóa admin: SELF_LOCKOUT, LAST_ADMIN, mandatory template và DENY protected', async () => {
  const backend=new MockAuthzBackend();const a=new MockApiClient('100',{},backend),b=new MockApiClient('109',{},backend);
  const own=await req(a,'/cap-quyen/400');
  await assert.rejects(req(a,'/cap-quyen/400','PATCH',{effectiveTo:new Date(now()+86400000).toISOString(),reason:'Tự giới hạn hiệu lực'},{'If-Match':readHeader(own.headers,'etag')}),errorCode(409,'SELF_LOCKOUT_FORBIDDEN'));
  await assert.rejects(req(a,'/cap-quyen/400/thu-hoi','POST',{reason:'Tự thu hồi quyền quản trị'},{'If-Match':readHeader(own.headers,'etag')}),errorCode(409,'SELF_LOCKOUT_FORBIDDEN'));
  const other=await req(a,'/cap-quyen/401');await req(a,'/cap-quyen/401','PATCH',{effectiveTo:new Date(now()+86400000).toISOString(),reason:'Giới hạn quyền quản trị phụ'},{'If-Match':readHeader(other.headers,'etag')});
  await assert.rejects(req(b,'/cap-quyen/400/thu-hoi','POST',{reason:'Không được xóa admin cuối'},{'If-Match':readHeader(own.headers,'etag')}),errorCode(409,'LAST_ADMIN_PROTECTED'));
  const template=await req(a,'/vai-tro/admin_ctsv/phan-he/CTSV/quyen');
  await assert.rejects(req(a,'/vai-tro/admin_ctsv/phan-he/CTSV/quyen','PUT',{permissionCodes:[],reason:'Không được xóa quyền bảo vệ'},{'If-Match':readHeader(template.headers,'etag')}),errorCode(409,'PROTECTED_PERMISSION_LOCKED'));
  await assert.rejects(req(a,'/cap-quyen/400/ngoai-le-chan','PUT',{deniedPermissionCodes:['ctsv.roles.manage'],reason:'Không được DENY quyền bảo vệ'},{'If-Match':readHeader(own.headers,'etag')}),errorCode(409,'PROTECTED_PERMISSION_LOCKED'));
});

import { AuthzStore } from '../src/shared/authz/AuthzStore.ts';
const flush=async()=>{for(let i=0;i<20;i++)await Promise.resolve();};
test('3C X-Authz-Revision đồng bộ AuthzStore sau 500ms: sync ẩn/hiện, phiên vẫn ready',async t=>{
 t.mock.timers.enable({apis:['Date','setTimeout'],now:Date.now()});
 const store=new AuthzStore(new MockApiClient('100'));await store.bootstrap();
 const send=(path,method='GET',body,headers)=>store.request({method,path:base+path,body,headers,contextPath:'/quan-tri/phan-quyen'});
 const sync=(await send('/quyen?moduleCode=CTSV')).data.find(p=>p.permissionCode==='ctsv.sync.manage');
 const off=await send('/quyen/ctsv.sync.manage/trang-thai','PATCH',{active:false,reason:'Tạm dừng vận hành đồng bộ'},{'If-Match':sync.etag});
 t.mock.timers.tick(500);await flush();assert.equal(store.getState().status,'ready');assert.ok(!store.getState().snapshot.platformPermissions.includes('ctsv.sync.manage'));
 await send('/quyen/ctsv.sync.manage/trang-thai','PATCH',{active:true,reason:'Khôi phục vận hành đồng bộ'},{'If-Match':readHeader(off.headers,'etag')});
 t.mock.timers.tick(500);await flush();assert.ok(store.getState().snapshot.platformPermissions.includes('ctsv.sync.manage'));store.dispose();
});
test('3A concurrent key có một commit, request đang chạy409; mảng [] mở C9 tường minh',async()=>{
 const c=new MockApiClient('100'),key=createIdempotencyKey(),data=body({deniedPermissionCodes:[]});
 const results=await Promise.allSettled([create(c,data,key),create(c,data,key)]);
 assert.equal(results.filter(r=>r.status==='fulfilled').length,1);
 const rejected=results.find(r=>r.status==='rejected');assert.equal(rejected.reason.problem.errorCode,'IDEMPOTENCY_IN_PROGRESS');
 const success=results.find(r=>r.status==='fulfilled').value;assert.ok(success.data.effectiveBreakdown.effectivePermissions.includes('drl.signing.reconcile'));
 assert.equal((await req(c,'/nhat-ky?targetId='+success.data.grantId)).data.items.length,1);
});
test('3A validation có lỗi theo trường; failed mutation không tạo grant/audit và replay4xx',async()=>{
 const c=new MockApiClient('100'),key=createIdempotencyKey(),data=body({reason:' ab '});
 const before=(await req(c,'/cap-quyen?size=100')).data.page.totalElements;
 await assert.rejects(create(c,data,key),e=>e.problem.status===400 && e.problem.errors.some(x=>x.field==='reason'));
 await assert.rejects(create(c,data,key),e=>e.problem.status===400 && readHeader(e.headers,'idempotency-replayed')==='true');
 assert.equal((await req(c,'/cap-quyen?size=100')).data.page.totalElements,before);
 await assert.rejects(create(c,body(),'NOT-A-UUID'),errorCode(400,'VALIDATION_ERROR'));
 await assert.rejects(req(c,'/cap-quyen?size=101'),errorCode(400,'VALIDATION_ERROR'));
 await assert.rejects(req(c,'/nhat-ky?from=2026-01-01T00:00:00Z&to=2026-12-01T00:00:00Z'),errorCode(400,'VALIDATION_ERROR'));
});
test('API guard từ chối người không có quyền và bảo đảm DENY sync không mượn từ admin khác',async()=>{
 const c=new MockApiClient('101');await assert.rejects(req(c,'/cap-quyen'),errorCode(403,'PERMISSION_DENIED'));
 const admin2=new MockApiClient('109');assert.ok(!(await admin2.request({method:'GET',path:BOOTSTRAP_PATH})).data.platformPermissions.includes('ctsv.sync.manage'));
});

test('Thu hồi admin trả đúng kênh1 RELOAD_CAPABILITIES; tài khoản bị khóa trả RELOGIN',async()=>{
 const backend=new MockAuthzBackend(),a=new MockApiClient('100',{},backend),b=new MockApiClient('109',{},backend);
 const grant=await req(a,'/cap-quyen/401');await req(a,'/cap-quyen/401/thu-hoi','POST',{reason:'Thu hồi phân công quản trị phụ'},{'If-Match':readHeader(grant.headers,'etag')});
 await assert.rejects(req(b,'/cap-quyen'),e=>e.problem.errorCode==='PERMISSION_REVOKED_OR_CHANGED' && e.problem.authzAction==='RELOAD_CAPABILITIES');
 await assert.rejects(req(new MockApiClient('111'),'/cap-quyen'),e=>e.problem.errorCode==='ACCOUNT_DISABLED' && e.problem.authzAction==='RELOGIN');
});
test('Validation từ chối ngày không tồn tại thay vì tự đổi sang tháng khác',async()=>{
 const c=new MockApiClient('100');await assert.rejects(create(c,body({effectiveFrom:'2027-02-31T00:00:00.000Z'})),e=>e.problem.status===400 && e.problem.errors.some(x=>x.field==='effectiveFrom'));
});

test('ETag ma trận đổi khi trạng thái quyền phụ thuộc đổi, không cho lưu validator cũ',async()=>{
 const c=new MockApiClient('100'),path='/vai-tro/cv_ctsv/phan-he/DRL/quyen',matrix=await req(c,path);
 const permission=(await req(c,'/quyen?moduleCode=DRL')).data.find(p=>p.permissionCode==='drl.config.manage');
 await req(c,'/quyen/drl.config.manage/trang-thai','PATCH',{active:false,reason:'Tạm dừng cấu hình trong kiểm thử'},{'If-Match':permission.etag});
 const current=await req(c,path);assert.equal(current.data.find(p=>p.permissionCode==='drl.config.manage').permissionActive,false);
 assert.notEqual(readHeader(current.headers,'etag'),readHeader(matrix.headers,'etag'));
 await assert.rejects(req(c,path,'PUT',{permissionCodes:matrix.data.filter(p=>p.granted).map(p=>p.permissionCode),reason:'Lưu ma trận với phiên bản cũ'},{'If-Match':readHeader(matrix.headers,'etag')}),errorCode(412,'ETAG_MISMATCH'));
});
test('Được phép DENY Đồng bộ trên admin, vẫn giữ roles.manage và không mất phiên',async()=>{
 const c=new MockApiClient('100'),grant=await req(c,'/cap-quyen/400');
 await req(c,'/cap-quyen/400/ngoai-le-chan','PUT',{deniedPermissionCodes:['ctsv.sync.manage'],reason:'Phân tách nhiệm vụ quản trị đồng bộ'},{'If-Match':readHeader(grant.headers,'etag')});
 const snapshot=(await c.request({method:'GET',path:BOOTSTRAP_PATH})).data;
 assert.ok(snapshot.platformPermissions.includes('ctsv.roles.manage'));assert.ok(!snapshot.platformPermissions.includes('ctsv.sync.manage'));
});
