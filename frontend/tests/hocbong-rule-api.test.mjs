import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {listRules,loadRules,readRule} from '../src/features/hocbong/api/rules.ts';
const rule=JSON.parse(readFileSync(new URL('./fixtures/hocbong-rule-v2.json',import.meta.url),'utf8'));
const fixture=(body)=>{const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body);}}};};
test('HPTS policy2 accepts due without relabelling the historical paid policy',async()=>{
 const due={...rule,calculation:{...rule.calculation,tuitionBasis:'TUITION_DUE'}};
 assert.deepEqual(await readRule(fixture(due).client,due.id),due);
 assert.deepEqual(await readRule(fixture(rule).client,rule.id),rule);
});
test('HB04-062: rule2 read keeps thresholds/decimal metadata and policy with removed conditions',async()=>{
 const body={...rule,conditions:[],editable:false,lockReason:'USED',status:'used',usedAt:'2026-11-30T00:00:00Z'};
 assert.deepEqual(await readRule(fixture(body).client,body.id),body);
});
test('HB04-062: picker requests only format2 and follows all pages without filtering legal dates or used state',async()=>{
 const rows=Array.from({length:101},(_,i)=>({...rule,id:String(1000+i),version:102-i}));let calls=0;
 const result=await loadRules({request:async path=>{const q=new URL(path,'https://fixture.invalid').searchParams;assert.equal(q.get('formatVersion'),'2');const page=Number(q.get('page'));calls++;return Response.json({items:rows.slice(page*100,(page+1)*100),page,size:100,totalElements:101});}});
 assert.deepEqual(result,rows);assert.equal(calls,2);
});
test('HB04-062: rule protocol errors never become selectable empty/successful policy',async()=>{
 for(const body of [{...rule,formatVersion:3},{...rule,conditions:[{type:'EXPRESSION',minimum:'1.00'}]},{...rule,conditions:[{type:'PROGRAM_TYPE',minimum:0}]},{...rule,conditions:[{type:'PROGRAM_TYPE'},{type:'PROGRAM_TYPE'}]},{...rule,levels:{...rule.levels,A:{...rule.levels.A,tuitionMultiplier:1.5}}},{...rule,calculation:{...rule.calculation,tuitionBasis:'CREDITS'}}])await assert.rejects(()=>readRule(fixture(body).client,rule.id));
 await assert.rejects(()=>listRules(fixture({items:[rule],page:0,size:100,totalElements:0}).client));
});
