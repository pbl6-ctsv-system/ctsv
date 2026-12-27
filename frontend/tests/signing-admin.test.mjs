import test from 'node:test';
import assert from 'node:assert/strict';
import {resolveRoute} from '../src/app/navigation/modules.mjs';
import {supportSummary,supportError} from '../src/features/mghp/signing-admin/model.mjs';
import {createSigningAdminApi} from '../src/features/mghp/signing-admin/api.mjs';
test('retired Admin routes remain unavailable even with the retained support permission',()=>{
 for(const path of ['/quan-tri/ky-so/su-co','/quan-tri/ky-so/chung-thu']){
  for(const access of [null,{ctsvRoleAdmin:true},{mghpSigning:true},{mghpSigningAdmin:true}])assert.equal(resolveRoute(path,[],access).kind,'missing');
 }
});
test('retained incident support contains useful context',()=>{
 const text=supportSummary({id:'4',title:'Biên bản',roundName:'Đợt 1',actorRole:'chuyen_vien',actorAccount:'dev.cv',apiMethod:'GET',apiPath:'/api/v1/documents/{documentId}/view-file/',code:'CA_STORAGE_NO_SUCH_KEY',message:'Không tải được PDF',occurredAt:'2026-11-25T01:00Z'});
 for(const value of ['Biên bản','Đợt 1','dev.cv','GET','CA_STORAGE_NO_SUCH_KEY'])assert.ok(text.includes(value));
 assert.match(supportError({status:412}),/thay đổi/);
});
test('incident commands preserve ETag and do not retry a lost response',async()=>{
 const calls=[];const api=createSigningAdminApi({request:async(path,options)=>{calls.push({path,options});throw new Error('network');}});
 await assert.rejects(()=>api.change('2','start','"a"'));assert.equal(calls.length,1);assert.equal(calls[0].options.headers['If-Match'],'"a"');
 assert.match(calls[0].path,/su-co\/2\/bat-dau$/);
 for(const method of ['renew','check','checkAll','certificates','certificate','checkRenewal'])assert.equal(api[method],undefined);
 assert.throws(()=>api.note('certificate','2','note',null,'"a"'));
});
