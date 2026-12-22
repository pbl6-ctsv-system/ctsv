import test from 'node:test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
import {readReviewContext} from '../src/features/hocbong/api/review.ts';
import {reviewIntent,storeReviewIntent,restoreReviewIntent} from '../src/features/hocbong/api/review-intent.mjs';
// Same UTF-8 JSON SHA-256 -> unpadded Base64URL representation as KiemTraService.
const tag='"hb-review-context-'+createHash('sha256').update(JSON.stringify(['review-context-1',7,8,'synthetic'])).digest('base64url')+'"';
const context={roundId:'7',runId:'8',revisionId:'9',current:null,workflowEtag:tag,canSubmit:true,blockingReasons:[]};
const fake=(body,etag=tag)=>({request:async()=>Response.json(body,{headers:{ETag:etag}})});
const intent={accountId:'a0860000-1213-4000-8000-000000000081',kind:'submit',roundId:'7',runId:'8',key:'a0860000-1213-4000-8000-000000000099',etag:tag,input:{revisionId:'9',documentId:'10',documentVersionId:'11',documentSha256:'a'.repeat(64),documentEtag:'"hb-document-10-1"'}};
test('real backend Base64URL context tag is accepted without conversion',async()=>{assert.equal((await readReviewContext(fake(context),'7','8')).workflowEtag,tag);});
test('submit and recovery preserve the exact backend tag and distinct PDF SHA-256',()=>{
 assert.deepEqual(reviewIntent(intent),intent);
 const storage={value:null,setItem(k,v){this.value=v;},getItem(){return this.value;}};
 storeReviewIntent(storage,intent);assert.deepEqual(restoreReviewIntent(storage,'a0860000-1213-4000-8000-000000000081'),intent);
});
test('context mismatch, weak tag, malformed suffix and inconsistent body/header remain rejected',async()=>{
 for(const bad of ['W/'+tag,tag.replace('hb-review-context-','other-'),'"hb-review-context-!'+ 'A'.repeat(42)+'"','"hb-review-context-'+ 'a'.repeat(64)+'"']){
  await assert.rejects(()=>readReviewContext(fake({...context,workflowEtag:bad},bad),'7','8'));
  assert.throws(()=>reviewIntent({...intent,etag:bad}));
 }
 await assert.rejects(()=>readReviewContext(fake(context,'"other"'),'7','8'));
 await assert.rejects(()=>readReviewContext(fake({...context,roundId:'10'}),'7','8'));
});
