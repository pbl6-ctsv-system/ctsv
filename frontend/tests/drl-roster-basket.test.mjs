import test from 'node:test';
import assert from 'node:assert/strict';
import * as model from '../src/features/drl/roster/selection.ts';

const a = { evaluationClassId: '9007199254740995', facultyId: '9', eligibleStudentIds: ['1', '2'] };
const b = { evaluationClassId: '21', facultyId: '10', eligibleStudentIds: ['3', '4'] };

test('B2 · mixed selection across faculties never widens a partial class or limits it to the last filter', () => {
  const selected = new Set(['1', '2', '3']);
  assert.deepEqual(model.rosterRequest(selected, [b], { facultyId: '10' }, 'classes'),
    { mode: 'STUDENTS', studentIds: ['1','2','3'] });
  assert.deepEqual(model.rosterRequest(selected, [a,b], {}, 'classes'),
    { mode: 'STUDENTS', studentIds: ['1','2','3'] });
});

test('B2 · school-wide selection uses one command and a partial selection cannot bypass the ID limit', () => {
  const ids = Array.from({length: 10002}, (_, i) => String(i + 1));
  const rows = [{ ...a, eligibleStudentIds: ids }];
  assert.deepEqual(model.rosterRequest(new Set(ids), rows, {}, 'all'), { mode: 'ALL_FILTERED', filter: {} });
  assert.equal(model.rosterRequest(new Set(ids.slice(1)), rows, {}, 'classes'), undefined);
  assert.deepEqual(model.rosterRequest(new Set(['1','2']), [a,b], {facultyId: '9'}, 'classes'),
    { mode: 'CLASSES_IN_FILTER', filter: {facultyId: '9'}, evaluationClassIds: ['9007199254740995'] });
});

test('B2 · whole classes from multiple faculties preserve cohort and never widen to an entire cohort', () => {
  const ids = Array.from({ length: 10001 }, (_, i) => String(i + 3));
  const rows = [a, { ...b, eligibleStudentIds: ids }];
  assert.deepEqual(model.rosterRequest(new Set(['1', '2', ...ids]), rows,
    { facultyId: '10', cohortId: '17' }, 'all'), { mode: 'CLASSES_IN_FILTER',
    filter: { cohortId: '17' }, evaluationClassIds: ['9007199254740995', '21'] });
});
