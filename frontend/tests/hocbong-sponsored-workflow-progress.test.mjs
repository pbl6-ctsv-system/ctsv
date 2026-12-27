import {test} from 'node:test';
import assert from 'node:assert/strict';
import {workflowProgress} from '../src/features/hocbong/sponsorship/council/workflow-progress.mjs';
const facts={available:true,published:false,awardsSigned:false,minutesSigned:false,confirmed:false,frozen:false};
test('unknown/forbidden Council data never invents workflow progress',()=>{
 assert.equal(workflowProgress({...facts,available:false}),null);
 assert.equal(workflowProgress({...facts,available:false,published:true}),null);
});
for(const [flag,id,label,completed] of [
 [null,'ho-so','Đang tiếp nhận và xử lý hồ sơ',0],
 ['frozen','ket-qua-hoi-dong','Đã chốt danh sách trình Hội đồng',2],
 ['confirmed','ky-bien-ban','Kết quả Hội đồng đã xác nhận',3],
 ['minutesSigned','danh-sach-nhan','Biên bản đã đủ chữ ký',4],
 ['awardsSigned','cong-bo','Danh sách đã đủ chữ ký',5],
 ['published','cong-bo','Đã công bố kết quả',6],
])test('persisted milestone '+(flag??'intake')+' points at the next work step',()=>{
 assert.deepEqual(workflowProgress({...facts,...(flag?{[flag]:true}:{})}),{id,label,completed});
});
test('the highest known persisted milestone wins',()=>{
 assert.deepEqual(workflowProgress({...facts,frozen:true,confirmed:true,minutesSigned:true,awardsSigned:true,published:true}),{id:'cong-bo',label:'Đã công bố kết quả',completed:6});
});
