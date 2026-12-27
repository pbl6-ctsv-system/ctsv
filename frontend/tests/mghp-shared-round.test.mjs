import test from 'node:test';
import assert from 'node:assert/strict';
import {createMghpClient} from '../src/features/mghp/api/authz-client.mjs';
import {loadOpenRoundFilter,loadReviewRoundFilter} from '../src/features/mghp/filters/model.mjs';
import {roundSelectionFor} from '../src/features/mghp/filters/selection.mjs';

const rounds=[{id:'1',semesterId:'11',academicYear:'2025-2026',status:'open'},
 {id:'2',semesterId:'12',academicYear:'2026-2027',status:'closed'}];
const transport={apiJson:async()=>{},downloadBlob:async()=>{}};
function fixture(){let account='A',ended;const base={accountId:()=>account,onSessionEnded:fn=>{ended=fn;}};
 const client=view=>createMghpClient(base,{scope:'QUAN_LY',view,permissions:[]},transport);
 return {base,client,switchAccount:()=>{account='B';},logout:()=>ended()};}

test('one authenticated client shares its round across MGHP workspaces',()=>{
 const f=fixture();roundSelectionFor(f.client('staff-applications')).set('2');
 assert.equal(roundSelectionFor(f.client('signing')).get(),'2');
 assert.equal(roundSelectionFor(f.client('decisions')).get(),'2');
});
test('remembered closed round wins over the default public round after validating scope',async()=>{
 const f=fixture(),client=f.client('evaluations');roundSelectionFor(client).set('2');
 client.request=async()=>({json:async()=>({items:rounds,hasMore:false})});
 assert.equal((await loadOpenRoundFilter(client)).roundId,'2');
 assert.equal((await loadReviewRoundFilter(client)).semesterId,'12');
});
test('explicit all-round selection remains all, rather than falling back to public round',async()=>{
 const f=fixture(),client=f.client('signing');roundSelectionFor(client).set('');
 client.request=async()=>({json:async()=>({items:rounds,hasMore:false})});
 assert.equal((await loadOpenRoundFilter(client)).roundId,'');
});
test('a round outside the target scope is never applied and remains usable elsewhere',async()=>{
 const f=fixture(),client=f.client('signing');roundSelectionFor(client).set('2');
 client.request=async()=>({json:async()=>({items:[rounds[0]],hasMore:false})});
 assert.equal((await loadOpenRoundFilter(client)).roundId,'1');
 assert.equal(roundSelectionFor(client).get(),'2');
});
test('logout, account changes and separate clients do not leak selected rounds',()=>{
 const f=fixture(),store=roundSelectionFor(f.client('signing'));store.set('2');
 assert.equal(roundSelectionFor(fixture().client('signing')).get(),undefined);
 f.logout();assert.equal(store.get(),undefined);store.set('1');
 f.switchAccount();assert.equal(store.get(),undefined);
});
test('personal and platform clients have no shared management selection',()=>{
 const f=fixture();
 for(const scope of ['CA_NHAN','PLATFORM'])assert.equal(roundSelectionFor(createMghpClient(f.base,{scope,view:'inbox',permissions:[]},transport)),null);
});
