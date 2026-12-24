import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/features/hocbong/api/runs.ts';
import {round} from './fixtures/hocbong-grouped.mjs';
import {rev,tag,runContext,command,run,ack,results,detail} from './fixtures/hocbong-runs.mjs';
const fake=(body,status=200,etag='"'+rev+'"')=>{const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body,{status,headers:{ETag:etag}});}}};};
test('HPTS amount basis is due while result.tuition remains paid and snapshot amounts survive',async()=>{
 const body={...detail,result:{...detail.result,tuition:'6000000',automaticAmount:'15000000'},amountBasis:{...detail.amountBasis,formula:'TUITION_DUE',tuition:'10000000',multiplier:'1.5',unrounded:'15000000',rounded:'15000000'}};
 const got=await api.readResult(fake(body).client,round.id,run.id,body.result.id,rev);
 assert.equal(got.result.tuition,'6000000');assert.equal(got.amountBasis.tuition,'10000000');assert.equal(got.result.automaticAmount,'15000000');
 const modern={...run,context:{...run.context,pipelineVersion:'KKHT-GROUPS-FULL-2'}};
 assert.deepEqual(await api.readRun(fake(modern).client,round.id,run.id),modern);
 await assert.rejects(()=>api.readResult(fake({...body,amountBasis:{...body.amountBasis,formula:'UNKNOWN'}}).client,round.id,run.id,body.result.id,rev));
});
test('HB053-A01 context is metadata only; canStart cannot hide blocking reasons',async()=>{
 const f=fake(runContext);assert.deepEqual(await api.readRunContext(f.client,round.id),runContext);assert.equal(f.calls.length,1);assert(f.calls[0].path.endsWith('/ngu-canh-chay-xet'));
 for(const b of [{...runContext,canStart:true,blockingReasons:['FUND_DATA_NOT_READY']},{...runContext,fundRevision:null},{...runContext,activeRunId:1}])await assert.rejects(()=>api.readRunContext(fake(b).client,round.id));
});
test('HB053-A02 durable submit whitelists original command/tag and makes one write',async()=>{
 const f=fake(ack,202);await api.submitRun(f.client,round.id,{...command,extra:'ignored'},tag);assert.equal(f.calls.length,1);assert.deepEqual(JSON.parse(f.calls[0].options.body),command);assert.equal(f.calls[0].options.headers['If-Match'],tag);
 await assert.rejects(()=>api.submitRun(fake({...ack,statusUrl:'https://outside'} ,202).client,round.id,command,tag));
 let count=0;await assert.rejects(()=>api.submitRun({request:async()=>{count++;throw new Error('unknown');}},round.id,command,tag));assert.equal(count,1);
});
test('HB053-A03 receipt404 is not failed; run/round/request identity enforced',async()=>{
 assert.equal(await api.lookupRun({request:async()=>{throw {status:404};}},round.id,command.requestId),null);
 await assert.rejects(()=>api.readRun(fake({...run,roundId:'9'}).client,round.id,run.id));await assert.rejects(()=>api.lookupRun(fake({...ack,requestId:'a0530000-1203-4000-8000-000000000002'}).client,round.id,command.requestId));
});
test('HB053-A04 strict progress/terminal invariants and pagination',async()=>{
 assert.deepEqual(await api.readRun(fake(run).client,round.id,run.id),run);
 for(const b of [{...run,resultAvailable:false},{...run,completedAt:null},{...run,progress:{processed:3,total:2}},{...run,status:'running',completedAt:null,resultAvailable:true}])await assert.rejects(()=>api.readRun(fake(b).client,round.id,run.id));
 const f=fake({items:[run],page:0,size:20,totalElements:1});assert.equal((await api.listRuns(f.client,round.id,0)).totalElements,1);await assert.rejects(()=>api.listRuns(f.client,round.id,-1));
});
test('HB053-A05 exact results keep NULL/money strings and reject mixed generations/hash/rows',async()=>{
 const f=fake(results);assert.deepEqual(await api.listResults(f.client,round.id,run.id,{}),results);assert.equal(f.calls[0].options.headers.Accept,'application/vnd.ctsv.hocbong.configured-groups-2+json');
 for(const b of [{...results,runId:'22'},{...results,items:[results.items[0],results.items[0]]},{...results,items:[{...results.items[0],automaticAmount:12000000},results.items[1]]},{...results,items:[{...results.items[1],automaticAmount:'0'},results.items[0]]}])await assert.rejects(()=>api.listResults(fake(b).client,round.id,run.id,{}));
 await assert.rejects(()=>api.listResults(fake(results,200,'"wrong"').client,round.id,run.id,{}));
});
test('HB053-A06 detail and filters never use latest aliases or change history labels',async()=>{
 assert.deepEqual(await api.readResult(fake(detail).client,round.id,run.id,detail.result.id,rev),detail);
 await assert.rejects(()=>api.readResult(fake({...detail,resultHash:'B'.repeat(42)+'A'}).client,round.id,run.id,detail.result.id,rev));
 const f=fake({...results,items:[results.items[1]],totalElements:1});await api.listResults(f.client,round.id,run.id,{status:'KHONG_XET',cohortId:'101',groupId:'401'});assert.match(f.calls[0].path,/status=KHONG_XET/);assert.match(f.calls[0].path,/cohortId=101/);
});
test('HB053-A07 failure before claim is a valid historical run, not invalid wire',async()=>{
 const early={...run,status:'failed',phase:'queued',attempt:0,progress:{processed:0,total:2},startedAt:null,completedAt:null,resultAvailable:false,error:{code:'ACCEPTED_WORK_FORBIDDEN',message:'Quyền đã thay đổi',retryable:false}};
 assert.deepEqual(await api.readRun(fake(early).client,round.id,run.id),early);
 assert.equal((await api.listRuns(fake({items:[early],page:0,size:20,totalElements:1}).client,round.id)).totalElements,1);
});

test('HBSEARCH-A01 name query is encoded and blank search stays the existing request',async()=>{
 const filtered={...results,items:[results.items[0]],totalElements:1},f=fake(filtered);await api.listResults(f.client,round.id,run.id,{q:'  Nguyễn Tiến  ',status:'DAT',cohortId:'101',groupId:'401'});const q=new URL(f.calls[0].path,'https://fixture.invalid').searchParams;assert.equal(q.get('q'),'Nguyễn Tiến');assert.equal(q.get('status'),'DAT');assert.equal(q.get('size'),'20');assert.equal(q.get('cohortId'),'101');const empty=fake(results);await api.listResults(empty.client,round.id,run.id,{q:'   '});assert.equal(new URL(empty.calls[0].path,'https://fixture.invalid').searchParams.has('q'),false);
});
test('HBSEARCH-A02 invalid name searches never issue a request',async()=>{for(const q of ['x'.repeat(101),'An\u0000B','\nAn','An\t','\r',17]){const f=fake(results);await assert.rejects(()=>api.listResults(f.client,round.id,run.id,{q}));assert.equal(f.calls.length,0);}});

test('current class is nullable/optional display data, never a numeric foreign key',async()=>{
 for(const className of ['23T_DT1',null]){const body={...results,items:results.items.map(r=>({...r,className}))};assert.deepEqual(await api.listResults(fake(body).client,round.id,run.id,{}),body);}
 await assert.rejects(()=>api.listResults(fake({...results,items:results.items.map(r=>({...r,className:123}))}).client,round.id,run.id,{}));
});
