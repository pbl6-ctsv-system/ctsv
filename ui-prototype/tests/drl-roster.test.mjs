import test from 'node:test';import assert from 'node:assert/strict';
import {MockApiClient} from '../src/mock/MockApiClient.ts';import {MockAuthzBackend} from '../src/mock/authz/MockAuthzBackend.ts';import {MockSyncBackend} from '../src/mock/sync/MockSyncBackend.ts';import {MockDrlBackend} from '../src/mock/drl/MockDrlBackend.ts';
const base='/api/ctsv/drl/quan-ly';
const req=(c,path,method='GET',body,headers)=>c.request({method,path:base+path,body,headers,contextPath:'/quan-ly/drl/quan-ly-dot'});
const command=(c,path,body,etag,key=crypto.randomUUID(),method='POST')=>req(c,path,method,body,{'Idempotency-Key':key,...(etag?{'If-Match':etag}:{})});
const code=(status,errorCode)=>e=>e.problem?.status===status&&e.problem.errorCode===errorCode;
function setup(t){t.mock.timers.enable({apis:['setTimeout','Date'],now:Date.parse('2026-12-02T03:00:00Z')});const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),drl=new MockDrlBackend(auth,sync),c=new MockApiClient('102',{},auth,sync,drl),admin=new MockApiClient('100',{},auth,sync,drl);t.after(()=>sync.close());return{c,admin,auth,sync,drl};}
const finish=t=>{for(let i=0;i<100;i++)t.mock.timers.tick(250);};
async function recover(t,admin){await admin.request({method:'POST',path:'/api/ctsv/nen-tang/quan-tri/dong-bo/goi',headers:{'Idempotency-Key':crypto.randomUUID()},body:{scope:'DRL',mode:'auto',retryOfGroupId:'sync-demo-partial'}});finish(t);}
test('Đường đọc1 chặn503 khi13/15, đanggóiSYNC_IN_PROGRESS, phục hồi15/15 mớiđọc; Đườngđọc2 vẫn thấy SVvắngnguồn',async t=>{
 const {c,admin}=setup(t);await assert.rejects(req(c,'/dot/12/ung-vien'),code(503,'SYNC_NOT_READY'));
 assert.equal((await req(c,'/dot/11/danh-sach')).data.page.totalElements,18);assert.ok((await req(c,'/dot/11/danh-sach')).data.items.some(r=>r.studentId==='3001'));
 await admin.request({method:'POST',path:'/api/ctsv/nen-tang/quan-tri/dong-bo/goi',headers:{'Idempotency-Key':crypto.randomUUID()},body:{scope:'DRL',mode:'auto'}});await assert.rejects(req(c,'/dot/12/ung-vien'),code(503,'SYNC_IN_PROGRESS'));finish(t);
 const candidates=(await req(c,'/dot/12/ung-vien?size=100')).data;assert.ok(candidates.items.length>18);assert.equal(candidates.items.some(r=>r.studentId==='3001'),false);
});
const selection=(mode='ALL',filters={},ids=[])=>({mode,filters:{search:'',unitId:'',classId:'',mergedClassId:'',cohortId:'',trainingSystem:'',...filters},classIds:mode==='CLASSES'?ids:[],studentIds:mode==='STUDENTS'?ids:[]});
const preview=async(c,round,choice)=>(await req(c,`/dot/${round}/danh-sach/xem-truoc`,'POST',choice)).data;
const add=async(c,round,plan,assignments={},key)=>command(c,`/dot/${round}/danh-sach/bo-sung`,{selection:plan.selection,sourceToken:plan.sourceToken,assignments},undefined,key);
test('C3 phân biệt >0/0/NULL/thiếu/trùng/âm/KQchínhthức; C4 đúngKhoa/lớpghép/khóatừngSV/CNKS',async t=>{
 const {c,admin}=setup(t);await recover(t,admin);const rows=(await req(c,'/dot/12/ung-vien?size=100')).data;
 for(const [id,state]of [['3002','ELIGIBLE'],['3003','INELIGIBLE'],['3004','INSUFFICIENT'],['3005','INSUFFICIENT'],['3006','INELIGIBLE'],['3007','INSUFFICIENT'],['3008','INSUFFICIENT']])assert.equal(rows.items.find(r=>r.studentId===id).eligibility,state,id);
 assert.ok(!rows.meta.filters.units.some(u=>u.id==='40'));const special=(await req(c,'/dot/12/ung-vien?classId=105&unitId=10&mergedClassId=105&cohortId=24&trainingSystem=KS')).data;assert.deepEqual(special.items.map(s=>s.studentId),['3002']);
 assert.ok((await req(c,'/dot/12/ung-vien?cohortId=22&size=100')).data.items.every(s=>s.studentId!=='3002'&&s.studentId!=='3009'));assert.ok((await req(c,'/dot/12/ung-vien?trainingSystem=CN&size=100')).data.items.every(s=>s.studentId!=='3010'));
});
test('3chếđộ chọn giữ bộlọc, CREATED cho thiếungười, bỏquatrùngkểcả0thêmmới và replaykhôngnhânphiếu',async t=>{
 const {c,admin}=setup(t);await recover(t,admin);
 const p=await preview(c,'12',selection('CLASSES',{cohortId:'24'},['105']));assert.equal(p.toAddCount,1);assert.equal(p.newClasses.length,1);const key=crypto.randomUUID(),first=await add(c,'12',p,{},key),again=await add(c,'12',p,{},key);assert.deepEqual(again.data,first.data);assert.equal(again.headers['idempotency-replayed'],'true');assert.equal((await req(c,'/dot/12/danh-sach')).data.items[0].studentId,'3002');
 const duplicate=await preview(c,'12',selection('STUDENTS',{},['3002']));const zero=await add(c,'12',duplicate);assert.equal(zero.data.addedCount,0);assert.equal(zero.data.duplicateCount,1);
 const singles=await preview(c,'12',selection('STUDENTS',{},['3003','3004','4001','4002']));assert.equal(singles.toAddCount,2);assert.equal(singles.ineligibleCount,1);assert.equal(singles.insufficientCount,1);await add(c,'12',singles);
 const assignments=(await req(c,'/dot/12/phan-cong')).data;assert.ok(assignments.meta.missingCount>0);const all=await preview(c,'12',selection('ALL',{classId:'101',trainingSystem:'CN'}));await add(c,'12',all);assert.ok((await req(c,'/dot/12/danh-sach?size=100')).data.items.length>3);
});
test('Gợý0/1/≥2Trưởngkhoa, LTngoàidsvẫnđúnglớp; tìmGVCNhiệncảThưký/vắngchứcvụnhưnglưukiểmgiáoviên',async t=>{
 const {c,admin}=setup(t);await recover(t,admin);const p=await preview(c,'12',selection('STUDENTS',{},['3013','4001','4003']));assert.equal(p.newFaculties.find(f=>f.unitId==='10').representativeId,'203');assert.equal(p.newFaculties.find(f=>f.unitId==='20').representativeId,null);assert.equal(p.newFaculties.find(f=>f.unitId==='30').representativeId,null);assert.equal(p.newClasses.find(c=>c.classId==='101').leaderId,'1002');
 await add(c,'12',p);const r=await req(c,'/dot/12');await command(c,'/dot/12/goi-y',{},r.headers.etag);
 const candidates=(await req(c,'/dot/12/phan-cong/ung-vien-phan-cong?role=ADVISOR&unitId=10&classId=101&size=100')).data;assert.ok(candidates.items.some(p=>p.personId==='205'&&p.jobTitle==='Thư ký khoa'));assert.ok(candidates.items.some(p=>p.personId==='206'&&!p.eligible));
 const faculties=(await req(c,'/dot/12/phan-cong')).data,cl=faculties.items.find(f=>f.unitId==='10').classes[0],detail=await req(c,`/dot/12/phan-cong/lop/${cl.classRoundId}`);await assert.rejects(command(c,`/dot/12/phan-cong/lop/${cl.classRoundId}`,{leaderId:'1002',advisorId:'206'},detail.headers.etag,undefined,'PUT'),code(400,'DRL_ASSIGNMENT_INVALID'));
});
async function open12(c){const p=await preview(c,'12',selection('STUDENTS',{},['3013']));await add(c,'12',p);let r=await req(c,'/dot/12');await command(c,'/dot/12/goi-y',{},r.headers.etag);r=await req(c,'/dot/12');assert.ok(r.data.allowedActions.includes('open'));return command(c,'/dot/12/mo-dot',{},r.headers.etag);}
test('Mở đợt cần≥1SV/đủphâncông; OPEN bổsungphạmvimới thiếungười rollback, giữkey sửađủmớicommit',async t=>{
 const {c,admin}=setup(t);await recover(t,admin);let r=await req(c,'/dot/12');await assert.rejects(command(c,'/dot/12/mo-dot',{},r.headers.etag),code(409,'DRL_ROUND_NOT_READY'));await open12(c);assert.equal((await req(c,'/dot/12')).data.status,'OPEN');
 const p=await preview(c,'12',selection('STUDENTS',{},['4001','4002']));assert.equal(p.requiresAssignments,true);assert.equal(p.newClasses.length,1);assert.equal(p.newFaculties.length,1);const key=crypto.randomUUID();await assert.rejects(add(c,'12',p,{},key),code(400,'DRL_ASSIGNMENT_INVALID'));assert.equal((await req(c,'/dot/12/danh-sach')).data.page.totalElements,1);assert.equal((await req(c,'/dot/12/phan-cong')).data.items.length,1);
 const done=await add(c,'12',p,{classes:[{classId:'103',leaderId:'3993',advisorId:'601'}],faculties:[{unitId:'20',representativeId:'601'}]},key);assert.equal(done.data.addedCount,2);assert.equal(done.data.createdClassCount,1);assert.equal(done.data.createdFacultyCount,1);
});
test('Thayngười chặn chínhvai tròđãký/treo, ngườikháccùnglớpvẫnthay; ETagriêng/lịchsử/quyềnnóng',async t=>{
 const {c,admin,auth,sync,drl}=setup(t);await recover(t,admin);const old=auth.state.bootstrap('103');assert.ok(old.contextualAreas.DRL.LOP);
 const list=(await req(c,'/dot/11/phan-cong')).data;assert.equal(list.items[0].classes.find(c=>c.classRoundId==='201').leader.allowedActions.length,0);assert.match(list.items[0].classes.find(c=>c.classRoundId==='202').advisor.blockedReason,/PENDING_SAVE/);
 let a=await req(c,'/dot/11/phan-cong/lop/201'),b=await req(c,'/dot/11/phan-cong/lop/202');await assert.rejects(command(c,'/dot/11/phan-cong/lop/201/thay-nguoi',{role:'LEADER',personId:'1001',reason:'Thay trưởng lớp theo thống nhất'},a.headers.etag),code(409,'DRL_REASSIGNMENT_BLOCKED'));
 await assert.rejects(command(c,'/dot/11/phan-cong/lop/202/thay-nguoi',{role:'ADVISOR',personId:'203',reason:'Thay GVCN khi đang treo ký'},b.headers.etag),code(409,'DRL_REASSIGNMENT_BLOCKED'));
 const changed=await command(c,'/dot/11/phan-cong/lop/201/thay-nguoi',{role:'ADVISOR',personId:'205',reason:'Thay GVCN theo đề nghị của Khoa'},a.headers.etag);assert.equal(changed.data.advisor.person.personId,'205');assert.equal(changed.data.history[0].oldPerson.personId,'203');assert.equal(changed.data.history[0].newPerson.personId,'205');assert.equal((await req(c,'/dot/11/phan-cong/lop/202')).headers.etag,b.headers.etag);
 assert.equal(auth.state.bootstrap('103').contextualAreas.DRL.LOP,undefined);assert.ok(auth.state.bootstrap('103').contextualAreas.DRL.DON_VI);assert.notEqual(auth.state.bootstrap('103').authzRevision,old.authzRevision);
 await assert.rejects(command(c,'/dot/11/phan-cong/lop/201/thay-nguoi',{role:'ADVISOR',personId:'207',reason:'Dùng lại validator phân công cũ'},a.headers.etag),code(412,'ETAG_MISMATCH'));
 const cba=new MockApiClient('101',{},auth,sync,drl);for(const path of ['/dot/12/ung-vien','/dot/11/danh-sach','/dot/11/phan-cong'])await assert.rejects(req(cba,path),e=>e.problem.status===403);
});
test('Sync bắtđầu saupreview chặncommit; leaseĐRL chặn khởichạysync tronglệnhread/commit, khôngđểthiếunguồn lọtdanh sách',async t=>{
 const {c,admin,sync}=setup(t);await recover(t,admin);const p=await preview(c,'12',selection('STUDENTS',{},['3013']));
 await admin.request({method:'POST',path:'/api/ctsv/nen-tang/quan-tri/dong-bo/goi',headers:{'Idempotency-Key':crypto.randomUUID()},body:{scope:'DRL',mode:'auto'}});await assert.rejects(add(c,'12',p),code(503,'SYNC_IN_PROGRESS'));assert.equal((await req(c,'/dot/12/danh-sach')).data.page.totalElements,0);finish(t);
 let release;const hold=sync.withDrlRead(()=>new Promise(resolve=>{release=resolve;}));await assert.rejects(admin.request({method:'POST',path:'/api/ctsv/nen-tang/quan-tri/dong-bo/goi',headers:{'Idempotency-Key':crypto.randomUUID()},body:{scope:'DRL',mode:'auto'}}),code(409,'SYNC_SCOPE_BUSY'));release();await hold;
});

