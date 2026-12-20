import type { AssignmentClassroom, AssignmentFaculty, AssignmentOverview, AssignmentPosition } from '../api/assignments';
import type { RoundStatus } from '../api/rounds';

export function canAssign(status: RoundStatus, position: AssignmentPosition): boolean {
  return status !== 'PUBLISHED' && !position.blockedBy && position.issue !== 'SCOPE_CHANGED'
    && position.allowedActions.includes(status === 'DRAFT' ? 'update' : 'reassign');
}

function needsAttention(position: AssignmentPosition) {
  return !position.assigned || !!position.issue;
}

export function countAssignmentIssues(data: AssignmentOverview) {
  if (data.status === 'PUBLISHED') return 0;
  let count = 0;
  for (const faculty of data.facultyScopes) count += Number(needsAttention(faculty.representative));
  for (const row of data.classScopes) count += Number(needsAttention(row.leader)) + Number(needsAttention(row.advisor));
  return count;
}

export function groupAssignments(data: AssignmentOverview, onlyIssues: boolean, facultyId: string, classId: string) {
  const groups = new Map<string, { faculty: AssignmentFaculty; classes: AssignmentClassroom[] }>();
  const selectedClass = classId && data.classScopes.find(row => row.classRoundId === classId);
  for (const faculty of data.facultyScopes) {
    if (facultyId && faculty.facultyRoundId !== facultyId) continue;
    if (classId && (!selectedClass || selectedClass.facultyRoundId !== faculty.facultyRoundId)) continue;
    groups.set(faculty.facultyRoundId, { faculty, classes: [] });
  }
  for (const row of data.classScopes) {
    if (classId && row.classRoundId !== classId) continue;
    if (onlyIssues && !needsAttention(row.leader) && !needsAttention(row.advisor)) continue;
    groups.get(row.facultyRoundId)?.classes.push(row);
  }
  return [...groups.values()].filter(row => row.classes.length || (onlyIssues && needsAttention(row.faculty.representative)));
}
