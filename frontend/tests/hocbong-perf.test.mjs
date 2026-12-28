import test from 'node:test';
import assert from 'node:assert/strict';
import {pageParams} from '../src/features/hocbong/api/validation.mjs';
import * as api from '../src/features/hocbong/api/grouped-rounds.ts';
import * as draft from '../src/features/hocbong/api/council-draft.mjs';
import {reviewList,getLedgerBook} from '../src/features/hocbong/sponsorship/review/api.ts';

test('page boundary is inclusive, limits vary by resource',()=>{
 assert.equal(pageParams().toString(),'page=0&size=20');
 assert.equal(pageParams(2000,50,50).toString(),'page=2000&size=50');
 for(const args of [[2001,50,50],[0,51,50],[0,101],[0,0],[0,2.5],[-1,10]])assert.throws(()=>pageParams(...args));
});

test('blank searches are omitted and review filters are encoded without losing large IDs',async()=>{
 const client={request:async path=>{
  const params=new URL(path,'https://fixture.invalid').searchParams;
  assert.deepEqual(Object.fromEntries(params),{page:'0',size:'20',noticeId:'9007199254740993',stage:'DU_HO_SO',sortBy:'conduct',sortDirection:'asc'});
  throw Error('checked');
 }};
 await assert.rejects(reviewList(client,'  ',0,undefined,'9007199254740993','DU_HO_SO',{key:'conduct',direction:'asc'}),/checked/);
});

test('rounds default to ten with no semester and accept empty out-of-range pages',async()=>{
 const client={request:async path=>{
  const query=new URL(path,'https://fixture.invalid').searchParams;
  assert.equal(query.get('size'),'10');
  return Response.json({items:[],page:2,size:10,totalElements:11});
 }};
 assert.equal((await api.listGroupedRounds(client,null,{page:2})).totalElements,11);
});

test('reject invalid review paging and sorting before calling the API',async()=>{
 let calls=0;
 const client={request:async()=>{calls++;throw Error('unexpected request')}};
 for(const page of [-1,0.5,5001]){
  await assert.rejects(reviewList(client,'',page));
  await assert.rejects(getLedgerBook(client,'','',page));
 }
 for(const sort of [{key:'average',direction:'bad'},{key:'unknown',direction:'asc'}]){
  await assert.rejects(reviewList(client,'',0,undefined,'','',sort));
 }
 assert.equal(calls,0);
});

test('indexed decisions preserve manual edits and exact IDs, reject duplicate keys',()=>{
 const id='9007199254740993',other='9007199254740992';
 const row={resultId:id,decision:'CAP',finalAmount:'12',autoResult:{automaticAmount:null}};
 const change={resultId:id,finalAmount:'0',reason:'SYN'};
 for(const mode of ['all','none','previous','explicit','export']){
  const selection=mode==='explicit'?{mode,resultIds:[other]}:{mode};
  const decide=draft.indexDecisions(selection,[change],[id]);
  assert.equal(decide(row).decision,['none','explicit'].includes(mode)?'KHONG_CAP':'CAP');
  assert.equal(decide(row).finalAmount,'0');
  assert.equal(decide(row).reason,'SYN');
 }
 assert.throws(()=>draft.indexDecisions({mode:'explicit',resultIds:[id,id]},[],[]));
 assert.throws(()=>draft.indexDecisions({mode:'all'},[change,change],[]));
 assert.equal(draft.indexDecisions({mode:'all'},[],[])({...row,decision:'KHONG_CAP'}).finalAmount,null);
});
