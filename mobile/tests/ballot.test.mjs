import test from 'node:test';
import assert from 'node:assert/strict';
import {canEdit,semester,saveAndCheck,reconcile} from '../src/drl/ballot.ts';
const detail={roundStatus:'OPEN',classLockedAt:null,selfConfirmed:false,draftState:'NOT_SAVED',
  selfStartAt:'2026-01-01T00:00:00Z',effectiveSelfDeadline:'2026-01-02T00:00:00Z',allowedActions:['update','submit']};

test('giữ thay đổi chưa ghi khi mất phản hồi, đối chiếu từng ô dù tổng không đổi',()=>{
  const old={...detail,scores:[{criterionId:'1',selfScore:'2.0'},{criterionId:'2',selfScore:'1.0'}]};
  const next={...old,scores:[{criterionId:'1',selfScore:'1.0'},{criterionId:'2',selfScore:'2.0'}]};
  assert.equal(reconcile(old,old,true),'keep');
  assert.equal(reconcile(old,next,true),'review');
  assert.equal(reconcile(old,next,false),'replace');
  assert.equal(reconcile(old,{...next,draftState:'HIDDEN'},true),'replace');
  assert.equal(reconcile(old,{...old,allowedActions:[]},true),'keep');
});

test('khung nhập mở đầu mốc, đóng đúng hạn, khóa và quyền lịch sử luôn chặn ghi',()=>{
  const now=Date.parse(detail.selfStartAt);
  assert.equal(canEdit(detail,now,'update',true),true);
  assert.equal(canEdit(detail,now,'update',false),false);
  assert.equal(canEdit(detail,Date.parse(detail.effectiveSelfDeadline),'submit',true),false);
  for(const field of [{allowedActions:[]},{draftState:'HIDDEN'},{classLockedAt:'locked'},{selfConfirmed:true},{roundStatus:'PUBLISHED'}])
    assert.equal(canEdit({...detail,...field},now,'submit',true),false);
});
test('phân loại học kỳ chính theo mã, giữ nhãn khác khi thiếu mã',()=>{
  assert.deepEqual(semester('2610'),{year:'2026–2027',half:'I'});
  assert.deepEqual(semester('2620'),{year:'2026–2027',half:'II'});
  assert.equal(semester(null).year,'Học kỳ khác');
});
test('204 rồi GET lỗi vẫn là đã ghi, mất phản hồi bắt buộc đối chiếu, không tự gửi lại',async()=>{
  for(const fail of [false,true]){
    let writes=0,reads=0;
    const result=await saveAndCheck(async()=>{writes++;if(fail)throw {status:0}},async()=>{reads++;throw Error()});
    assert.equal(result.kind,fail?'uncertain':'saved');
    assert.equal(result.detail,undefined);
    assert.equal(writes,1);
    assert.equal(reads,1);
  }
});
test('giữ lỗi điểm để sửa, đọc lại nếu xung đột, không hiện dữ liệu sau khi mất quyền',async()=>{
  let reads=0;
  const run=status=>saveAndCheck(async()=>{throw {status}},async()=>{reads++;return detail});
  assert.equal((await run(400)).kind,'invalid');
  assert.equal(reads,0);
  assert.equal((await run(409)).kind,'conflict');
  assert.equal(reads,1);
  assert.equal((await saveAndCheck(async()=>{},async()=>{throw {status:403}})).kind,'denied');
});
