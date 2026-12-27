import test from 'node:test';
import assert from 'node:assert/strict';
import {parseWorkspace,parseSnapshot,parseManagedPage,parseScholarshipPage,validateResult,storePending,readPending,clearPending} from '../src/features/hocbong/sponsorship/supplements/supplement-model.mjs';
import {createHocBongClient} from '../src/features/hocbong/api/authz-client.mjs';
const form={id:'2',kind:'TAI_TRO_HO_SO',name:'Hồ sơ',version:1,definitionJson:JSON.stringify({schemaVersion:1,fields:[{code:'name',label:'Họ tên',type:'TEXT',required:true,help:'',options:[]}]}),rulesJson:JSON.stringify({schemaVersion:1,fields:{name:{maxLength:200}}})};
const app={id:'77',noticeId:'4',studentId:'501',title:'HB ABC',status:'DA_NOP',submittedAt:'2026-12-25T00:00:00Z',withdrawnAt:null,reason:null,formId:'2',form,answers:{name:'A'},profile:{studentId:'501',mssv:'10223001',fullName:'A',className:'23T',facultyName:'CNTT'},basis:{awardAmount:'7000000'},files:[],canWithdraw:true,etag:'"hbttapp_AAAAAAAAAAI"'};
const workspace=()=>({application:structuredClone(app),requests:[{id:'100',baseSubmissionId:'88',content:'CCCD',deadline:'2026-12-30T00:00:00Z',requestedAt:'2026-12-25T01:00:00Z',status:'CHO_BO_SUNG',respondedAt:null,canRespond:true}],submissions:[{id:'88',number:1,requestId:null,submittedAt:app.submittedAt}],canRequest:false});
test('student workspace returns detail and history without fetching file contents',async()=>{
 const {getWorkspace}=await import('../src/features/hocbong/sponsorship/supplements/api.ts');
 const paths=[];
 const result=await getWorkspace({request:async path=>{
  paths.push(path);return Response.json(workspace(),{headers:{ETag:app.etag}});
 }},app.id,false);
 assert.equal(paths.length,1);
 assert.ok(paths[0].endsWith('/ho-so/77/bo-sung'));
 assert.equal(result.application.id,app.id);
 assert.equal(result.submissions.length,1);
});
const owner='test-account',key='9e4286cd-b2d5-4b27-9d46-e3b48f3ec7f4',before='"hbttapp_AAAAAAAAAAE"';
const pending=()=>({owner,key,targetId:'77',operation:'request',etag:before,body:{content:'CCCD',deadline:'2026-12-30T00:00:00Z'}});
const storage=()=>{const data=new Map();return {getItem:k=>data.get(k)??null,setItem:(k,v)=>data.set(k,v),removeItem:k=>data.delete(k)};};
test('workspace pins application, base snapshot and request state',()=>{assert.equal(parseWorkspace(workspace(),'77',app.etag).requests[0].id,'100');assert.throws(()=>parseWorkspace(workspace(),'78'));const w=workspace();w.requests[0].baseSubmissionId='90';assert.throws(()=>parseWorkspace(w,'77'));});
test('history is continuous and response points to a real immutable request',()=>{const w=workspace();w.submissions.unshift({id:'89',number:2,requestId:'100',submittedAt:'2026-12-26T00:00:00Z'});w.requests[0].status='DA_BO_SUNG';w.requests[0].respondedAt='2026-12-26T00:00:00Z';w.requests[0].canRespond=false;assert.equal(parseWorkspace(w,'77').submissions.length,2);w.submissions[0].requestId='101';assert.throws(()=>parseWorkspace(w,'77'));});
test('snapshot cannot silently substitute another student/form/submission',()=>{const w=workspace(),s=w.submissions[0],v={...s,form,answers:app.answers,profile:app.profile,basis:app.basis,files:[]};assert.equal(parseSnapshot(v,s,w).number,1);assert.throws(()=>parseSnapshot({...v,number:2},s,w));assert.throws(()=>parseSnapshot({...v,profile:{...app.profile,studentId:'502'}},s,w));});
test('request receipt validates body and new CAS version',()=>{assert.equal(validateResult(workspace(),pending()).requests[0].content,'CCCD');assert.throws(()=>validateResult(workspace(),{...pending(),body:{content:'different',deadline:'2026-12-30T00:00:00Z'}}));assert.throws(()=>validateResult(workspace(),{...pending(),etag:app.etag}));});
test('supplement receipt validates exact full answer snapshot and files',()=>{const w=workspace();w.requests[0]={...w.requests[0],status:'DA_BO_SUNG',respondedAt:'2026-12-26T00:00:00Z',canRespond:false};w.submissions.unshift({id:'89',number:2,requestId:'100',submittedAt:'2026-12-26T00:00:00Z'});const p={...pending(),operation:'supplement',requestId:'100',body:{formId:'2',answers:{name:'A'},files:[]}};assert.equal(validateResult(w,p).submissions.length,2);assert.throws(()=>validateResult(w,{...p,requestId:'101'}));assert.throws(()=>validateResult(w,{...p,body:{...p.body,answers:{name:'B'}}}));});
test('pending recovery is owner/root isolated and exact payload survives storage',()=>{const s=storage(),p=pending();storePending(s,p);assert.deepEqual(readPending(s,owner,'77'),p);assert.equal(readPending(s,'another','77'),null);assert.equal(readPending(s,owner,'78'),null);clearPending(s,owner,'77');assert.equal(readPending(s,owner,'77'),null);});
test('cannot send before reliable recovery storage or recover upload without draft/hash',()=>{assert.throws(()=>storePending({setItem(){},getItem(){return null;}},pending()));assert.throws(()=>storePending(storage(),{...pending(),operation:'upload',requestId:'100',fieldCode:'proof',fileMeta:{name:'proof.pdf',size:3,sha256:'a'.repeat(64)}}));});
test('CV list uses snapshot profile and bounded page',()=>{const v={items:[{application:app,profile:app.profile}],page:0,size:20,totalElements:1};assert.equal(parseManagedPage(v,0).items[0].profile.className,'23T');assert.throws(()=>parseManagedPage(v,1));assert.throws(()=>parseManagedPage({...v,size:51},0));});
test('canonical management/personal routes retain scopes through common transport',async()=>{const seen=[],transport={apiJson:async(c,p,o)=>{seen.push(p);return {status:200,data:{},etag:null,idempotencyReplayed:null};},downloadBlob:async()=>{}};const m=createHocBongClient({},transport),s=createHocBongClient({},transport,{student:true});await m.request('/api/ctsv/hoc-bong/quan-ly/tai-tro/ho-so/77/bo-sung');await s.request('/api/ctsv/hoc-bong/ca-nhan/tai-tro/ho-so/77/bo-sung');assert.match(seen[0],/quan-ly/);assert.match(seen[1],/ca-nhan/);await assert.rejects(()=>m.request(seen[1]));});