import {DrlAssignmentValidator} from '../src/mock/drl/DrlAssignmentValidator.ts';
import {createSource} from '../src/mock/drl/FoundationSource.ts';
test('Read2 tra danh tính Foundation bằng PK kể cả vắng nguồn; gợi ý GVCN đúng lớp–kỳ',async t=>{
 const {c,drl}=setup(t);const student=drl.data.source.students.find(s=>s.id==='3001');student.name='Tên đã cập nhật';student.code='000NEW';
 const row=(await req(c,'/dot/11/danh-sach?search=000NEW')).data.items[0];assert.equal(row?.studentName,'Tên đã cập nhật');
 const source=createSource(),v=new DrlAssignmentValidator(source);assert.equal(v.suggest('ADVISOR','101','10','UNKNOWN'),null);assert.equal(v.suggest('ADVISOR','101','10','1932'),'203');
});
test('Boundary chặn phần tử phân công sai kiểu/phạm vi và method sai, rollback toàn bộ rồi sửa cùng key',async t=>{
 const {c,admin,drl}=setup(t);await recover(t,admin);const p=await preview(c,'12',selection('STUDENTS',{},['3013']));const key=crypto.randomUUID(),before=structuredClone(drl.data);
 for(const assignments of [{classes:[null]},{faculties:[null]},{classes:[{classId:'101',leaderId:203,advisorId:null}]},{classes:[{classId:'999',leaderId:null,advisorId:null}]}])await assert.rejects(add(c,'12',p,assignments,key),code(400,'DRL_ASSIGNMENT_INVALID'));
 assert.deepEqual(drl.data,before);const r=await req(c,'/dot/12');
 for(const [path,body,etag,method]of [['/dot/12/danh-sach/bo-sung',{selection:p.selection,sourceToken:p.sourceToken},null,'DELETE'],['/dot/12/goi-y',{},r.headers.etag,'PUT'],['/dot/12/mo-dot',{},r.headers.etag,'DELETE']])await assert.rejects(command(c,path,body,etag,undefined,method),code(405,'METHOD_NOT_ALLOWED'));
 assert.deepEqual(drl.data,before);assert.equal((await add(c,'12',p,{},key)).data.addedCount,1);
});

