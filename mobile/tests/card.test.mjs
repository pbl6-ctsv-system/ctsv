import test from 'node:test';
import assert from 'node:assert/strict';
import {cardState, historyGroups, tabTitle} from '../src/drl/card.ts';

test('ẩn số lượng khi tải hoặc lỗi, phân biệt danh sách rỗng',()=>{
  assert.equal(tabTitle('ACTIVE',undefined),'Hiện hành');
  assert.equal(tabTitle('HISTORY',null),'Lịch sử');
  assert.equal(tabTitle('ACTIVE',[]),'Hiện hành (0)');
  assert.equal(tabTitle('HISTORY',[{},{}]),'Lịch sử (2)');
});

test('không hiện thao tác chấm khi chỉ được đọc, dù phiếu còn mở',()=>{
  const row={draftState:'SAVED',allowedActions:['update','submit']};
  assert.equal(cardState(row,false).action,'Xem phiếu');
  assert.equal(cardState(row,true).action,'Tiếp tục đánh giá');
});

test('lọc năm và kỳ trước phân trang, không loại kỳ lạ khi bỏ lọc',()=>{
  const items=['2510','2520','2610',null].map(semesterCode=>({semesterCode}));
  const result=historyGroups(items,'','I');
  assert.deepEqual(result.years,['2026–2027','2025–2026','Học kỳ khác']);
  assert.deepEqual(result.matching,[items[0],items[2]]);
  assert.deepEqual(historyGroups(items,'2025–2026','II').matching,[items[1]]);
  assert.deepEqual(historyGroups(items,'','').matching,items);
  assert.deepEqual(historyGroups(items,'2020–2021','').matching,items);
});
