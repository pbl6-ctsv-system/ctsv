import test from 'node:test';
import assert from 'node:assert/strict';
import {academicYear,yearWindow,matchesScholarship} from '../src/features/hocbong/sponsorship/components/report-filter-model.mjs';

test('year picker can reach every supported year, including the oldest and latest boundaries',()=>{
 for(let year=1;year<=9998;year++){
  const years=yearWindow(year);
  assert.ok(years.includes(year));
  assert.equal(new Set(years).size,12);
  assert.ok(years.every(y=>y>=1&&y<=9998));
 }
 assert.equal(academicYear(1),'0001-0002');
 assert.equal(academicYear(2026),'2026-2027');
 assert.equal(academicYear(9998),'9998-9999');
});
test('scholarship suggestions accept Vietnamese without accents and independent keyword order',()=>{
 const row={title:'Học bổng sinh viên nghèo vượt khó Đà Nẵng',academicYear:'2026-2027'};
 assert.equal(matchesScholarship(row,'da nang vuot kho'),true);
 assert.equal(matchesScholarship(row,'2027 nghèo'),true);
 assert.equal(matchesScholarship(row,'','2026-2027'),true);
 assert.equal(matchesScholarship(row,'','2025-2026'),false);
 assert.equal(matchesScholarship(row,'không tồn tại'),false);
});
