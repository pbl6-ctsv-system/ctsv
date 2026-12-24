import test from 'node:test';
import assert from 'node:assert/strict';
import * as api from '../src/features/hocbong/api/funds.ts';
import {group,round} from './fixtures/hocbong-grouped.mjs';
import {fundTag,roundTag,rev,fund,list,preview,version} from './fixtures/hocbong-funds.mjs';
const f=(body,tag='"fund-v2"')=>{const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body,{headers:{ETag:tag}});}}};};
test('HB036-A01 metadata preserves bigint domains, missing balance and exact decimals',async()=>{
 const x=f(list);assert.deepEqual(await api.listFunds(x.client,round),list);assert.equal(x.calls[0].options.headers.Accept,'application/vnd.ctsv.hocbong.configured-groups-2+json');
 const missing={...list,groups:[{...list.groups[0],fund:{...fund,rootId:null,sourceOpeningBalance:null}}]};assert.equal((await api.listFunds(f(missing).client,round)).groups[0].fund.sourceOpeningBalance,null);
});
test('HB036-A02 list rejects another semester, missing/duplicate/wrong groups',async()=>{
 for(const bad of [{...list,semesterId:'9'},{...list,groups:[]},{...list,groups:[...list.groups,...list.groups]},{...list,groups:[{...list.groups[0],fund:{...fund,groupId:'9'}}]}])await assert.rejects(()=>api.listFunds(f(bad).client,round));
});
test('HB036-A03 preview sends only round tag, validates context and exact amounts',async()=>{
 const x=f(preview);assert.deepEqual(await api.previewFund(x.client,round,group,roundTag),preview);assert.deepEqual(JSON.parse(x.calls[0].options.body),{roundEtag:roundTag});assert.equal(x.calls[0].options.method,'POST');
 for(const bad of [{...preview,roundEtag:'"other"'},{...preview,generatedFund:'2400000.01'},{...preview,budget:3400000},{...preview,group:{...group,cohortId:'9'}}])await assert.rejects(()=>api.previewFund(f(bad).client,round,group,roundTag));
});
test('HB036-A04 save whitelists quote, distinct fund If-Match and response header/body tag',async()=>{
 const saved={fund:{...fund,current:version},fundEtag:'"fund-v2"',changed:true},x=f(saved);
 await api.confirmFund(x.client,round,group,preview);assert.deepEqual(JSON.parse(x.calls[0].options.body),{roundEtag:roundTag,previewRevision:rev});assert.equal(x.calls[0].options.headers['If-Match'],fundTag);assert.equal(x.calls[0].options.method,'PUT');
 await assert.rejects(()=>api.confirmFund(f(saved,'"wrong"').client,round,group,preview));
});
test('HB036-A05 no-op preserves version and tag; changed result must match the preview',async()=>{
 const quote={...preview,currentVersionId:version.id},saved={fund:{...fund,current:version},fundEtag:fundTag,changed:false};assert.equal((await api.confirmFund(f(saved,fundTag).client,round,group,quote)).changed,false);
 for(const bad of [{...saved,fundEtag:'"new"'},{...saved,fund:{...saved.fund,current:{...version,budget:'1'}}}])await assert.rejects(()=>api.confirmFund(f(bad).client,round,group,quote));
});

