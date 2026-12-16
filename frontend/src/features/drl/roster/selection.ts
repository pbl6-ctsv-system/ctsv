import type { RosterCheck, RosterInput, RosterOption, RosterSelection } from '../api/roster';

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
