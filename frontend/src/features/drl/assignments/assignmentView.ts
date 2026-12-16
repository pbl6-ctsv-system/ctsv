import type { AssignmentOverview, AssignmentPosition, ClassScope, FacultyScope } from '../api/assignments';
import { scopeKey, scopeName } from './assignmentLabels';

export interface AssignmentFilters {
  faculty: string;
  keyword: string;
  status: string;
  page: number;
}

export const initialFilters: AssignmentFilters = { faculty: '', keyword: '', status: '', page: 0 };

export function plainText(value: string) {
  return value.trim().toLowerCase().normalize('NFD').replace(/[\u0300-\u036f]/g, '').replace(/đ/g, 'd');
}

function personText(position: AssignmentPosition) {
  const person = position.assigned ?? position.suggested;
  return person ? [person.name, person.code].join(' ') : '';
}

function complete(faculty: FacultyScope, row: ClassScope) {
  return !faculty.representative.issue && !row.leader.issue && !row.advisor.issue;
}

export function assignmentView(overview: AssignmentOverview, dirty: string[], filters: AssignmentFilters) {
  const byFaculty = new Map<string, ClassScope[]>();
  for (const row of overview.classScopes) {
    const list = byFaculty.get(row.facultyRoundId) ?? [];
    list.push(row);
    byFaculty.set(row.facultyRoundId, list);
  }
  const faculties = overview.facultyScopes.map(faculty => {
    const classes = byFaculty.get(faculty.facultyRoundId) ?? [];
    const ready = classes.filter(row => complete(faculty, row)).length;
    return { faculty, classes, ready, total: classes.length };
  });
  const remaining = overview.facultyScopes.filter(row => row.representative.issue).length +
    overview.classScopes.reduce((n, row) => n + Number(!!row.leader.issue) + Number(!!row.advisor.issue), 0);
  const keyword = plainText(filters.keyword);
  const drafts = new Set(dirty);
  let totalElements = 0;
  let students = 0;
  const filtered = [];
  for (const group of faculties) {
    const { faculty } = group;
    if (filters.faculty && filters.faculty !== faculty.facultyRoundId) continue;
    const matchFaculty = !keyword || plainText(scopeName(faculty) + ' ' + personText(faculty.representative)).includes(keyword);
    const draft = drafts.has(scopeKey(faculty));
    const classes = group.classes.filter(row => {
      if (filters.status === 'draft' && !draft && !drafts.has(scopeKey(row))) return false;
      if (filters.status === 'ready' && !complete(faculty, row)) return false;
      if (filters.status === 'pending' && complete(faculty, row)) return false;
      return matchFaculty || plainText([scopeName(row), personText(row.leader), personText(row.advisor)].join(' ')).includes(keyword);
    });
    if (!classes.length) continue;
    filtered.push({ ...group, classes, offset: totalElements });
    totalElements += classes.length;
    students += classes.reduce((n, row) => n + row.ballotCount, 0);
  }

  const size = 10;
  const totalPages = Math.ceil(totalElements / size);
  const number = Math.min(filters.page, Math.max(0, totalPages - 1));
  const start = number * size;
  const groups = filtered.filter(group => group.offset < start + size && group.offset + group.classes.length > start)
    .map(group => ({ ...group, classes: group.classes.slice(Math.max(0, start - group.offset), start + size - group.offset) }));
  return { faculties, groups, remaining, students, facultyCount: filtered.length,
    page: { number, size, totalPages, totalElements } };
}
