import assert from 'node:assert/strict';
import test from 'node:test';
import { verifyAttendance, verifySummary } from './m2-pdf.mjs';

const roster = [
  { studentCode: '001', studentName: 'An', trainingClassName: 'L1', ballotId: '1' },
  { studentCode: '002', studentName: 'Bình', trainingClassName: 'L2', ballotId: '2' },
  { studentCode: '003', studentName: 'Chi', trainingClassName: 'L2', ballotId: '3' }
];

test('the summary must contain the exact locked score, even within the same rating', () => {
  const summary = '1 001 An L1 0,0 Kém 2 002 Bình L2 2,4 Kém 3 003 Chi L2 0,0 Kém Tổng số sinh viên: 3';
  verifySummary(summary, roster, '2');
  for (const score of ['0,0', '2,4']) {
    assert.throws(() => verifySummary(summary.replace(score, '1' + score), roster, '2'), /locked class total/);
  }
});

test('attendance marks belong in the excused and unexcused columns of the right row', () => {
  const text = 'II. Danh sách sinh viên vắng mặt: Bình 002 X Chi 003 X III. Kết quả đánh giá:';
  const item = (str, x, y, width = 8) => ({ str, transform: [1, 0, 0, 1, x, y], width });
  const pages = (first, second) => new Map([[1, [
    item('Có phép', 425, 300, 42), item('Không phép', 485, 300, 64),
    item('002', 320, 270), item('X', first, 270),
    item('003', 320, 240), item('X', second, 240)
  ]]]);
  verifyAttendance(text, pages(415, 487), roster);
  assert.throws(() => verifyAttendance(text, pages(487, 415), roster), /absence column/);
});
