import type { AssignmentClassroom, AssignmentFaculty, AssignmentOverview, AssignmentPosition } from '../api/assignments';
import type { RoundStatus } from '../api/rounds';

export function facultyName(row: AssignmentFaculty) {
  const label = row.name?.trim();
  return !label ? 'Khoa chưa có tên' : /^khoa\s/i.test(label) ? label : 'Khoa ' + label;
}

export function canAssign(status: RoundStatus, position: AssignmentPosition): boolean {
  return status !== 'PUBLISHED' && !position.blockedBy && position.issue !== 'SCOPE_CHANGED'
    && position.allowedActions.includes(status === 'DRAFT' ? 'update' : 'reassign');
}

function needsAttention(position: AssignmentPosition) {
  return !position.assigned || !!position.issue;
}

export function replaceScope(current: AssignmentOverview, saved: AssignmentClassroom | AssignmentFaculty) {
  return 'classRoundId' in saved
    ? { ...current, classScopes: current.classScopes.map(c => c.classRoundId === saved.classRoundId ? saved : c) }
    : { ...current, facultyScopes: current.facultyScopes.map(f => f.facultyRoundId === saved.facultyRoundId ? saved : f) };
}

export function countAssignmentIssues(data: AssignmentOverview) {
  if (data.status === 'PUBLISHED') return 0;
  let count = 0;
  for (const faculty of data.facultyScopes) count += Number(needsAttention(faculty.representative));
  for (const row of data.classScopes) count += Number(needsAttention(row.leader)) + Number(needsAttention(row.advisor));
  return count;
}
