import test from 'node:test';
import assert from 'node:assert/strict';
import {filters,signing,confirmation} from '../src/drl/progress.ts';

test('tiến độ xác nhận tính trên toàn lớp, độc lập với lọc và chốt lớp',()=>{
  assert.deepEqual(confirmation({studentCount:40,selfConfirmedCount:32,completedCount:0}),{remaining:8,percent:80});
  assert.deepEqual(confirmation({studentCount:3,selfConfirmedCount:2}),{remaining:1,percent:67});
  assert.deepEqual(confirmation({studentCount:0,selfConfirmedCount:0}),{remaining:0,percent:null});
  assert.equal(confirmation({studentCount:400,selfConfirmedCount:399}).percent,99);
});

test('trước khung chỉ có hai bộ lọc, trạng thái ký chưa biết không suy thành đã ký',()=>{
  assert.deepEqual(filters(false).map(([id])=>id),['ALL','WAITING_SELF']);
  assert.equal(filters(true).length,5);
  assert.equal(signing(null),'Chưa xác định');
  assert.equal(signing('SIGNED'),'Đã ký');
  assert.notEqual(signing('PENDING_SAVE'),'Đã ký');
  assert.notEqual(signing('PENDING_RECONCILIATION'),'Đã ký');
});
