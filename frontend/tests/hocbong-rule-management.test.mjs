import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import * as api from '../src/features/hocbong/api/rules.ts';
const rule=JSON.parse(readFileSync(new URL('./fixtures/hocbong-rule-v2.json',import.meta.url),'utf8'));
const command={decisionNumber:'SYN quyết định mới',legalBasis:'SYN căn cứ',effectiveFrom:'2027-01-01',effectiveTo:null,parentVersionId:rule.id,conditions:rule.conditions,levels:rule.levels};
const response={...rule,...command,id:'9007199254740995',version:8};
const fixture=(body,status=200,headers={})=>{const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body,{status,headers});}}};};
test('T03.4/HB04-039/053: read view retains strong ETag and exact bigint identity',async()=>{
 const f=fixture(rule,200,{ETag:'"r1"'});assert.equal(typeof api.readRuleView,'function');
 assert.deepEqual(await api.readRuleView(f.client,rule.id),{rule,etag:'"r1"'});
 await assert.rejects(()=>api.readRuleView(fixture(rule).client,rule.id));
});
test('T03.4/HB04-043: create sends only approved wire without invented idempotency and confirms201 Location/ETag',async()=>{
 assert.equal(typeof api.createRule,'function');const f=fixture(response,201,{ETag:'"r2"',Location:'/api/ctsv/hoc-bong/kkht/phien-quy-tac/'+response.id});
 const saved=await api.createRule(f.client,command);assert.deepEqual(saved,{rule:response,etag:'"r2"'});
 assert.equal(f.calls[0].options.method,'POST');assert.deepEqual(JSON.parse(f.calls[0].options.body),command);
 assert.equal(f.calls[0].options.headers['Idempotency-Key'],undefined);
});
test('T03.4/HB04-053: PUT requires valid tag and preserves id, metadata and representation',async()=>{
 assert.equal(typeof api.updateRule,'function');const f=fixture({...response,id:rule.id},200,{ETag:'"r3"'});
 await api.updateRule(f.client,rule.id,command,'"old"');assert.equal(f.calls[0].options.headers['If-Match'],'"old"');
 for(const tag of [null,'*','W/"v"','"a", "b"'])await assert.rejects(()=>api.updateRule(f.client,rule.id,command,tag));
 assert.equal(f.calls.length,1);
});
test('T03.4/POST-UNKNOWN: invalid write response stays uncertain and is never sent twice',async()=>{
 const f=fixture({...response,parentVersionId:null},201,{ETag:'"r2"',Location:'/api/ctsv/hoc-bong/kkht/phien-quy-tac/'+response.id});
 await assert.rejects(()=>api.createRule(f.client,command));assert.equal(f.calls.length,1);
});
test('T03.4/HB04-039: legacy catalogue uses format1 and never passes as format2',async()=>{
 assert.equal(typeof api.listRuleVersions,'function');
 const legacy={...rule,formatVersion:1,decisionNumber:null,parentVersionId:null,conditions:{academicAverageMin:'7.00'},editable:false,lockReason:'LEGACY_FORMAT'};
 const f=fixture({items:[legacy],page:0,size:20,totalElements:1});
 assert.deepEqual((await api.listRuleVersions(f.client,1,0,20)).items,[legacy]);assert.match(f.calls[0].path,/formatVersion=1/);
 await assert.rejects(()=>api.listRuleVersions(f.client,2,0,20));
});
