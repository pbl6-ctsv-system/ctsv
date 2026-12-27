import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/features/hocbong/api/grouped-rounds.ts';

const rev='A'.repeat(43),tag='"grouped-v1"';
export const semester={id:'9007199254740993',code:'9710',name:'Kỳ thực hành',academicYear:'2097-2098',semesterOrder:1,startDate:'2097-08-01',endDate:null,selectable:true,unavailableReason:null};
export const group={cohortId:'101',cohortCode:'K97',admissionYear:2097,facultyId:'201',facultyCode:'F',facultyName:'Khoa thực hành',nationalMajorId:'301',nationalMajorCode:'N',nationalMajorName:'Ngành quốc gia',groupId:'401',groupName:'Nhóm thực hành',membershipRevision:1,currentMembershipRevision:1,membershipChanged:false,deleted:false,programmes:[{id:'501',code:'A',name:'CTĐT A',programType:'CN',startSemesterId:semester.id,startSemesterCode:'9710'},{id:'502',code:'B',name:'CTĐT B',programType:'KS',startSemesterId:semester.id,startSemesterCode:'9710'}]};
export const scope={id:'601',revision:1,mode:'groups',catalogRevision:rev,membershipRevision:rev,groups:[group]};
export const round={id:'701',inputModel:'GROUPED',semester,number:1,name:'Đợt thực hành',status:'draft',createdBy:'801',ruleVersionId:'901',applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC',inputRevision:1,scope};
const command={semesterId:semester.id,catalogRevision:rev,scope:{mode:'groups',groups:[{groupId:'401',membershipRevision:1}]},ruleVersionId:'901',applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'};
export const context={round,roundEtag:tag,scope};
export const check={context,sourceRevision:rev,canUseData:true,studentCount:2,notAssessedCount:1,courseCount:2,tuitionTotal:'30000000.123456789',errorCount:0,errors:[],students:[{studentId:'1001',mssv:'SYN-A',fullName:'Sinh viên A',programmeId:'501',cohortId:'101',groupId:'401',academicAverage:'8.5',conductScore:'90',graduationEligible:null,tuition:'10000000.123456789',courseCount:2,notAssessedReason:null},{studentId:'1002',mssv:'SYN-B',fullName:'Sinh viên B',programmeId:'502',cohortId:'101',groupId:'401',academicAverage:null,conductScore:null,graduationEligible:null,tuition:'20000000',courseCount:0,notAssessedReason:'Không xét: chưa có điểm trung bình học bổng'}],page:0,size:20,totalElements:2};
const fixture=(body,status=200,headers={ETag:tag})=>{const calls=[];return {calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body,{status,headers});}}};};
test('HSI07-API01 canonical semester IDs never become source/HB IDs',async()=>{
 const f=fixture({items:[semester],page:0,size:20,totalElements:1});
 assert.deepEqual((await api.listSemesters(f.client,{})).items,[semester]);assert.match(f.calls[0].path,/\/hoc-ky\?/);assert.doesNotMatch(f.calls[0].path,/nguon/);
 await assert.rejects(()=>api.listSemesters(fixture({items:[{...semester,id:12}],page:0,size:20,totalElements:1}).client,{}));
});
test('HSI07-API02 complete catalogue carries whole groups, unavailable entries and stable pagination',async()=>{
 const f=fixture({catalogRevision:rev,items:[{group,selectable:true,unavailableReason:null}],page:0,size:100,totalElements:1});
 const result=await api.loadGroupCatalog(f.client,semester.id);assert.equal(result.items[0].group.programmes.length,2);assert.equal(f.calls[0].options.headers.Accept,api.GROUP_MEDIA);
 assert.equal(new URL(f.calls[0].path,'https://fixture.invalid').searchParams.get('semesterId'),semester.id);
 const bad=fixture({formatVersion:3,catalogRevision:rev,items:[],page:0,size:100,totalElements:0});await assert.rejects(()=>api.loadGroupCatalog(bad.client,semester.id));
});
test('HB-PERF-06 restricts scope requests to saved IDs or the chosen cohort and faculty',async()=>{
 for(const [filter,expected] of [[{groupIds:['401','9007199254740993']},{groupIds:'401,9007199254740993'}],[{cohortId:'11',facultyId:'12'},{cohortId:'11',facultyId:'12'}]]){
  const f=fixture({catalogRevision:rev,items:[],page:0,size:100,totalElements:0});
  await api.loadGroupCatalog(f.client,semester.id,undefined,undefined,filter);
  const query=new URL(f.calls[0].path,'https://fixture.invalid').searchParams;
  for(const [key,value] of Object.entries(expected))assert.equal(query.get(key),value);
 }
});
test('HB-PERF-13 requests only the next group page when the user asks for more',async()=>{
 const f=fixture({catalogRevision:rev,items:[{group,selectable:true,unavailableReason:null}],page:1,size:100,totalElements:101});
 const result=await api.loadGroupCatalog(f.client,semester.id,undefined,undefined,{cohortId:'11',facultyId:'12',page:1});
 assert.equal(result.more,false);assert.equal(f.calls.length,1);
 assert.equal(new URL(f.calls[0].path,'https://fixture.invalid').searchParams.get('page'),'1');
});
test('HSI07-API03 create whitelist, explicit options and all-programme group identity',async()=>{
 const f=fixture(round,201,{ETag:tag,'Idempotency-Replayed':'false'});await api.createGroupedRound(f.client,command,'a6700000-1202-4200-8200-000000000001');
 assert.deepEqual(JSON.parse(f.calls[0].options.body),command);
 for(const field of ['ruleVersionId','applyGraduationEligibility','programTypeFilter']){const b={...command};delete b[field];const x=fixture(round);await assert.rejects(()=>api.createGroupedRound(x.client,b,'a6700000-1202-4200-8200-000000000001'));assert.equal(x.calls.length,0);}
 const x=fixture(round);await assert.rejects(()=>api.createGroupedRound(x.client,{...command,scope:{mode:'all'}},'a6700000-1202-4200-8200-000000000001'));assert.equal(x.calls.length,0);
});
test('HSI07-API04 live check uses roundEtag, preserves NULL and exact tuition strings',async()=>{
 const f=fixture(check,200,{ETag:'"context-not-round"'});const data=await api.checkStudentData(f.client,'701',tag,{});
 assert.equal(f.calls[0].options.headers['If-Match'],tag);assert.equal(f.calls[0].options.headers.Accept,api.GROUP_MEDIA);
 assert.equal(data.tuitionTotal,'30000000.123456789');assert.equal(data.students[1].academicAverage,null);assert.equal(data.notAssessedCount,1);
 const malformed={...check,tuitionTotal:30000000};await assert.rejects(()=>api.checkStudentData(fixture(malformed).client,'701',tag,{}));
 await assert.rejects(()=>api.checkStudentData(fixture({...check,context:{...context,roundEtag:'"other"'}}).client,'701',tag,{}));
});
test('HSI07-API05 summary counts do not shrink to filtered page; duplicate/inconsistent rows rejected',async()=>{
 const f=fixture({...check,students:[check.students[1]],totalElements:1});const data=await api.checkStudentData(f.client,'701',tag,{notAssessed:true});assert.equal(data.studentCount,2);assert.equal(data.tuitionTotal,check.tuitionTotal);
 assert.equal(new URL(f.calls[0].path,'https://fixture.invalid').searchParams.get('notAssessed'),'true');
 await assert.rejects(()=>api.checkStudentData(fixture({...check,students:[check.students[0],check.students[0]]}).client,'701',tag,{}));
});
test('HSI07-API06 readback validates identity, ETag, scope format and update configuration',async()=>{
 assert.deepEqual((await api.readGroupedRound(fixture(round).client,'701')).round,round);
 for(const body of [{...round,id:'702'},{...round,scope:{...scope,formatVersion:3}}])await assert.rejects(()=>api.readGroupedRound(fixture(body).client,'701'));
 const {semesterId:_,...update}=command;const f=fixture(round);await api.updateGroupedRound(f.client,'701',update,tag);assert.equal(f.calls[0].options.headers['If-Match'],tag);
 await assert.rejects(()=>api.updateGroupedRound(fixture({...round,applyGraduationEligibility:true}).client,'701',update,tag));
});
test('HSI07-API07 catalogue reads past first page and rejects a changing revision',async()=>{
 const items=Array.from({length:101},(_,i)=>({group:{...group,groupId:String(2000+i)},selectable:true,unavailableReason:null}));let count=0;
 const client={request:async path=>{count++;const p=Number(new URL(path,'https://fixture.invalid').searchParams.get('page'));return Response.json({catalogRevision:rev,items:items.slice(p*100,(p+1)*100),page:p,size:100,totalElements:101});}};
 assert.equal((await api.loadGroupCatalog(client,semester.id,'701')).items.length,101);assert.equal(count,2);
 const changing={request:async path=>{const p=Number(new URL(path,'https://fixture.invalid').searchParams.get('page'));return Response.json({catalogRevision:p?'B'.repeat(42)+'A':rev,items:items.slice(p*100,(p+1)*100),page:p,size:100,totalElements:101});}};
 await assert.rejects(()=>api.loadGroupCatalog(changing,semester.id),/đã thay đổi/);
});
test('HSI07-API08 unavailable group stays visible without becoming selectable',async()=>{
 const unavailable={group:{...group,facultyId:null,facultyCode:null,facultyName:null,programmes:[]},selectable:false,unavailableReason:'FACULTY_MAPPING_MISSING'};
 const f=fixture({catalogRevision:rev,items:[unavailable],page:0,size:100,totalElements:1});assert.deepEqual((await api.loadGroupCatalog(f.client,semester.id)).items,[unavailable]);
 await assert.rejects(()=>api.loadGroupCatalog(fixture({catalogRevision:rev,items:[{...unavailable,selectable:true,unavailableReason:null}],page:0,size:100,totalElements:1}).client,semester.id));
});
test('HSI07-API09 legacy HB semester remains distinct; only canonical scope4 can reselect',async()=>{
 const r={id:'701',number:1,name:'Lịch sử',status:'draft',semester:{id:'7'},ruleVersionId:null,applyGraduationEligibility:null,programTypeFilter:null};
 const body={id:'701',inputModel:'LEGACY',legacyFoundation:{id:'701',inputModel:'LEGACY',semester:{...semester,id:'21'},legacyRound:r,legacyScope:{formatVersion:3,groups:[{programName:'CTĐT lịch sử'}]}}};
 const view=await api.readGroupedRound(fixture(body).client,'701');assert.equal(view.round.semester.id,'21');assert.equal(view.round.upgradeable,false);assert.equal(body.legacyFoundation.legacyRound.semester.id,'7');assert.equal(view.round.groups[0].label,'CTĐT lịch sử');
 const canonical={id:'701',inputModel:'LEGACY',legacyFoundation:{...round,inputModel:'FOUNDATION',scope:{...scope,formatVersion:4,groups:[{programName:'CTĐT cũ'}]}}};
 assert.equal((await api.readGroupedRound(fixture(canonical).client,'701')).round.upgradeable,true);
});
test('HSI07-API10 duplicate group or a programme subset never reaches the writer',async()=>{
 for(const groups of [[command.scope.groups[0],command.scope.groups[0]],[{...command.scope.groups[0],programmeIds:['501']}],[]]){const f=fixture(round);await assert.rejects(()=>api.createGroupedRound(f.client,{...command,scope:{mode:'groups',groups}},'a6700000-1202-4200-8200-000000000001'));assert.equal(f.calls.length,0);}
});
test('HSI07-API11 a rejected or unknown response never triggers an automatic second write',async()=>{
 let calls=0;const unavailable={request:async()=>{calls++;throw new Error('network unavailable');}};
 await assert.rejects(()=>api.createGroupedRound(unavailable,command,'a6700000-1202-4200-8200-000000000001'));assert.equal(calls,1);
 const bad=fixture({...round,scope:{...scope,groups:[{...group,groupId:'402'}]}},201,{ETag:tag,'Idempotency-Replayed':'false'});
 await assert.rejects(()=>api.createGroupedRound(bad.client,command,'a6700000-1202-4200-8200-000000000001'));assert.equal(bad.calls.length,1);
});