test('fund preview confirmation hint must be boolean and cannot hide confirmation without a saved version',async()=>{
 for(const confirmationRequired of [true,false]){const quote={...preview,currentVersionId:version.id,confirmationRequired};assert.equal((await api.previewFund(f(quote).client,round,group,roundTag)).confirmationRequired,confirmationRequired);}
 for(const bad of [{...preview,confirmationRequired:false},{...preview,confirmationRequired:'false'},{...preview,confirmationRequired:null}])await assert.rejects(()=>api.previewFund(f(bad).client,round,group,roundTag));
});
test('HB036-A06 history paging and exact version never use a latest alias',async()=>{
 const x=f({items:[version],page:0,size:20,totalElements:1});assert.equal((await api.listFundVersions(x.client,round,group,fund.rootId,0)).items[0].id,version.id);assert.match(x.calls[0].path,/\/phien\?page=0&size=20$/);
 const one=f(version,'"immutable"');assert.equal((await api.readFundVersion(one.client,round,group,fund.rootId,version.id)).id,version.id);assert(one.calls[0].path.endsWith('/phien/'+version.id));
 await assert.rejects(()=>api.readFundVersion(f({...version,id:'99'}).client,round,group,fund.rootId,version.id));
});
test('HB036-A07 foreign basis/duplicate history/version predecessor are rejected',async()=>{
 for(const v of [{...version,basis:{...version.basis,cohortId:'9'}},{...version,previousVersionId:'99'},{...version,basis:{...version.basis,openingBalanceRootId:'99'}}])await assert.rejects(()=>api.listFundVersions(f({items:[v],page:0,size:20,totalElements:1}).client,round,group,fund.rootId,0));
 await assert.rejects(()=>api.listFundVersions(f({items:[version,version],page:0,size:20,totalElements:2}).client,round,group,fund.rootId,0));
});
test('HB036-A08 nullable labels and programme type remain inherited',async()=>{
 const g={...group,facultyName:null,programmes:group.programmes.map(p=>({...p,programType:null,code:null}))};assert.equal((await api.listFunds(f({...list,groups:[{...list.groups[0],group:g}]}).client,round)).groups[0].group.programmes[0].programType,null);
});
test('HB036-A09 negative opening/budget and zero tuition are valid exact data',async()=>{
 const p={...preview,totalTuition:'0',openingBalance:'-100.000000000001',generatedFund:'0',budget:'-100.000000000001'};assert.equal((await api.previewFund(f(p).client,round,group,roundTag)).budget,p.budget);
});
test('HB036-A10 invalid IDs/preconditions/paging cannot issue a request',async()=>{
 const x=f(list);await assert.rejects(()=>api.listFunds(x.client,{...round,id:'0'}));await assert.rejects(()=>api.previewFund(x.client,round,group,'bad'));await assert.rejects(()=>api.listFundVersions(x.client,round,group,fund.rootId,5001));assert.equal(x.calls.length,0);
});
test('HB036-A11 errors propagate, reads use cancellation, writes are never automatically repeated',async()=>{
 let count=0;const error=new Error('network outcome unknown'),client={request:async()=>{count++;throw error;}};await assert.rejects(()=>api.confirmFund(client,round,group,preview),e=>e===error);assert.equal(count,1);
 const x=f(list),abort=new AbortController();await api.listFunds(x.client,round,abort.signal);assert(x.calls[0].options.signal instanceof AbortSignal);
});
test('HB036-A12 historical programme basis is not replaced by the current saved scope',async()=>{
 const old={...version,basis:{...version.basis,programmeIds:['499']}},x=f(old,'"history"');
 assert.deepEqual((await api.readFundVersion(x.client,round,group,fund.rootId,old.id)).basis.programmeIds,['499']);
});

test('signed paid fund basis2 preserves exact negative totals while legacy basis1 stays nonnegative',async()=>{
 const p={...preview,totalTuition:'-50.125',openingBalance:'0',generatedFund:'-4.01',budget:'-4.01'};
 assert.equal((await api.previewFund(f(p).client,round,group,roundTag)).generatedFund,'-4.01');
 const v={...version,totalTuition:p.totalTuition,openingBalance:'0',generatedFund:p.generatedFund,budget:p.budget,basis:{...version.basis,formatVersion:2,openingBalance:'0'}};
 assert.equal((await api.readFundVersion(f(v).client,round,group,fund.rootId,v.id)).totalTuition,p.totalTuition);
 await assert.rejects(()=>api.readFundVersion(f({...v,basis:{...v.basis,formatVersion:1}}).client,round,group,fund.rootId,v.id));
});