test('Gợi ý theo lô chỉ điền chỗ trống, giữ lựa chọn tay và chặn If-Match cũ; cửa sổ OPEN hết hạn không bổ sung',async t=>{
 const {c,admin,drl}=setup(t);await recover(t,admin);const p=await preview(c,'12',selection('STUDENTS',{},['3013']));await add(c,'12',p,{classes:[{classId:'101',leaderId:'1001',advisorId:'205'}],faculties:[{unitId:'10',representativeId:'207'}]});const r=await req(c,'/dot/12');await command(c,'/dot/12/goi-y',{},r.headers.etag);const cl=drl.data.classes.find(s=>s.roundId==='12');assert.equal(cl.leaderId,'1001');assert.equal(cl.advisorId,'205');assert.equal(drl.data.faculties.find(f=>f.roundId==='12').representativeId,'207');await assert.rejects(command(c,'/dot/12/mo-dot',{},r.headers.etag),code(412,'ETAG_MISMATCH'));
 await assert.rejects(preview(c,'11',selection('STUDENTS',{},['4001'])),code(409,'DRL_ROSTER_WINDOW_CLOSED'));
});
test('Lệnh Task 5 kiểm quyền trực tiếp: dev.cba DENY và Kill-switch chặn ghi, không đổi state/audit',async t=>{
 const {c,admin,auth,sync,drl}=setup(t);await recover(t,admin);const cba=new MockApiClient('101',{},auth,sync,drl),p=await preview(c,'12',selection('STUDENTS',{},['3013'])),before=structuredClone(drl.data);
 await assert.rejects(add(cba,'12',p),e=>e.problem.status===403&&e.problem.authzAction==='RELOAD_CAPABILITIES');auth.state.permissions.get('drl.round.manage').active=false;
 await assert.rejects(add(c,'12',p),e=>e.problem.status===403&&e.problem.authzAction==='RELOAD_CAPABILITIES');assert.deepEqual(drl.data,before);
});
