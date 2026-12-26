import test from 'node:test';
import assert from 'node:assert/strict';
import {filters,signing} from '../src/drl/progress.ts';

test('trước khung chỉ có hai bộ lọc, trạng thái ký chưa biết không suy thành đã ký',()=>{
  assert.deepEqual(filters(false).map(([id])=>id),['ALL','WAITING_SELF']);
  assert.equal(filters(true).length,5);
  assert.equal(signing(null),'Chưa xác định');
  assert.equal(signing('SIGNED'),'Đã ký');
  assert.notEqual(signing('PENDING_SAVE'),'Đã ký');
  assert.notEqual(signing('PENDING_RECONCILIATION'),'Đã ký');
});
