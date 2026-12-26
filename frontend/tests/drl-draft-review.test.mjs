import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';

const { buildRoster } = await importTs('../src/features/drl/roster/selection.ts');
const { draftSelection, skippedReasons, rosterSavedMessage } = await importTs('../src/features/drl/roster/draftReview.ts');

const group = (id, studentIds, ballotIds = []) => ({
  evaluationClassId: id, facultyId: '10', studentIds, ballotIds,
});
const saved = [group('1', ['11', '12'], ['101', '102'])];
const candidates = [group('2', ['12', '13'])];

test('draft footer counts real additions and removals even when the total is unchanged', () => {
  const roster = buildRoster(saved, candidates);
  assert.deepEqual(draftSelection(roster, new Set(['12', '13'])), {
    count: 2, classes: 2, faculties: 1, added: 1, removed: 1,
  });
  assert.deepEqual(draftSelection(roster, new Set(['12', '11'])), {
    count: 2, classes: 1, faculties: 1, added: 0, removed: 0,
  });
});

test('clearing all saved students is an edit, unlike an empty initial selection', () => {
  assert.deepEqual(draftSelection(buildRoster(saved, candidates), new Set()), {
    count: 0, classes: 0, faculties: 0, added: 0, removed: 2,
  });
  assert.equal(draftSelection(buildRoster([], candidates), new Set()).removed, 0);
});

test('confirmation separates skipped reasons, omits zero and never renders internal codes', () => {
  assert.deepEqual(skippedReasons({ ALREADY_IN_ROUND: 4, UNAVAILABLE_FOR_ROUND: 8 }),
    ['8 SV không còn đủ điều kiện', '4 SV đã có trong đợt']);
  assert.deepEqual(skippedReasons({ ALREADY_IN_ROUND: 0, OTHER: 1 }), []);
});

test('draft receipts distinguish initial save, partial edits and confirmed clearing', () => {
  const receipt = { firstSave: true, addedCount: 14287, removedCount: 0 };
  assert.equal(rosterSavedMessage(receipt, false), 'Đã lưu danh sách xét gồm 14.287 sinh viên.');
  const edit = { firstSave: false, addedCount: 0, removedCount: 10 };
  assert.equal(rosterSavedMessage(edit, false), 'Đã gỡ 10 sinh viên.');
  assert.equal(rosterSavedMessage(edit, true), 'Đã làm trống danh sách xét.');
  assert.equal(rosterSavedMessage({ ...edit, addedCount: 2 }, false), 'Đã thêm 2 và gỡ 10 sinh viên.');
});
