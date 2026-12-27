import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/features/hocbong/api/review.ts';
const latest={id:'73',roundId:'3',runId:'21',revisionId:'51',documentId:'61',documentVersionId:'62',state:'submitted',submittedBy:'81',submittedAt:'2026-12-22T09:00:00Z',reviewedBy:null,reviewedAt:null,reason:null};
const old={...latest,id:'72',state:'changes_requested',reviewedBy:'82',reviewedAt:'2026-12-22T08:00:00Z',reason:'Sửa biên bản'};
const page=items=>({items,page:0,size:20,totalElements:items.length});
const history={...page([latest,old]),roundId:'3',runId:'21',latestReviewId:'73'};
const fake=body=>{const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body);}}};};
test('latest list uses server grouping endpoint and state/paging without downloading old rounds',async()=>{
 const f=fake(page([latest]));assert.equal((await api.listLatestReviews(f.client,0,'submitted')).items[0].id,'73');
 assert.match(f.calls[0].path,/\/kiem-tra\/moi-nhat\?page=0&size=20&state=submitted$/);assert.equal(f.calls.length,1);
});
test('latest list sends academic year to the server and rejects a foreign-year response',async()=>{
 const row={...latest,display:{roundName:'Đợt xét',roundNumber:1,runNumber:1,academicYear:'2025-2026'}};
 const f=fake(page([row]));assert.equal((await api.listLatestReviews(f.client,0,'submitted',undefined,'2025-2026')).items[0].display.academicYear,'2025-2026');
 const q=new URL(f.calls[0].path,'https://fixture.invalid').searchParams;
 assert.equal(q.get('academicYear'),'2025-2026');assert.equal(q.get('state'),'submitted');
 await assert.rejects(()=>api.listLatestReviews(f.client,0,'',undefined,'2024-2025'));
 const before=f.calls.length;await assert.rejects(()=>api.listLatestReviews(f.client,0,'',undefined,'2025-2027'));assert.equal(f.calls.length,before);
});
test('latest list rejects repeated round/run pairs, while distinct runs remain visible',async()=>{
 await assert.rejects(()=>api.listLatestReviews(fake(page([latest,old])).client));
 assert.equal((await api.listLatestReviews(fake(page([latest,{...old,runId:'22'}])).client)).totalElements,2);
});
test('history preserves old review IDs/reasons and is anchored to exact pair',async()=>{
 const f=fake(history),v=await api.readReviewHistory(f.client,'73','3','21');
 assert.equal(v.items[1].id,'72');assert.equal(v.items[1].reason,'Sửa biên bản');
 assert.match(f.calls[0].path,/\/kiem-tra\/73\/lich-su\?page=0&size=20$/);
});
test('history rejects foreign pairs, duplicates, inconsistent latest ID and wrong pagination',async()=>{
 for(const body of [{...history,roundId:'4'},{...history,runId:'22'},{...history,items:[latest,{...old,runId:'22'}]},{...history,items:[latest,latest]},{...history,latestReviewId:'72'},{...history,page:1}]){
  await assert.rejects(()=>api.readReviewHistory(fake(body).client,'73','3','21'));
 }
});
test('bad history anchors and states never issue a request',async()=>{
 const f=fake(history);
 await assert.rejects(()=>api.readReviewHistory(f.client,'bad','3','21'));
 await assert.rejects(()=>api.listLatestReviews(f.client,0,'draft'));
 assert.equal(f.calls.length,0);
});
