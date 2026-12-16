import type { RosterCheck, RosterClass, RosterFilter, RosterInput, RosterOption, RosterSelection } from '../api/roster';

export type Intent = 'students' | 'classes' | 'all';

// Only use a group command when it represents the entire selection, including other pages.
export function rosterRequest(
  ids: ReadonlySet<string>, classes: RosterClass[], filter: RosterFilter, intent: Intent,
): RosterSelection | undefined {
  if (!ids.size) return undefined;
  if (intent !== 'students') {
    const matching = classes.filter(row =>
      (!filter.facultyId || row.facultyId === filter.facultyId) &&
      (!filter.evaluationClassId || row.evaluationClassId === filter.evaluationClassId));
    const whole = classes.filter(row =>
      row.eligibleStudentIds.length && row.eligibleStudentIds.every(id => ids.has(id)));
    const covered = whole.reduce((n, row) => n + row.eligibleStudentIds.length, 0);
    if (covered === ids.size) {
      const inScope = whole.every(row => matching.includes(row));
      if (intent === 'all' && inScope && matching.every(row => row.eligibleStudentIds.every(id => ids.has(id)))) {
        return { mode: 'ALL_FILTERED', filter };
      }
      if (whole.length <= 10000) {
        const groupFilter = { ...filter };
        if (!inScope) {
          delete groupFilter.facultyId;
          delete groupFilter.evaluationClassId;
        }
        return { mode: 'CLASSES_IN_FILTER', filter: groupFilter, evaluationClassIds: whole.map(row => row.evaluationClassId) };
      }
    }
  }
  return ids.size <= 10000 ? { mode: 'STUDENTS', studentIds: [...ids] } : undefined;
}

export function prepareRoster(
  selection: RosterSelection, check: RosterCheck, people: Record<string, RosterOption>, required: boolean,
) {
  const input: RosterInput = { selection };
  const errors: Record<string, string> = {};

  for (const { facultyId, facultyRoundId } of check.facultyScopes) {
    if (facultyRoundId !== null) continue;
    const field = `facultyAssignments.${facultyId}.representativeStaffId`;
    const id = people[field]?.id;
    if (id) {
      input.facultyAssignments ??= {};
      input.facultyAssignments[facultyId] = { representativeStaffId: id };
    } else if (required) {
      errors[field] = 'Chọn đại diện Khoa.';
    }
  }
  for (const { evaluationClassId, classRoundId } of check.classScopes) {
    if (classRoundId !== null) continue;
    const leader = `classAssignments.${evaluationClassId}.leaderStudentId`;
    const advisor = `classAssignments.${evaluationClassId}.advisorStaffId`;
    const leaderStudentId = people[leader]?.id;
    const advisorStaffId = people[advisor]?.id;
    if (leaderStudentId || advisorStaffId) {
      input.classAssignments ??= {};
      input.classAssignments[evaluationClassId] = {
        ...(leaderStudentId && { leaderStudentId }),
        ...(advisorStaffId && { advisorStaffId }),
      };
    }
    if (required && !leaderStudentId) errors[leader] = 'Chọn lớp trưởng.';
    if (required && !advisorStaffId) errors[advisor] = 'Chọn giáo viên chủ nhiệm.';
  }
  return { input, errors };
}
