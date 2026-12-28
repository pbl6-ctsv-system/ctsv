import test from 'node:test';
import assert from 'node:assert/strict';
import {entryPlan} from '../src/drl/entry-plan.ts';

test('gợi ý gắn đúng tiêu chí cha dù không liền nhau, giữ thứ tự và không tính vào tiến độ',()=>{
  const groups=[{criteria:[
    {kind:'SCORING',criterionId:'1'}, {kind:'SCORING',criterionId:'2'},
    {kind:'GUIDANCE',parentCriterionId:'1',content:'A'},
    {kind:'GUIDANCE',parentCriterionId:'1',content:'B'},
  ]}];
  const plan=entryPlan(groups,{'1':'0'});
  assert.deepEqual(plan.hints.get('1'),['A','B']);
  assert.equal(plan.hints.has('2'),false);
  assert.equal(plan.total,2);
  assert.equal(plan.next('1'),'2');
  assert.equal(plan.next('2'),undefined);
});
