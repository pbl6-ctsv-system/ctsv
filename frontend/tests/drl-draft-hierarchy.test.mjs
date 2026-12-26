import assert from 'node:assert/strict';
import test from 'node:test';
import { changeDraftFilter, emptyFilters, filterRoster, groupRoster, draftExpansion, visibleIds } from '../src/features/drl/roster/selection.ts';

function group(id, faculty, year, course, studentId = id) {
  return {
    evaluationClassId: id, evaluationClassName: '22T' + id, facultyId: faculty, facultyName: faculty,
    cohortId: year, cohortCode: year, curriculumType: course, classType: 'REGULAR',
    studentIds: [studentId], ballotIds: [],
  };
}

test('DRAFT keeps compatible downstream filters, drops only invalid values, and reports affected fields', () => {
  const groups = [group('1', 'A', '22', 'CN'), group('2', 'B', '23', 'KS'), group('1', 'A', '23', 'KS', '3')];
  const initial = [[], ['A', 'B'], ['22', '23'], ['CN', 'KS'], ['1', '2']].map(ids => new Set(ids));
  const { filters, removed } = changeDraftFilter(groups, initial, 1, 'B');
  assert.deepEqual(filters.map(s => [...s]), [[], ['A'], ['22', '23'], ['CN', 'KS'], ['1']]);
  assert.deepEqual(removed, ['Lớp đánh giá']);
  const restricted = changeDraftFilter(groups, filters, 2, '23');
  assert.deepEqual(restricted.removed, ['Hệ đào tạo']);
  const { rows, sizes } = filterRoster(groups, restricted.filters);
  assert.equal(sizes.get('1'), 2);
  assert.deepEqual([...visibleIds(groupRoster(rows, null).faculties)], ['1']);
  assert.deepEqual(changeDraftFilter(groups, restricted.filters, 1).filters.map(s => [...s]),
    [[], [], ['22'], ['CN'], ['1']]);
  assert.equal(initial[1].size, 2);
});

test('DRAFT orders regular classes naturally before combined, mixed and unknown classes', () => {
  const cls = id => group(id, 'A', '22', 'CN');
  const groups = [cls('10'), cls('2'), { ...cls('1'), classType: null },
    { ...cls('4'), classType: 'COMBINED' }, cls('3'), { ...cls('3'), classType: 'COMBINED', studentIds: ['31'] }];
  const rows = filterRoster(groups, emptyFilters(), true).rows;
  assert.deepEqual(rows.map(row => row.id), ['2', '10', '4', '3', '1']);
});

test('DRAFT expands small, single faculty and explicit class results only while filtering', () => {
  const filters = emptyFilters();
  const view = { faculties: [{ id: 'A' }, { id: 'B' }], classCount: 10 };
  assert.deepEqual([...draftExpansion(filters, view)], []);
  filters[1] = new Set(['A', 'B']);
  assert.deepEqual([...draftExpansion(filters, view)], ['A', 'B']);
  view.classCount = 11;
  assert.deepEqual([...draftExpansion(filters, view)], []);
  assert.deepEqual([...draftExpansion(filters, { ...view, faculties: [{ id: 'A' }] })], ['A']);
  filters[4] = new Set(['1']);
  assert.deepEqual([...draftExpansion(filters, view)], ['A', 'B']);
});
