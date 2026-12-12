import test from 'node:test';
import assert from 'node:assert/strict';
import {withTemporaryDeny,verifiedSyntheticGrant} from '../e2e/hocbong-authz-grant-scope.mjs';

function fixture(){let denied=['existing'],revision=1;const writes=[];return {
 get denied(){return denied;},set denied(value){denied=value;revision++;},writes,
 async read(){return{body:{effectiveBreakdown:{deniedPermissions:[...denied]}},headers:{etag:'"'+revision+'"'}};},
 async write(value,tag,stage){assert.equal(tag,'"'+revision+'"');writes.push(stage);denied=[...value];revision++;},
};}
async function run(f,overrides={}){return withTemporaryDeny({before:await f.read(),blocked:['existing','manage'],read:()=>f.read(),write:(...args)=>f.write(...args),work:async()=>42,...overrides});}
test('restores original DENY with the fresh ETag after successful work',async()=>{const f=fixture();assert.equal(await run(f),42);assert.deepEqual(f.denied,['existing']);assert.deepEqual(f.writes,['temporary','restore']);});
test('lost ACK after temporary commit still restores, then propagates the uncertain request',async()=>{const f=fixture(),lost=new Error('lost temporary ACK');await assert.rejects(run(f,{write:async(...args)=>{await f.write(...args);if(args[2]==='temporary')throw lost;}}),e=>e===lost);assert.deepEqual(f.denied,['existing']);assert.deepEqual(f.writes,['temporary','restore']);});
test('request that did not commit requires no restore or second write',async()=>{const f=fixture(),lost=new Error('not committed');await assert.rejects(run(f,{write:async()=>{throw lost;}}),e=>e===lost);assert.deepEqual(f.denied,['existing']);assert.deepEqual(f.writes,[]);});
test('lost restore ACK is resolved by readback without repeating the write',async()=>{const f=fixture();assert.equal(await run(f,{write:async(...args)=>{await f.write(...args);if(args[2]==='restore')throw new Error('lost restore ACK');}}),42);assert.deepEqual(f.denied,['existing']);assert.deepEqual(f.writes,['temporary','restore']);});
test('concurrent unexpected DENY is preserved and reported',async()=>{const f=fixture();await assert.rejects(run(f,{work:async()=>{f.denied=['another-owner-choice'];}}),/Concurrent DENY edit/);assert.deepEqual(f.denied,['another-owner-choice']);assert.deepEqual(f.writes,['temporary']);});

const receipt={Marker:'SYN-HBAZ-20261212',Database:'ctsv_dev',UserId:'3',GrantId:'4',RequestId:'a091a000-1211-4000-8000-000000000001'};
const creation={targetType:'GRANT',targetId:'4',actorUserId:'1',action:'GRANT_CREATE',correlationId:receipt.RequestId,reason:'SYN-HBAZ-20261212 DEV canonical specialist rollout',afterSnapshot:JSON.stringify({grantId:'4',userId:'3',roleCode:'cv_ctsv',moduleCode:'HOC_BONG'})};
const owned=(r,entries)=>verifiedSyntheticGrant(r,'3','4','1',entries);
test('matching receipt and immutable server creation evidence prove synthetic grant ownership',()=>assert.equal(owned(receipt,[creation]),true));
test('SQL Server uppercase UUID spelling denotes the same creation request',()=>assert.equal(owned(receipt,[{...creation,correlationId:receipt.RequestId.toUpperCase()}]),true));
test('reused user/grant IDs with another creation request never prove ownership',()=>assert.equal(owned(receipt,[{...creation,correlationId:'a091a000-1211-4000-8000-000000000002'}]),false));
test('creation audit for another user, role or module is rejected',()=>{for(const value of [{userId:'8'},{roleCode:'admin_ctsv'},{moduleCode:'DRL'}])assert.equal(owned(receipt,[{...creation,afterSnapshot:JSON.stringify({grantId:'4',userId:'3',roleCode:'cv_ctsv',moduleCode:'HOC_BONG',...value})}]),false);});
test('another actor or an update audit cannot authorize the fixture',()=>{assert.equal(owned(receipt,[{...creation,actorUserId:'2'}]),false);assert.equal(owned(receipt,[{...creation,action:'GRANT_UPDATE'}]),false);});
test('local marker or database mismatch fails closed',()=>{assert.equal(owned({...receipt,Marker:'other'},[creation]),false);assert.equal(owned({...receipt,Database:'other'},[creation]),false);});
test('missing or ambiguous server creation evidence is rejected',()=>{assert.equal(owned(receipt,[]),false);assert.equal(owned(receipt,[creation,creation]),false);});