test('HB-LIST-API12 list accepts semester/paging and rejects removed options before issuing HTTP',async()=>{
 const f=fixture({items:[{id:round.id,semesterId:semester.id,number:round.number,name:round.name,status:round.status,inputModel:'GROUPED'}],page:1,size:20,totalElements:21});
 await api.listGroupedRounds(f.client,semester.id,{page:1,size:20});const q=new URL(f.calls[0].path,'https://fixture.invalid').searchParams;
 assert.equal(q.get('semesterId'),semester.id);assert.equal(q.get('page'),'1');assert.equal(q.get('size'),'20');assert(!q.has('number'));
 await assert.rejects(()=>api.listGroupedRounds(f.client,semester.id,{number:1}));assert.equal(f.calls.length,1);
});

test('HB-LIST-RECENT global list omits semester and preserves server order, paging and bigint IDs',async()=>{
 const items=Array.from({length:10},(_,i)=>({id:String(9007199254741009n-BigInt(i)),semesterId:i%2?'21':semester.id,number:12-i,name:'Đợt '+i,status:'draft',inputModel:'GROUPED'}));
 const f=fixture({items,page:1,size:10,totalElements:25});
 const result=await api.listGroupedRounds(f.client,null,{page:1,size:10});
 assert.deepEqual(result.items,items);
 assert.deepEqual(Object.fromEntries(new URL(f.calls[0].path,'https://fixture.invalid').searchParams),{page:'1',size:'10'});
});