test('HB-PERF-13 scholarship selection requests one page and filters year independently',async()=>{
 const {listScholarships}=await import('../src/features/hocbong/sponsorship/supplements/api.ts');
 for(const year of ['', '2026-2027']){
  const paths=[];
  await listScholarships({request:async path=>{paths.push(path);return Response.json({items:[],page:1,size:50,totalElements:50});}},1,undefined,year);
  assert.equal(paths.length,1);
  const query=new URL(paths[0],'https://fixture.invalid').searchParams;
  assert.equal(query.get('academicYear'),year||null);assert.equal(query.get('page'),'1');
 }
});
test('scholarship filter catalogue retains notice IDs and years even with the same title',()=>{const v={items:[{id:'1',title:'NITORI',academicYear:'2026-2027'},{id:'2',title:'NITORI',academicYear:'2025-2026'}],page:0,size:50,totalElements:2};assert.deepEqual(parseScholarshipPage(v,0).items.map(x=>x.id),['1','2']);assert.throws(()=>parseScholarshipPage(v,1));assert.throws(()=>parseScholarshipPage({...v,items:[v.items[0],v.items[0]]},0));assert.throws(()=>parseScholarshipPage({...v,totalElements:1},0));});
test('scholarship catalogue rejects invalid IDs, names, years and unbounded pages',()=>{const v={items:[{id:'1',title:'NITORI',academicYear:'2026-2027'}],page:0,size:50,totalElements:1};for(const patch of [{id:'0'},{id:'9223372036854775808'},{title:''},{academicYear:'2026'}])assert.throws(()=>parseScholarshipPage({...v,items:[{...v.items[0],...patch}]},0));assert.throws(()=>parseScholarshipPage({...v,size:51},0));});
