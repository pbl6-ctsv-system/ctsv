import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/features/hocbong/api/rounds.ts';

const revision='A'.repeat(43),sourceSemesterId='9007199254740993';
const programme={nationalMajorId:'201',nationalMajorCode:'7480201',nationalMajorName:'Công nghệ thông tin',programId:'9007199254740995',programCode:'IT25',programName:'Công nghệ thông tin 2025',programType:'CN',startSemesterId:'99',startSemesterCode:'2510'};
const page={formatVersion:3,catalogRevision:revision,items:[programme],page:0,size:20,totalElements:1};
const root={id:'1001',sourceSemesterId,number:1,name:'Đợt thực hành',status:'draft',createdBy:'301',semester:{id:'501',academicYear:'2025-2026',semesterOrder:2,startDate:'2026-01-16',endDate:null,status:'draft'},opensAt:null,closedAt:null,tuitionSnapshotAt:null,ruleVersionId:'301',applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC',inputRevision:1};
const key='32e4cf9a-14cc-4c1a-8a3b-298da9278f7e';
const command={sourceSemesterId,catalogRevision:revision,scope:{mode:'groups',groups:[{nationalMajorId:programme.nationalMajorId,programId:programme.programId}]},ruleVersionId:'301',applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'};
const fixture=(body,status=200,headers={})=>{const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body,{status,headers});}}};};

test('HB04-061 delta0.5: metadata catalogue3 needs no cohort/count and sends national major/program filters',async()=>{
 const f=fixture(page);
 assert.deepEqual(await api.listScopeCatalog(f.client,{sourceSemesterId,nationalMajorId:'201',programId:programme.programId}),page);
 const q=new URL(f.calls[0].path,'https://fixture.invalid').searchParams;
 assert.equal(q.get('nationalMajorId'),'201');assert.equal(q.get('programId'),programme.programId);assert.equal(q.has('cohortId'),false);assert.equal(q.has('majorId'),false);
});
test('HB04-061: catalogue rejects wrong format/unresolved start/duplicate programme without inventing count',async()=>{
 for(const body of [{...page,formatVersion:2},{...page,items:[{...programme,startSemesterCode:null}]},{...page,items:[{...programme,programId:123}]},{...page,items:[programme,{...programme,nationalMajorId:'202'}],totalElements:2}])await assert.rejects(()=>api.listScopeCatalog(fixture(body).client,{sourceSemesterId}));
});
test('HB04-062: full create transmits explicit rule and choices, accepts new root fields',async()=>{
 const f=fixture(root,201,{ETag:'"new"','Idempotency-Replayed':'false'});
 const result=await api.createRound(f.client,command,key);
 assert.deepEqual(JSON.parse(f.calls[0].options.body),command);assert.deepEqual(result.round,root);assert.equal(result.etag,'"new"');
});
test('HB04-062: missing configuration never gets a default or reaches a write',async()=>{
 for(const name of ['ruleVersionId','applyGraduationEligibility','programTypeFilter']){const c={...command};delete c[name];const f=fixture(root);await assert.rejects(()=>api.createRound(f.client,c,key));assert.equal(f.calls.length,0);}
});
test('HB04-062: fresh create/update cannot confirm incomplete or different saved configuration',async()=>{
 for(const body of [{...root,applyGraduationEligibility:null,programTypeFilter:null,inputRevision:0},{...root,ruleVersionId:'302'},{...root,programTypeFilter:'CN'},{...root,applyGraduationEligibility:true}]){
  await assert.rejects(()=>api.createRound(fixture(body,201,{ETag:'"v1"','Idempotency-Replayed':'false'}).client,command,key));
  const {sourceSemesterId:_,...update}=command;
  await assert.rejects(()=>api.updateRound(fixture(body,200,{ETag:'"v1"'}).client,'1001',update,'"v0"'));
 }
});
test('HB04-061: saved scope3 retains membership/count; legacy1/2 remain distinct history',async()=>{
 const common={id:'401',revision:1,mode:'groups',catalogRevision:revision,createdAt:'2026-11-30T03:00:00Z',createdBy:'301'};
 const scopes=[{...common,formatVersion:3,membershipRevision:revision,groups:[{...programme,studentCount:3}]},{...common,formatVersion:1,groups:[{cohortId:'101',cohortCode:'K25',majorId:'201',majorCode:'OLD',majorName:'Ngành nội bộ cũ',studentCount:7}]},{...common,formatVersion:2,groups:[{cohortId:'101',cohortCode:'K25',nationalMajorId:'201',nationalMajorCode:'7480201',nationalMajorName:'Ngành quốc gia',programId:'202',programCode:'P',programName:'CTĐT cũ',programType:null,studentCount:8}]}];
 for(const scope of scopes){const body={roundId:'1001',roundEtag:'"one"',scope};assert.deepEqual(await api.readRoundScope(fixture(body).client,'1001'),body);}
});