test('HB-LIST-RECENT filtered response and pagination are validated before use',async()=>{
 const item={id:round.id,semesterId:'21',number:1,name:'Đợt',status:'draft',inputModel:'GROUPED'};
 await assert.rejects(()=>api.listGroupedRounds(fixture({items:[item],page:0,size:10,totalElements:1}).client,semester.id,{size:10}));
 const f=fixture({items:[],page:0,size:10,totalElements:0});
 for(const options of [{size:0},{size:101},{page:10001,size:10},{number:1}])await assert.rejects(()=>api.listGroupedRounds(f.client,null,options));
 for(const id of ['',undefined,'01'])await assert.rejects(()=>api.listGroupedRounds(f.client,id,{size:10}));
 assert.equal(f.calls.length,0);
});

test('manual default returns no chosen semester and keeps NULL date metadata',async()=>{
 const f=fixture({semester:null,reason:'MANUAL_SELECTION_REQUIRED'});
 assert.equal(await api.defaultSemester(f.client),null);
 const nullDates={...semester,startDate:null,endDate:null};
 const read=await api.readSemester(fixture(nullDates).client,semester.id);
 assert.equal(read.selectable,true);assert.equal(read.startDate,null);
});

test('manual-default reason stays a string whitelist',async()=>{
 for(const reason of [['MANUAL_SELECTION_REQUIRED'],{},123,null,'unknown']){
  await assert.rejects(()=>api.defaultSemester(fixture({semester:null,reason}).client));
 }
});
