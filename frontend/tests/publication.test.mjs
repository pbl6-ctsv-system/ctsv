import {test} from 'node:test';import assert from 'node:assert/strict';
import {createPublicationApi} from '../src/features/mghp/publication/api.mjs';
import {publicationLabel,portalLabel,publicationError} from '../src/features/mghp/publication/model.mjs';
import {visibleNavigation,resolveRoute} from '../src/app/navigation/modules.mjs';
test('Published, ready and blocked are different from Portal delivery',()=>{
 assert.equal(publicationLabel({publication:{},canPublish:false}),'Đã công bố');assert.equal(publicationLabel({canPublish:true}),'Sẵn sàng công bố');assert.equal(publicationLabel({canPublish:false}),'Chưa đủ điều kiện');assert.notEqual(portalLabel('pending'),portalLabel('ready'));
});
test('Round completion is distinct from committed publication and pending Portal',()=>{
 assert.equal(publicationLabel({publication:{},portalStatus:'pending',round:{status:'closed'}}),'Đã công bố — đang cập nhật Portal');
 assert.equal(publicationLabel({publication:{},portalStatus:'ready',round:{status:'closed'}}),'Đã công bố — đang hoàn tất đợt');
 assert.equal(publicationLabel({publication:{},portalStatus:'ready',round:{status:'completed'}}),'Đợt đã hoàn tất');
});
test('An uncertain write is never automatically retried',async()=>{
 let calls=0;const api=createPublicationApi({request:async()=>{calls++;throw new TypeError('connection lost');}});
 await assert.rejects(api.publish('1',{code:'MGHP-CB-1'},'"tag"'));assert.equal(calls,1);assert.match(publicationError(new TypeError()),/đọc lại trạng thái/);
});
test('Publication sends one strict command with the context ETag',async()=>{
 let saved;const api=createPublicationApi({request:async(path,options)=>{saved={path,options};return {status:201,json:async()=>({id:'2'})};}});
 const r=await api.publish('12',{code:'MGHP-CB-12',publicNote:null},'"context"');assert.equal(r.created,true);assert.equal(saved.options.headers['If-Match'],'"context"');assert.deepEqual(JSON.parse(saved.options.body),{code:'MGHP-CB-12',publicNote:null});
});
test('Publication and student results have distinct live capability routes',()=>{
 const cv={mghpSpecialist:true},sv={student:true},admin={ctsvRoleAdmin:true};
 assert(visibleNavigation([],cv).some(x=>x.path==='/mghp/cong-bo'));assert(!visibleNavigation([],sv).some(x=>x.path==='/mghp/cong-bo'));
 assert.equal(resolveRoute('/mghp/cong-bo',[],sv).kind,'denied');assert.equal(resolveRoute('/mghp/cong-bo',[],admin).kind,'denied');assert.equal(resolveRoute('/mghp/ket-qua-cua-toi',[],sv).entry.view,'own-results');
});
