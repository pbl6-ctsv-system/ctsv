import test from 'node:test';
import assert from 'node:assert/strict';
import {initialValues,evaluate,displayScore} from '../src/drl/score.ts';

function fixture() {
  const scoring = id => ({criterionId:id,kind:'SCORING',maxScore:'5.0'});
  return {
    form:{maxScore:'10.0',groups:[
      {groupId:'11',maxScore:'7.0',criteria:[
        scoring('1'),{kind:'GUIDANCE',criterionId:'8',parentCriterionId:'1',maxScore:null},scoring('2')
      ]},
      {groupId:'12',maxScore:'5.0',criteria:[scoring('3')]}
    ]},
    scores:[{criterionId:'3',selfScore:null},{criterionId:'2',selfScore:'0.0'},{criterionId:'1',selfScore:'2.4'}]
  };
}

test('phục hồi điểm đã lưu theo ID, phân biệt điểm 0 và ô chưa nhập',()=>{
  const detail=fixture();
  const values=initialValues(detail);
  assert.deepEqual(values,{'1':'2,4','2':'0,0','3':''});
  const result=evaluate(detail,values);
  assert.equal(result.valid,true);
  assert.equal(result.empty,1);
  assert.deepEqual(result.payload.scores,[
    {criterionId:'1',selfScore:'2.4'},{criterionId:'2',selfScore:'0.0'},{criterionId:'3',selfScore:null}
  ]);
});

test('làm tròn từng ô một lần, giữ chuỗi gốc khi gửi và loại hướng dẫn',()=>{
  const values=Object.freeze({'1':'002,35','2':'0.05','3':'1.14','8':'999'});
  const result=evaluate(fixture(),values);
  assert.equal(result.valid,true);
  assert.equal(result.empty,0);
  assert.equal(result.total,'3,6');
  assert.deepEqual(result.groupTotals,{'11':'2,5','12':'1,1'});
  assert.deepEqual(result.payload.scores,[
    {criterionId:'1',selfScore:'002.35'},{criterionId:'2',selfScore:'0.05'},{criterionId:'3',selfScore:'1.14'}
  ]);
  assert.equal(displayScore(values['1'],'5.0'),'2,4');
  assert.equal(displayScore('0','5.0'),'0,0');
  assert.equal(displayScore('','5.0'),'');
});

test('ô trống còn nguyên null trong payload kể cả khi không có khóa trong values',()=>{
  const result=evaluate(fixture(),{});
  assert.equal(result.valid,true);
  assert.equal(result.empty,3);
  assert.equal(result.total,'0,0');
  assert.deepEqual(result.payload.scores.map(row=>row.selfScore),[null,null,null]);
});

test('không nhận số âm, khoảng trắng, dấu thừa hoặc hơn hai chữ số lẻ ở ô chưa rời',()=>{
  for(const raw of [' ',' 0','0 ','1\n','-1','+1','2e0','0.000','2,345','2,','1.2,3','.5','NaN','Infinity']){
    const result=evaluate(fixture(),{'1':raw});
    assert.equal(result.valid,false,JSON.stringify(raw));
    assert.ok(result.errors['1']);
    assert.equal(result.total,'—');
    assert.equal(result.groupTotals['11'],'—');
    assert.equal(displayScore(raw,'5'),raw);
  }
});

test('so sánh chuỗi chính xác với trần cả trước và sau làm tròn',()=>{
  const detail=fixture();
  detail.form.groups[0].criteria[2].maxScore='2.35';
  const invalid=evaluate(detail,{'1':'5,04','2':'2.35','3':'99999999999999999999999'});
  assert.deepEqual(Object.keys(invalid.errors),['1','2','3']);
  assert.equal(displayScore('2,35','2.35'),'2,35');
  assert.equal(displayScore('2,34','2.35'),'2,3');
  assert.equal(evaluate(detail,{'1':'4.65','2':'2.34'}).total,'7,0');
});

test('tổng từ điểm từng ô đã làm tròn không được vượt trần nhóm hoặc trần phiếu gốc',()=>{
  const detail=fixture();
  const group=evaluate(detail,{'1':'3.55','2':'3,45'});
  assert.equal(group.valid,false);
  assert.ok(group.errors['group:11']);
  assert.equal(group.groupTotals['11'],'—');
  detail.form.maxScore='9.99';
  const ballot=evaluate(detail,{'1':'4','2':'3','3':'3'});
  assert.equal(ballot.valid,false);
  assert.ok(ballot.errors.ballot);
  assert.equal(ballot.total,'—');
  assert.equal(ballot.groupTotals['11'],'7,0');
  assert.equal(evaluate(fixture(),{'1':'4','2':'3','3':'3'}).valid,true);
});
