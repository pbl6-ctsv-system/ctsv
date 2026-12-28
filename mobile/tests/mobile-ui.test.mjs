import test from 'node:test';
import assert from 'node:assert/strict';
import {tileSide} from '../src/home/layout.ts';
test('mỗi ô bằng nửa chiều rộng lưới trừ khe, kể cả ô lẻ',()=>{
  for(const width of [280,350,371,640]){
    const side=tileSide(width,1.5);
    assert.ok(2*side+12<=width&&2*side+12>width-2);
  }
});
import {cardState} from '../src/drl/card.ts';
test('thao tác theo quyền, hạn chỉ để hiển thị',()=>{
 const item={allowedActions:['update'],draftState:'SAVED',effectiveSelfDeadline:'2025-01-01T00:00:00Z'};
 assert.equal(cardState(item).action,'Tiếp tục đánh giá');
 assert.equal(cardState({...item,allowedActions:[]}).label,'Đã hết hạn');
 assert.equal(cardState({...item,selfConfirmed:true}).action,'Xem phiếu');
 assert.equal(cardState({...item,classLockedAt:'now'}).label,'Lớp đã chốt');
 assert.equal(cardState({...item,published:true}).action,'Xem kết quả');
});
test('lưới gọn ba cột khi đủ chỗ và trở về hai cột với chữ lớn',()=>{
 assert.equal(tileSide(360,1),112);
 assert.equal(tileSide(360,1.3),174);
});
import {entryPlan} from '../src/drl/entry-plan.ts';
test('tiến độ tính 0 là đã chấm, chuyển ô qua nhóm và bỏ dòng hướng dẫn',()=>{
 const groups=[{groupId:'a',criteria:[{criterionId:'1',kind:'SCORING'},{criterionId:'2',kind:'GUIDANCE'}]},
 {groupId:'b',criteria:[{criterionId:'3',kind:'SCORING'}]}];
 const plan=entryPlan(groups,{'1':'0','3':''});
 assert.equal(plan.filled,1); assert.equal(plan.total,2);
 assert.equal(plan.empty,'3');assert.equal(plan.next('1'),'3');assert.equal(plan.next('3'),undefined);
});
import {resultColumns} from '../src/drl/result-model.ts';
test('trước công bố vẫn hiện điểm cuối đã điều chỉnh về 0 và giữ riêng điểm lớp',()=>{
 const item={draftState:'CONFIRMED',selfTotal:'85.0',classTotal:'82.5',officeTotal:'0.0',finalScore:'0.0',published:false};
 assert.deepEqual(resultColumns(item).map(c=>c.value),['85,0','82,5','0,0']);
 assert.equal(resultColumns({...item,published:true})[2].value,'0,0');
});
test('phiếu chưa từng lưu chỉ hiện tổng đối chiếu 0 khi máy chủ đã trả 0',()=>{
 const item={draftState:'NOT_SAVED',selfTotal:null,classTotal:null,officeTotal:null,finalScore:null,published:false};
 assert.deepEqual(resultColumns(item),[]);
 assert.deepEqual(resultColumns({...item,selfTotal:'0.0'}).map(c=>c.value),['0,0','—']);
});
