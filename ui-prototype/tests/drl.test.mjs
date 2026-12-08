import test from 'node:test';
import assert from 'node:assert/strict';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
const base='/api/ctsv/drl/quan-ly';
const req=(c,path,method='GET',body,headers)=>c.request({method,path:base+path,body,headers,contextPath:path.startsWith('/bieu-mau')?'/quan-ly/drl/bieu-mau':'/quan-ly/drl/quan-ly-dot'});
test('RL2120 v1 niêm phong đúng5 nhóm16 tiêu chí36 hướng dẫn và6 ngưỡng; collection ba cấp không có update/delete',async()=>{
 const c=new MockApiClient('102'),list=(await req(c,'/bieu-mau')).data;
 assert.deepEqual(Object.keys(list).sort(),['allowedActions','items','meta','page']);assert.equal(list.page.totalElements,1);assert.deepEqual(list.allowedActions,['create']);
 const response=await req(c,'/bieu-mau/2'),form=response.data;assert.equal(form.sealed,true);assert.equal(form.formCode,'RL2120');assert.equal(form.formVersion,1);assert.equal(form.baseFormVersionId,null);
 assert.deepEqual(form.groups.map(g=>g.maxScore),['20.00','25.00','20.00','25.00','10.00']);assert.equal(form.maxScore,'100.00');
 const rows=form.groups.flatMap(g=>g.criteria);assert.equal(rows.filter(r=>r.lineType==='SCORE').length,16);assert.equal(rows.filter(r=>r.lineType==='GUIDANCE').length,36);
 for(const g of form.groups)for(const r of g.criteria.filter(r=>r.lineType==='GUIDANCE')){assert.equal(r.maxScore,null);assert.ok(g.criteria.some(p=>p.criterionId===r.parentCriterionId&&p.lineType==='SCORE'));}
 assert.deepEqual(form.ratings.map(r=>r.minimumScore),['0.00','35.00','50.00','65.00','80.00','90.00']);assert.match(response.headers.etag,/^".+"$/);assert.deepEqual(form.allowedActions,['adjust']);assert.ok(rows.every(r=>r.allowedActions.length===0));
});
import reference from '../src/mock/drl/rl2120-v1.json' with {type:'json'};
import { MockAuthzBackend } from '../src/mock/authz/MockAuthzBackend.ts';
import { MockDrlBackend } from '../src/mock/drl/MockDrlBackend.ts';
const key=()=>crypto.randomUUID();
const command=(c,path,body,etag,idem=key(),method='POST')=>req(c,path,method,body,{'Idempotency-Key':idem,...(etag?{'If-Match':etag}:{})});
const error=(status,code)=>e=>e.problem?.status===status&&e.problem?.errorCode===code;
const draft=(changes={})=>({...structuredClone(reference.form),...changes});
const fixture=()=>{let current=Date.parse('2026-12-02T03:00:00Z');const auth=new MockAuthzBackend(()=>current),backend=new MockDrlBackend(auth),client=new MockApiClient('102',{},auth,undefined,backend);return {client,auth,backend,setNow:value=>{current=value;},now:()=>current};};
test('Tạo từ đầu v1; Điều chỉnh từv1 tạo2/3 theoMAX và remap toàn bộID/cha; không sửa cây cũ',async()=>{
 const {client:c}=fixture(),original=await req(c,'/bieu-mau/2');const created=await command(c,'/bieu-mau',draft({formCode:'TEST_NEW',title:'Mẫu mới từ đầu'}));assert.equal(created.status,201);assert.equal(created.data.formVersion,1);assert.equal(created.data.baseFormVersionId,null);
 const changed=draft({baseFormVersionId:'2',title:'RL2120 điều chỉnh lần 2'}),v2=await command(c,'/bieu-mau/2/dieu-chinh',changed,original.headers.etag);
 const v3=await command(c,'/bieu-mau/2/dieu-chinh',{...changed,title:'Nhánh khác kế thừa bản1'},original.headers.etag);assert.equal(v2.data.formVersion,2);assert.equal(v3.data.formVersion,3);assert.equal(v3.data.baseFormVersionId,'2');
 assert.deepEqual((await req(c,'/bieu-mau/2')).data,original.data);
 const oldIds=original.data.groups.flatMap(g=>g.criteria.map(r=>r.criterionId));assert.ok(v2.data.groups.flatMap(g=>g.criteria).every(r=>!oldIds.includes(r.criterionId)));
 for(const g of v2.data.groups)for(const r of g.criteria.filter(r=>r.lineType==='GUIDANCE'))assert.ok(g.criteria.some(p=>p.criterionId===r.parentCriterionId&&p.lineType==='SCORE'));
 for(const [method,path] of [['PUT','/bieu-mau/2'],['PATCH','/bieu-mau/'+created.data.formVersionId],['DELETE','/bieu-mau/2'],['POST','/bieu-mau/2/nhom'],['DELETE','/bieu-mau/2/tieu-chi/1']])await assert.rejects(req(c,path,method,{}),error(409,'DRL_FORM_IMMUTABLE'));
});
test('Validation toàn cây định vị đúng dòng, rollback và không làm tròn cấu hình; tổng trần tiêu chí được phép vượt trần nhóm',async()=>{
 const {client:c}=fixture(),bad=draft({formCode:'INVALID'});bad.groups[0].criteria[1].maxScore='1.00';bad.groups[0].criteria[2].parentRowKey='16';bad.groups[0].criteria[0].maxScore='2.355';bad.ratings[0].minimumScore='1.00';
 await assert.rejects(command(c,'/bieu-mau',bad),e=>{assert.equal(e.problem.errorCode,'DRL_FORM_TREE_INVALID');for(const field of ['groups[0].criteria[1].maxScore','groups[0].criteria[2].parentRowKey','groups[0].criteria[0].maxScore','ratings'])assert.ok(e.problem.errors.some(x=>x.field===field),field);assert.equal(e.headers['content-type'],'application/problem+json');return true;});
 assert.equal((await req(c,'/bieu-mau')).data.page.totalElements,1);
 const good=draft({formCode:'OVER_SUM'});good.groups[0].criteria[0].maxScore='20.00';assert.equal((await command(c,'/bieu-mau',good)).status,201);
 for(const mutate of [d=>d.groups[0].maxScore='19',d=>d.groups[0].order=d.groups[1].order,d=>d.groups[0].criteria[0].parentRowKey='4',d=>d.groups[0].criteria[1].code=d.groups[0].criteria[0].code,d=>d.ratings[1].minimumScore='0',d=>d.ratings[5].minimumScore='101']){const data=draft({formCode:'BAD_TREE'});mutate(data);await assert.rejects(command(c,'/bieu-mau',data),error(400,'DRL_FORM_TREE_INVALID'));}
});
test('StrongETag/If-Match và idempotency: replay trước kiểm validator, key khác payload409, quyền hiện hành vẫn kiểm khi replay',async()=>{
 const {client:c,auth}=fixture(),source=await req(c,'/bieu-mau/2'),body=draft({baseFormVersionId:'2'});
 for(const [tag,status,code] of [[undefined,428,'PRECONDITION_REQUIRED'],['*',400,'INVALID_PRECONDITION_HEADER'],['W/"x"',400,'INVALID_PRECONDITION_HEADER'],['x',400,'INVALID_PRECONDITION_HEADER'],['"stale"',412,'ETAG_MISMATCH']])await assert.rejects(command(c,'/bieu-mau/2/dieu-chinh',body,tag),error(status,code));
 const idem=key(),first=await command(c,'/bieu-mau/2/dieu-chinh',body,source.headers.etag,idem),replay=await command(c,'/bieu-mau/2/dieu-chinh',Object.fromEntries(Object.entries(body).reverse()),'"old"',idem);
 assert.deepEqual(replay.data,first.data);assert.equal(replay.headers['idempotency-replayed'],'true');assert.equal(first.headers['idempotency-replayed'],'false');assert.equal(replay.headers.etag,first.headers.etag);
 await assert.rejects(command(c,'/bieu-mau/2/dieu-chinh',{...body,title:'Payload khác'},source.headers.etag,idem),error(409,'IDEMPOTENCY_KEY_REUSED'));
 await assert.rejects(req(c,'/bieu-mau','POST',draft({formCode:'NO_KEY'})),error(400,'IDEMPOTENCY_KEY_REQUIRED'));
 auth.state.permissions.get('drl.config.manage').active=false;await assert.rejects(command(c,'/bieu-mau/2/dieu-chinh',body,source.headers.etag,idem),e=>e.problem.status===403&&e.problem.authzAction==='RELOAD_CAPABILITIES');
});
const iso=n=>new Date(n).toISOString();
const day=86400000;
test('Đợt có đúng3 trạng thái; tạo ghim mẫu/học kỳ và chặn trùng kỳ chưa công bố, quyền phụ trợ không mở quản trị mẫu',async()=>{
 const {client:c,auth,backend,now}=fixture(),rounds=(await req(c,'/dot')).data;assert.deepEqual(rounds.items.map(r=>r.status),['PUBLISHED','OPEN','CREATED']);assert.equal(rounds.page.totalElements,3);
 const forms=(await req(c,'/danh-muc/bieu-mau')).data;assert.equal(forms.items[0].formVersionId,'2');assert.deepEqual(forms.allowedActions,[]);
 const body={roundCode:'NEW_ROUND',title:'Đợt mới',semesterId:'1931',formVersionId:'2',schedule:{selfStartsAt:iso(now()+day),commonSelfDeadline:iso(now()+2*day),classStartsAt:iso(now()+2*day),classDeadline:iso(now()+4*day)}};
 await assert.rejects(command(c,'/dot',body),error(409,'DRL_SEMESTER_ROUND_IN_PROGRESS'));
 const made=await command(c,'/dot',{...body,semesterId:'1930'});assert.equal(made.status,201);assert.equal(made.data.status,'CREATED');assert.equal(made.data.formVersionId,'2');assert.equal(made.data.semesterId,'1930');
 await assert.rejects(command(c,'/dot/'+made.data.roundId+'/lich',{...made.data.schedule,semesterId:'1933',reason:'Thử đổi học kỳ đã ghim'},made.headers.etag,'00000000-0000-4000-8000-000000000002','PATCH'),error(409,'DRL_ROUND_CHANGE_FORBIDDEN'));
 const roundOnly=auth.state.grants.find(g=>g.userId==='102'&&g.moduleCode==='DRL');roundOnly.deniedPermissionCodes.push('drl.config.manage');const other=new MockApiClient('102',{},auth,undefined,backend);
 assert.equal((await req(other,'/danh-muc/bieu-mau')).data.items.length,1);await assert.rejects(req(other,'/bieu-mau'),e=>e.problem.status===403);
});
test('Lịch tuần tự, khóa đúng mốc BatDauLop, giữ ghim và cấm sửa đợt công bố',async()=>{
 const {client:c,now,setNow}=fixture(),detail=await req(c,'/dot/11');assert.deepEqual(detail.data.editableScheduleFields,['classDeadline']);assert.ok(detail.data.schedule.allowedActions.includes('update'));
 const change={...detail.data.schedule,reason:'Điều chỉnh lịch theo kế hoạch'};
 for(const field of ['commonSelfDeadline','classStartsAt','selfStartsAt'])await assert.rejects(command(c,'/dot/11/lich',{...change,[field]:iso(Date.parse(change[field])+60000)},detail.headers.etag,key(),'PATCH'),error(409,'DRL_PERSONAL_DEADLINE_CONFLICT'));
 const later=await command(c,'/dot/11/lich',{...change,classDeadline:iso(now()+8*day)},detail.headers.etag,key(),'PATCH');assert.equal(later.data.schedule.classDeadline,iso(now()+8*day));
 const published=await req(c,'/dot/10');assert.deepEqual(published.data.allowedActions,[]);await assert.rejects(command(c,'/dot/10/lich',{...published.data.schedule,reason:'Không được sửa lịch sử'},published.headers.etag,key(),'PATCH'),error(409,'DRL_ROUND_CHANGE_FORBIDDEN'));
 const fresh=await req(c,'/dot/12');await assert.rejects(command(c,'/dot/12/lich',{...fresh.data.schedule,classStartsAt:fresh.data.schedule.commonSelfDeadline,classDeadline:fresh.data.schedule.commonSelfDeadline,reason:'Lịch không có khung LT'},fresh.headers.etag,key(),'PATCH'),error(400,'DRL_SCHEDULE_INVALID'));
 setNow(Date.parse(fresh.data.schedule.classStartsAt)-1);const before=await req(c,'/dot/12');assert.ok(before.data.editableScheduleFields.includes('commonSelfDeadline'));setNow(Date.parse(fresh.data.schedule.classStartsAt));const boundary=await req(c,'/dot/12');assert.deepEqual(boundary.data.editableScheduleFields,['classDeadline']);
});
test('HanGiaHanSV grant/update/revoke: GREATEST, reason/audit, If-Match riêng phiếu và khóa xác nhận/chốt lớp',async()=>{
 const {client:c,now}=fixture(),ballot=await req(c,'/dot/11/han-ca-nhan/1001');assert.equal(ballot.data.extendedSelfDeadline,null);assert.equal(ballot.data.effectiveSelfDeadline,ballot.data.commonSelfDeadline);assert.deepEqual(ballot.data.allowedActions,['grantDeadline']);
 const granted=await command(c,'/dot/11/han-ca-nhan/1001/cap-han',{extendedSelfDeadline:iso(now()+day),reason:'Bổ sung hạn theo đề nghị'},ballot.headers.etag);assert.equal(granted.data.extendedSelfDeadline,iso(now()+day));assert.equal(granted.data.effectiveSelfDeadline,iso(now()+day));assert.deepEqual(granted.data.allowedActions,['updateDeadline','revokeDeadline']);
 const other=await req(c,'/dot/11/han-ca-nhan/1002');await assert.rejects(command(c,'/dot/11/han-ca-nhan/1001/sua-han',{extendedSelfDeadline:iso(now()+2*day),reason:'Gia hạn từ validator cũ'},ballot.headers.etag),error(412,'ETAG_MISMATCH'));
 const updated=await command(c,'/dot/11/han-ca-nhan/1001/sua-han',{extendedSelfDeadline:iso(now()+2*day),reason:'Gia hạn thêm theo đề nghị'},granted.headers.etag);assert.equal(updated.data.deadlineHistory.length,2);assert.equal((await req(c,'/dot/11/han-ca-nhan/1002')).headers.etag,other.headers.etag);
 const revoked=await command(c,'/dot/11/han-ca-nhan/1001/huy-han',{extendedSelfDeadline:null,reason:'Hủy hạn riêng theo đề nghị'},updated.headers.etag);assert.equal(revoked.data.extendedSelfDeadline,null);assert.equal(revoked.data.effectiveSelfDeadline,revoked.data.commonSelfDeadline);assert.deepEqual(revoked.data.deadlineHistory.map(a=>a.action),['CAP_HAN_SV','SUA_HAN_SV','HUY_HAN_SV']);assert.ok(revoked.data.deadlineHistory.every(a=>a.actorUserId==='102'));
 for(const id of ['1003','1004']){const row=await req(c,'/dot/11/han-ca-nhan/'+id);assert.deepEqual(row.data.allowedActions,[]);await assert.rejects(command(c,'/dot/11/han-ca-nhan/'+id+'/cap-han',{extendedSelfDeadline:iso(now()+day),reason:'Thử mở lại phiếu đã khóa'},row.headers.etag),error(409,'DRL_PERSONAL_DEADLINE_CONFLICT'));}
 const latest=await req(c,'/dot/11/han-ca-nhan/1001');for(const deadline of [iso(now()),iso(now()-4*day),iso(now()+8*day)])await assert.rejects(command(c,'/dot/11/han-ca-nhan/1001/cap-han',{extendedSelfDeadline:deadline,reason:'Kiểm tra biên hạn cá nhân'},latest.headers.etag),error(409,'DRL_PERSONAL_DEADLINE_CONFLICT'));
 await assert.rejects(command(c,'/dot/11/han-ca-nhan/1001/cap-han',{extendedSelfDeadline:iso(now()+day),reason:'   abc   '},latest.headers.etag),e=>e.problem.errors?.some(x=>x.field==='reason'));
});
test('Lịch không được cắt hạn riêng hiệu lực hoặc nuốt hạn bởi hạn chung; giới hạn GREATEST dùng giờ server sau chờ khóa',async()=>{
 const {client:c,now,setNow}=fixture();let round=await req(c,'/dot/11');await assert.rejects(command(c,'/dot/11/lich',{...round.data.schedule,classDeadline:iso(now()+day),reason:'Không được cắt hạn riêng'},round.headers.etag,key(),'PATCH'),error(409,'DRL_PERSONAL_DEADLINE_CONFLICT'));
 const origin=now();setNow(origin-5*day);round=await req(c,'/dot/11');await assert.rejects(command(c,'/dot/11/lich',{...round.data.schedule,commonSelfDeadline:iso(origin+3*day),classStartsAt:iso(origin+4*day),reason:'Không được nuốt hạn riêng'},round.headers.etag,key(),'PATCH'),error(409,'DRL_PERSONAL_DEADLINE_CONFLICT'));
 const b=await req(c,'/dot/11/han-ca-nhan/1001');await assert.rejects(command(c,'/dot/11/han-ca-nhan/1001/cap-han',{extendedSelfDeadline:b.data.commonSelfDeadline,reason:'Hạn mới phải lớn hơn hạn chung'},b.headers.etag),error(409,'DRL_PERSONAL_DEADLINE_CONFLICT'));
});
test('dev.cba DENY round.manage bị403 ngay nhưng vẫn quản trị biểu mẫu; dev.ctsv đủ quyền, admin không mượn nghiệp vụ',async()=>{
 const {auth,backend}=fixture(),cba=new MockApiClient('101',{},auth,undefined,backend),ctsv=new MockApiClient('102',{},auth,undefined,backend),admin=new MockApiClient('100',{},auth,undefined,backend);
 assert.equal((await req(cba,'/bieu-mau')).status,200);await assert.rejects(req(cba,'/dot'),e=>e.problem.status===403&&e.problem.authzAction==='RELOAD_CAPABILITIES');assert.equal((await req(ctsv,'/dot')).data.items.length,3);
 for(const path of ['/bieu-mau','/dot','/danh-muc/bieu-mau'])await assert.rejects(req(admin,path),e=>e.problem.status===403);
 auth.state.permissions.get('drl.round.manage').active=false;await assert.rejects(req(ctsv,'/dot/11/han-ca-nhan'),e=>e.problem.errorCode==='FEATURE_DISABLED_BY_KILLSWITCH'&&e.problem.authzAction==='RELOAD_CAPABILITIES');
});

import { readFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
function csv(text){const lines=text.replace(/^\uFEFF/,'').trimEnd().split(/\r?\n/);const parse=line=>{const cells=[];let field='',quoted=false;for(let i=0;i<line.length;i++){const c=line[i];if(c==='"'){if(quoted&&line[i+1]==='"'){field+='"';i++;}else quoted=!quoted;}else if(c===','&&!quoted){cells.push(field);field='';}else field+=c;}cells.push(field);return cells;};const headers=parse(lines.shift());return lines.map(line=>Object.fromEntries(parse(line).map((value,i)=>[headers[i],value])));}
test('Seed khớp byte manifest bốn CSV và nguyên nội dung52 dòng/ID cha; không nhập sai hoặc rút gọn hướng dẫn',async()=>{
 const raw={};for(const [name,meta]of Object.entries(reference.sourceFiles)){const bytes=await readFile(new URL('../../docs/database/DuLieuMau_DRL/DRL/'+name,import.meta.url));assert.equal(bytes.length,meta.bytes);assert.equal(createHash('sha256').update(bytes).digest('hex'),meta.sha256);raw[name]=csv(bytes.toString('utf8'));}
 const c=new MockApiClient('102'),form=(await req(c,'/bieu-mau/2')).data;assert.equal(form.title,raw['RLBieuMau.csv'][0].TenBieuMau);assert.equal(form.instructions,raw['RLBieuMau.csv'][0].HuongDanChung);
 assert.deepEqual(form.groups.flatMap(g=>g.criteria.map(r=>({ID:r.criterionId,NhomTieuChiID:g.groupId,MaNoiDung:r.code,LoaiDong:r.lineType==='SCORE'?'0':'1',TieuChiChaID:r.parentCriterionId??'',NoiDung:r.content,ThuTu:String(r.order),MucLuc:r.outline??'',DiemToiDa:r.maxScore??''}))),raw['RLBieuMauCT.csv']);
 assert.deepEqual(form.ratings.map(r=>[r.minimumScore,r.label]),raw['RLXepLoai.csv'].map(r=>[r.DiemToiThieu,r.TenXepLoai]));
});
test('Hai lệnh điều chỉnh đồng thời sinh MAX+1 duy nhất; hai nguồn dùng chung key khácpath bị409',async()=>{
 const {client:c}=fixture(),source=await req(c,'/bieu-mau/2'),payload=draft({baseFormVersionId:'2'});
 const versions=await Promise.all([command(c,'/bieu-mau/2/dieu-chinh',payload,source.headers.etag),command(c,'/bieu-mau/2/dieu-chinh',{...payload,title:'Nhánh đồng thời'},source.headers.etag)]);assert.deepEqual(versions.map(r=>r.data.formVersion).sort(),[2,3]);assert.notEqual(versions[0].data.formVersionId,versions[1].data.formVersionId);
 const b1=await req(c,'/dot/11/han-ca-nhan/1001'),b2=await req(c,'/dot/11/han-ca-nhan/1007'),id=key(),body={extendedSelfDeadline:iso(Date.parse('2026-12-03T03:00:00Z')),reason:'Cấp hạn theo đề nghị hợp lệ'};
 await command(c,'/dot/11/han-ca-nhan/1001/cap-han',body,b1.headers.etag,id);await assert.rejects(command(c,'/dot/11/han-ca-nhan/1007/cap-han',body,b2.headers.etag,id),error(409,'IDEMPOTENCY_KEY_REUSED'));assert.equal((await req(c,'/dot/11/han-ca-nhan/1007')).data.extendedSelfDeadline,null);
});
test('Đổi lịch tranh chấp với cấp hạn được tuần tự hóa: không commit lịch cắt hạn mới và không lọt validator phụ thuộc cũ',async()=>{
 const {client:c,now,setNow}=fixture(),origin=now();setNow(origin-5*day);const r=await req(c,'/dot/11'),b=await req(c,'/dot/11/han-ca-nhan/1001');
 const outcomes=await Promise.allSettled([command(c,'/dot/11/lich',{...r.data.schedule,classDeadline:iso(origin+4*day),reason:'Rút ngắn lịch trước khung LT'},r.headers.etag,key(),'PATCH'),command(c,'/dot/11/han-ca-nhan/1001/cap-han',{extendedSelfDeadline:iso(origin+5*day),reason:'Cấp hạn trước khi mở khung LT'},b.headers.etag)]);
 assert.equal(outcomes.filter(x=>x.status==='fulfilled').length,1);const failed=outcomes.find(x=>x.status==='rejected').reason;assert.ok([409,412].includes(failed.problem.status));
 const final=(await req(c,'/dot/11/han-ca-nhan/1001')).data;assert.ok(!final.extendedSelfDeadline||Date.parse(final.extendedSelfDeadline)<=Date.parse(final.classDeadline));
});
test('Request cây sai kiểu/dòng null trả400 ProblemDetail có vị trí, không ném TypeError và không để lại mẫu',async()=>{
 const {client:c}=fixture();for(const mutate of [d=>d.groups[0].criteria[0].code=42,d=>d.groups[0].criteria[0]=null]){const bad=draft({formCode:'MALFORMED'});mutate(bad);await assert.rejects(command(c,'/bieu-mau',bad),e=>e.problem?.status===400&&e.problem.errorCode==='DRL_FORM_TREE_INVALID'&&e.problem.errors.length>0);}
 assert.equal((await req(c,'/bieu-mau')).data.page.totalElements,1);
});
test('Biên HanGiaHanSV bằng đúng KetThucLop hợp lệ, replay sau hết hạn giữ biên nhận và reason501 bị từ chối',async()=>{
 const {client:c,now,setNow}=fixture(),b=await req(c,'/dot/11/han-ca-nhan/1001'),idem=key(),body={extendedSelfDeadline:b.data.classDeadline,reason:'Cấp sát mốc kết thúc khung LT'};
 const first=await command(c,'/dot/11/han-ca-nhan/1001/cap-han',body,b.headers.etag,idem);assert.equal(first.data.effectiveSelfDeadline,b.data.classDeadline);
 setNow(now()+10*day);const replay=await command(c,'/dot/11/han-ca-nhan/1001/cap-han',body,'"old"',idem);assert.deepEqual(replay.data,first.data);assert.equal(replay.headers['idempotency-replayed'],'true');
 const current=await req(c,'/dot/11/han-ca-nhan/1001');await assert.rejects(command(c,'/dot/11/han-ca-nhan/1001/huy-han',{extendedSelfDeadline:null,reason:'x'.repeat(501)},current.headers.etag),e=>e.problem.status===400&&e.problem.errors.some(x=>x.field==='reason'));assert.equal((await req(c,'/dot/11/han-ca-nhan/1001')).data.deadlineHistory.length,1);
});
