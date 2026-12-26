import type { AssignmentClassroom, AssignmentFaculty, AssignmentIssue, AssignmentOverview, AssignmentPosition } from '../api/assignments';
import type { AssignmentRole } from '../api/roster';
import { foldVietnamese } from '../shared/drlUi';
import { canAssign } from './assignmentView';

export type Mode = 'all' | 'issues' | AssignmentRole;
export type IssueFilter = AssignmentIssue | '' | 'valid' | 'SIGNED' | 'SIGNING_UNVERIFIED' | 'reassign';
export const roles = ['LEADER', 'ADVISOR', 'REPRESENTATIVE'] as const;
type Group = { faculty: AssignmentFaculty; total: number; classes: AssignmentClassroom[]; issues: number };
const counts = () => ({ LEADER: 0, ADVISOR: 0, REPRESENTATIVE: 0 });

export function nextKey(queue: string[], current: string) {
  const index = queue.indexOf(current);
  return index < 0 || queue.length < 2 ? undefined : queue[(index + 1) % queue.length];
}

export function assignmentList(data: AssignmentOverview, mode: Mode, query: string,
  faculties: string[], issue: IssueFilter, selectedClasses: ReadonlySet<string> = new Set()) {
  const term = foldVietnamese(query.trim());
  const totals = counts();
  const scoped = counts();
  const groups: Group[] = [];
  const queue: string[] = [];
  const classes = new Map<string, AssignmentClassroom[]>();
  for (const row of data.classScopes) {
    const list = classes.get(row.facultyRoundId) ?? [];
    list.push(row);
    classes.set(row.facultyRoundId, list);
  }
  const matches = (value?: string | null) => foldVietnamese(value).includes(term);
  const person = (p: AssignmentPosition) => matches(p.assigned?.code) || matches(p.assigned?.name);
  const exact = (row: AssignmentClassroom) => [row.name, row.leader.assigned?.code, row.advisor.assigned?.code,
    row.leader.assigned?.name, row.advisor.assigned?.name]
    .some(value => foldVietnamese(value) === term);
  for (const faculty of data.facultyScopes) {
    const id = faculty.facultyRoundId;
    const rows = classes.get(id) ?? [];
    const included = !faculties.length || faculties.includes(id);
    const group: Group = { faculty, total: rows.length, classes: [], issues: 0 };
    // Count roles before applying the single active role, so sibling counts stay useful.
    function visit(role: AssignmentRole, position: AssignmentPosition, scope: AssignmentFaculty | AssignmentClassroom) {
      const problem = data.status === 'PUBLISHED' ? 'valid' : position.issue ?? (position.assigned ? 'valid' : 'MISSING');
      if (problem !== 'valid') totals[role]++;
      if (term || !included) return false;
      const matchesIssue = issue === 'reassign' ? scope.status === 'OPEN' && canAssign(scope.status, position)
        : issue === 'SIGNED' || issue === 'SIGNING_UNVERIFIED' ? position.blockedBy === issue
        : !issue || issue === problem;
      if (!matchesIssue) return false;
      if (selectedClasses.size && (!('classRoundId' in scope) || !selectedClasses.has(scope.classRoundId))) return false;
      if (problem !== 'valid') scoped[role]++;
      if (mode !== 'all' && (problem === 'valid' || (mode !== 'issues' && mode !== role))) return false;
      if (problem !== 'valid') {
        group.issues++;
        if (mode !== 'all' && scope.status === 'DRAFT' && canAssign(scope.status, position)) {
          queue.push(role + ':' + ('classRoundId' in scope ? scope.classRoundId : scope.facultyRoundId));
        }
      }
      return true;
    }
    const representative = visit('REPRESENTATIVE', faculty.representative, faculty);
    for (const row of rows) {
      const leader = visit('LEADER', row.leader, row);
      const advisor = visit('ADVISOR', row.advisor, row);
      if (term ? matches(faculty.name) || matches(row.name) || person(row.leader) || person(row.advisor)
        : leader || advisor) group.classes.push(row);
    }
    if (term) group.classes.sort((a,b) => Number(exact(b)) - Number(exact(a)));
    if (group.classes.length || (term ? person(faculty.representative) || matches(faculty.name) : representative)) {
      groups.push(group);
    }
  }
  if (term) {
    const first = (group: Group) => (group.classes.length > 0 && exact(group.classes[0]))
      || [group.faculty.name, group.faculty.representative.assigned?.code, group.faculty.representative.assigned?.name]
        .some(value => foldVietnamese(value) === term);
    groups.sort((a,b) => Number(first(b)) - Number(first(a)));
  }
  return { groups, counts: scoped, totals, queue };
}
