import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/features/hocbong/api/minutes-signing.ts';
const owner='b1234567-1234-4234-8234-123456789012',key='c1234567-1234-4234-8234-123456789012',hash='a'.repeat(64);
const file={id:'10',fileName:'bien-ban.pdf',sha256:hash},etag='"hb-minutes-8-new-AAAAAAAAAAA"';
const d={reviewId:'8',roundId:'1',runId:'2',roundName:'Đợt 1',requestId:null,mode:'TEST',state:'unprepared',etag,currentStep:1,canPrepare:true,canSign:false,canRecover:false,configured:true,original:file,input:file,steps:[]};
const client=(value=d)=>({calls:[],async request(path,options){this.calls.push({path,options});return Response.json(value,{headers:{ETag:value.etag}});}});
test('minutes read preserves exact confirmed dossier and ETag',async()=>{const c=client();assert.equal((await api.readMinutes(c,'8')).etag,etag);assert.match(c.calls[0].path,/ky-bien-ban\/8$/);});
test('preparation sends one durable key and exact If-Match without changing account email',async()=>{const c=client();await api.sendMinutes(c,{accountId:owner,key,reviewId:'8',order:0,etag});assert.equal(c.calls[0].options.headers['Idempotency-Key'],key);assert.equal(c.calls[0].options.headers['If-Match'],etag);assert.equal(c.calls[0].options.body,'{}');});
test('invalid step, ID, consent geometry and key never issue HTTP',async()=>{for(const v of [{order:4},{reviewId:'bad'},{key:'bad'},{order:1,geometry:{page:1,x:0,y:0,width:0,height:30}}]){const c=client();await assert.rejects(()=>api.sendMinutes(c,{accountId:owner,key,reviewId:'8',order:0,etag,...v}));assert.equal(c.calls.length,0);}});
test('response rejects premature completed state and incorrect exact input',async()=>{for(const value of [{...d,state:'completed'},{...d,input:{...file,id:'11'}},{...d,reviewId:'9'},{...d,canSign:true}])await assert.rejects(()=>api.readMinutes(client(value),'8'));});
test('pending intent is UUID-account scoped and roundtrips only the original operation',()=>{const map=new Map(),s={setItem:(k,v)=>map.set(k,v),getItem:k=>map.get(k)??null,removeItem:k=>map.delete(k)},v={accountId:owner,key,reviewId:'8',order:1,etag,geometry:{page:1,x:10,y:10,width:120,height:40}};api.saveMinutesIntent(s,v);assert.deepEqual(api.restoreMinutesIntent(s,owner),v);assert.equal(api.restoreMinutesIntent(s,'d1234567-1234-4234-8234-123456789012'),null);api.clearMinutesIntent(s,owner);assert.equal(api.restoreMinutesIntent(s,owner),null);});
test('unreliable storage blocks intent persistence',()=>{assert.throws(()=>api.saveMinutesIntent({setItem(){},getItem(){return null;}},{accountId:owner,key,reviewId:'8',order:0,etag}));});

test('waiting steps are unbound and an accepted step needs a valid account email',async()=>{
 const steps=['cv_ctsv','pho_truong_phong','pho_hieu_truong'].map((role,i)=>({
  role,order:i+1,state:'waiting',email:null,actorId:null,geometry:null,output:null,errorCode:null,signedAt:null
 }));
 const detail={...d,state:'waiting',requestId:'3',canPrepare:false,steps};
 assert.equal((await api.readMinutes(client(detail),'8')).steps[0].email,null);
 Object.assign(steps[0],{state:'queued',actorId:'7'});
 await assert.rejects(api.readMinutes(client(detail),'8'));
 steps[0].email='invalid';
 await assert.rejects(api.readMinutes(client(detail),'8'));
 steps[0].email='member@example.test';
 assert.equal((await api.readMinutes(client(detail),'8')).steps[0].email,steps[0].email);
});
