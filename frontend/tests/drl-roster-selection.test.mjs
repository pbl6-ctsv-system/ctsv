import assert from 'node:assert/strict';
import test from 'node:test';

test('rechecking a changed scope only sends assignments for the remaining new classes and faculties', async () => {
  const { prepareRoster } = await import('../src/features/drl/roster/selection.ts');
  const check = {
    facultyScopes: [{ facultyId: '1', facultyRoundId: '8' }, { facultyId: '2', facultyRoundId: null }],
    classScopes: [
      { evaluationClassId: '10', classRoundId: '12' },
      { evaluationClassId: '20', classRoundId: null },
    ],
  };
  const selection = { mode: 'STUDENTS', studentIds: ['9007199254740993'] };
  const people = {
    'facultyAssignments.1.representativeStaffId': { id: '19' },
    'facultyAssignments.2.representativeStaffId': { id: '29' },
    'classAssignments.10.advisorStaffId': { id: '17' },
    'classAssignments.20.leaderStudentId': { id: '9007199254740993' },
    'classAssignments.30.leaderStudentId': { id: '39' },
  };
  const draft = prepareRoster(selection, check, people, false);
  assert.deepEqual(draft.errors, {});
  assert.deepEqual(draft.input, {
    selection,
    facultyAssignments: { 2: { representativeStaffId: '29' } },
    classAssignments: { 20: { leaderStudentId: '9007199254740993' } },
  });
  assert.deepEqual(prepareRoster(selection, check, people, true).errors, {
    'classAssignments.20.advisorStaffId': 'Chọn giáo viên chủ nhiệm.',
  });
});
