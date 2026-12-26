import test from 'node:test';
import assert from 'node:assert/strict';
import { summarize, matchesStage, ratioCompare } from '../src/features/drl/progress/progressView.ts';
import { collectPages } from '../src/features/drl/shared/collectPages.ts';

const rows = Array.from({ length: 396 }, (_, i) => ({
  classRoundId: String(i+1), facultyRoundId: String(1+Math.floor(i/44)), facultyName: 'Khoa ' + Math.floor(i/44),
  classCode: 'L' + i, studentCount: i < 140 ? 36 : 35, selfConfirmedCount: 30, classScoredCount: 29,
  locked: i < 350, submittedAt: i < 280 ? '2026-12-10' : null, facultySignedAt: i < 220 ? '2026-12-11' : null,
  confirmedAt: i < 180 ? '2026-12-12' : null, signedCount: i < 220 ? 5 : i < 280 ? 4 : 0,
}));
const pub = { ballotCount: 14000, classCount: 396, facultyCount: 9, confirmedCount: 180, signedCount: 220, sentCount: 280 };
const totals = { studentCount: 14000, selfConfirmedCount: 11880, classScoredCount: 11484, lockedClassCount: 350,
  confirmedClassCount: 180, signedCount: 1340 };
test('396 classes across 4 pages, 9 faculties and overlapping stage filters', async () => {
  const calls = [];
  const all = await collectPages(async page => {
    calls.push(page);
    return { items: rows.slice(page*100,page*100+100), page: { number: page, size: 100, totalElements: 396, totalPages: 4 } };
  });
  assert.deepEqual(calls,[0,1,2,3]);
  const groups = summarize(all, totals, pub);
  assert.equal(groups.length, 9);
  assert.equal(groups[0].locked, 44);
  assert.equal(groups[4].confirmed, 4);
  for (const [stage, n] of Object.entries({ self: 46, unlocked: 46, handover: 70, faculty: 60, pending: 40, confirmed: 180,
    unsent: 116, unsigned: 176, unconfirmed: 216 }))
    assert.equal(all.filter(row => matchesStage(row,stage)).length,n);
  assert.ok(ratioCompare(9,10,10,20)>0);
});
test('refuses incomplete or inconsistent progress', async () => {
  assert.throws(() => summarize([...rows.slice(1),rows[1]],totals,pub));
  assert.throws(() => summarize(rows,{...totals, signedCount: 0},pub));
  assert.throws(() => summarize(rows,totals,{...pub,sentCount: 0}));
  await assert.rejects(collectPages(async () => ({ items: [], page: {number:0,size:100,totalPages:1,totalElements:20} })));
});

test('rejects duplicate rows across pages and stops after abort', async () => {
  const page = async number => ({ items: ['same'], page: { number, size: 1, totalPages: 2, totalElements: 2 } });
  await assert.rejects(collectPages(page, { key: row => row }), /chưa khớp/);
  const controller = new AbortController();
  const calls = [];
  await assert.rejects(collectPages(index => {
    calls.push(index);
    controller.abort();
    return page(index);
  }, { signal: controller.signal }), { name: 'AbortError' });
  assert.deepEqual(calls, [0]);
});
