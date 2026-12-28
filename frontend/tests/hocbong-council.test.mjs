import test from 'node:test';import assert from 'node:assert/strict';
import {commandInput,rowDecision,storeIntent,restoreIntent,collectIds} from '../src/features/hocbong/api/council-draft.mjs';
import * as api from '../src/features/hocbong/api/council.ts';
import {rev,run,result,summary} from './fixtures/hocbong-runs.mjs';import {round} from './fixtures/hocbong-grouped.mjs';
const hash='a'.repeat(64),tag='"hb-council-'+run.id+'-51-'+hash+'"',key='a0830000-1213-4000-8000-000000000001';
const revision={id:'51',runId:run.id,number:1,parentRevisionId:null,resultHash:rev,sourceExportId:null,datasetHash:hash,state:'draft',createdBy:'81',createdAt:'2026-12-13T00:00:00Z',eligibleCount:1,grantedCount:1,totalAmount:'12000000',groups:[summary]};
const context={runId:run.id,resultHash:rev,current:revision,councilEtag:tag,canSave:true,blockingReasons:[],allowedActions:['council.save','council.preview']},input={resultHash:rev,baseRevisionId:'51',selection:{mode:'previous'},changes:[],confirmAdjustmentRemoval:false};
function fake(body,headers={},status=200){const calls=[];return{calls,client:{request:async(p,o)=>{calls.push({p,o});return Response.json(body,{status,headers});}}};}
test('HB083-A01 exact context/tag/run required',async()=>{assert.deepEqual(await api.readCouncilContext(fake(context,{ETag:tag}).client,round.id,run.id),context);await assert.rejects(()=>api.readCouncilContext(fake({...context,runId:'99'},{ETag:tag}).client,round.id,run.id));});
test('HB083-A02 strict integer money and whitelist',()=>{for(const amount of ['-1','1.5','01','1e3',3])assert.throws(()=>commandInput({...input,changes:[{resultId:'41',finalAmount:amount,reason:'x'}]}));assert.throws(()=>commandInput({...input,finalLevel:'A'}));assert.throws(()=>commandInput({...input,selection:{mode:'all',resultIds:[]}}));assert.equal(commandInput({...input,changes:[{resultId:'41',finalAmount:'0',reason:'Zero'}]}).changes[0].finalAmount,'0');});
test('HB083-A03 selection keeps manual money/ABC and zero',()=>{const row={resultId:'41',decision:'CAP',finalAmount:'999',reason:'Council',autoResult:result};assert.equal(rowDecision(row,{mode:'all'},[]).finalAmount,'999');assert.equal(rowDecision(row,{mode:'none'},[]).finalAmount,'0');assert.equal(rowDecision(row,{mode:'explicit',resultIds:['41']},[{resultId:'41',finalAmount:'0',reason:'Zero'}]).finalAmount,'0');assert.equal(row.autoResult.level,'B');});
test('HB083-A04 save exact tag/key and no implicit retry',async()=>{const f=fake(revision,{ETag:tag,Unchanged:'true','Idempotency-Replayed':'false'});assert.equal((await api.saveCouncil(f.client,round.id,run.id,input,tag,key)).unchanged,true);assert.equal(f.calls[0].o.headers['If-Match'],tag);let n=0;await assert.rejects(()=>api.saveCouncil({request:async()=>{n++;throw new TypeError('network');}},round.id,run.id,input,tag,key));assert.equal(n,1);});
test('HB083-A05 pending receipt is account/context-bound and rejects injected fields',()=>{const storage={v:null,setItem(_k,v){this.v=v;},getItem(){return this.v;}};const intent={accountId:'a',roundId:round.id,runId:run.id,key,etag:tag,input};storeIntent(storage,intent);assert.deepEqual(restoreIntent(storage,'a',round.id,run.id),intent);assert.throws(()=>restoreIntent(storage,'b',round.id,run.id));storage.v=JSON.stringify({...intent,input:{...input,studentId:'99'}});assert.throws(()=>restoreIntent(storage,'a',round.id,run.id));});
test('HB083-A06 collect IDs across bounded pages only on demand; duplicates fail',async()=>{assert.deepEqual(await collectIds(async p=>({items:[{id:String(p+1)}],page:p,size:1,totalElements:2}),r=>r.id),['1','2']);await assert.rejects(()=>collectIds(async p=>({items:[{id:'1'}],page:p,size:1,totalElements:2}),r=>r.id));});
test('HB083-A07 exact revision exposes document IDs and server rows preserve auto',async()=>{assert.deepEqual((await api.readCouncilRevision(fake({...revision,documentIds:['71']},{ETag:tag}).client,round.id,run.id,'51')).documentIds,['71']);const row={resultId:'41',studentId:result.studentId,semesterId:'7',decision:'CAP',finalAmount:'999',reason:'x',autoResult:result};assert.equal((await api.listCouncilRows(fake({items:[row],page:0,size:20,totalElements:1}).client,round.id,run.id,'51',{})).items[0].autoResult.level,'B');});

test('HB-PERF-08/09 gets only verified IDs in one request and rejects stale selection',async()=>{
 const body={resultHash:rev,throughId:'112',revisionId:null,resultIds:['81','112']};
 const f=fake(body);
 assert.deepEqual(await api.selectionIds(f.client,round.id,run.id,rev,{throughId:'112'}),body.resultIds);
 assert.equal(f.calls.length,1);
 assert.match(f.calls[0].p,/ma-ket-qua[?]throughId=112$/);
 for(const bad of [{resultHash:'stale'},{resultIds:['81']},{resultIds:['112','112']},{revisionId:'3'}]){
  await assert.rejects(()=>api.selectionIds(fake({...body,...bad}).client,round.id,run.id,rev,{throughId:'112'}));
 }
});
