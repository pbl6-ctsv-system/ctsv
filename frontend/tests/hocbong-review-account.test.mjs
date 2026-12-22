import test from 'node:test';
import assert from 'node:assert/strict';
import {reviewIntent,storeReviewIntent,restoreReviewIntent} from '../src/features/hocbong/api/review-intent.mjs';
const accountId='a0860000-1213-4000-8000-000000000081',other='a0860000-1213-4000-8000-000000000082';
const common={accountId,key:'a0860000-1213-4000-8000-000000000099'};
const submit={...common,kind:'submit',roundId:'3',runId:'21',etag:'"hb-review-context-'+'A'.repeat(43)+'"',input:{revisionId:'51',documentId:'61',documentVersionId:'62',documentSha256:'a'.repeat(64),documentEtag:'"hb-document-61-1"'}};
const storage=()=>{const entries=new Map();return{entries,setItem:(k,v)=>entries.set(k,v),getItem:k=>entries.get(k)??null};};
test('Auth UUID owners can persist and restore submit, confirm and return without changing command',()=>{
 for(const intent of [submit,{...common,kind:'confirm',reviewId:'71',etag:'"hb-review-71-AAAAAAAAAAE"',input:{}},{...common,kind:'return',reviewId:'71',etag:'"hb-review-71-AAAAAAAAAAE"',input:{reason:'Đối chiếu biên bản'}}]){
  const s=storage();assert.deepEqual(reviewIntent(intent),intent);storeReviewIntent(s,intent);
  assert.deepEqual(restoreReviewIntent(s,accountId),intent);
  assert.equal(s.entries.size,1);assert(s.entries.has('hocbong:review:1:'+accountId));
 }
});
test('Auth UUID is distinct from Foundation numeric user IDs; malformed owners remain rejected',()=>{
 for(const value of ['81','',null,'bad','../'+accountId,accountId+'\n']){
  assert.throws(()=>reviewIntent({...submit,accountId:value}));
 }
});
test('pending review cannot be restored under another Auth account even if copied to its key',()=>{
 const s=storage();storeReviewIntent(s,submit);
 s.setItem('hocbong:review:1:'+other,s.getItem('hocbong:review:1:'+accountId));
 assert.throws(()=>restoreReviewIntent(s,other));
});
