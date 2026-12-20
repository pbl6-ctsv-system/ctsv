import type { RosterEdit, RosterGroup } from '../api/roster';

/** A filter determines which students a click targets, never which choices survive that click. */
export function pickStudents(
  current: ReadonlySet<string>,
  studentIds: Iterable<string>,
  select: boolean,
  locked?: ReadonlyMap<string, string>,
): Set<string> {
  const next = new Set(current);
  for (const id of studentIds) {
    if (select) next.add(id);
    else if (!locked?.has(id)) next.delete(id);
  }
  return next;
}

export function selectionDelta(
  saved: ReadonlyMap<string, string>,
  picked: ReadonlySet<string>,
): RosterEdit {
  const addStudentIds = [...picked].filter(id => !saved.has(id));
  const removeBallotIds: string[] = [];
  for (const [id, ballotId] of saved) {
    if (!picked.has(id)) removeBallotIds.push(ballotId);
  }
  return { addStudentIds, removeBallotIds };
}

/** The attachment recorded in the round prevails over today's candidate placement. */
export function buildRoster(savedGroups: RosterGroup[], candidates: RosterGroup[]) {
  const saved = new Map<string, string>();
  const students = new Map<string, RosterGroup>();
  const groups = [...savedGroups];
  for (const group of savedGroups) {
    group.studentIds.forEach((id, index) => {
      saved.set(id, group.ballotIds[index]);
      students.set(id, group);
    });
  }
  for (const group of candidates) {
    const studentIds = group.studentIds.filter(id => !saved.has(id));
    if (!studentIds.length) continue;
    for (const id of studentIds) students.set(id, group);
    groups.push({ ...group, studentIds });
  }
  const savedScope = {
    studentCount: saved.size,
    classCount: new Set(savedGroups.map(g => g.evaluationClassId)).size,
    facultyCount: new Set(savedGroups.map(g => g.facultyId)).size,
  };
  return { groups, saved, students, savedScope };
}

export type Roster = ReturnType<typeof buildRoster>;

export function selectedScope(roster: Roster, picked: ReadonlySet<string>, additionsOnly: boolean) {
  const classes = new Set<string>();
  const faculties = new Set<string>();
  let count = 0;
  for (const group of roster.groups) {
    if (additionsOnly && group.ballotIds.length) continue;
    let included = false;
    for (const id of group.studentIds) {
      if (picked.has(id)) {
        count++;
        included = true;
      }
    }
    if (included) {
      classes.add(group.evaluationClassId);
      faculties.add(group.facultyId);
    }
  }
  return { count, classes: classes.size, faculties: faculties.size };
}

export const FILTERS = ['Loại lớp', 'Khoa', 'Khóa', 'Hệ đào tạo', 'Lớp đánh giá'];
export const CURRICULA = { CN: 'Cử nhân', KS: 'Kỹ sư', UNSPECIFIED: 'Chưa xác định hệ' };
const collator = new Intl.Collator('vi', { numeric: true });
export type Filters = ReadonlySet<string>[];

export function emptyFilters(): Filters {
  return FILTERS.map(() => new Set<string>());
}

export function changeFilter(filters: Filters, index: number, value?: string): Filters {
  const next = filters.slice(0, index);
  const chosen = new Set(index === 0 || !value ? [] : filters[index]);
  if (value) {
    if (chosen.has(value)) chosen.delete(value);
    else chosen.add(value);
  }
  next.push(chosen);
  while (next.length < FILTERS.length) next.push(new Set());
  return next;
}

export interface ClassRow {
  id: string;
  name: string;
  facultyId: string;
  facultyName: string;
  type: string;
  ids: string[];
}

function typeName(kind: RosterGroup['classType']) {
  if (!kind) return 'Chưa xác định';
  return kind === 'REGULAR' ? 'Lớp chính' : 'Lớp ghép';
}

/** Each group contains students with the same class, placement, cohort and curriculum. */
export function filterRoster(groups: RosterGroup[], filters: Filters) {
  const choices = FILTERS.map(() => new Map<string, string>());
  const classes = new Map<string, ClassRow>();
  const sizes = new Map<string, number>();
  for (const group of groups) {
    const { evaluationClassId: id, facultyId, classType, cohortId, curriculumType } = group;
    sizes.set(id, (sizes.get(id) ?? 0) + group.studentIds.length);
    const name = group.evaluationClassName || 'Lớp chưa xác định';
    const facultyName = group.facultyName || 'Khoa chưa xác định';
    const type = typeName(classType);
    const values = [classType ?? '?', facultyId, cohortId ?? '?', curriculumType, id];
    const labels = [type, facultyName, group.cohortCode || 'Chưa xác định khóa', CURRICULA[curriculumType], name];
    const match = values.every((value, index) => {
      choices[index].set(value, labels[index]);
      return !filters[index].size || filters[index].has(value);
    });
    if (!match) continue;

    let row = classes.get(id);
    if (!row) {
      row = { id, name, facultyId, facultyName, type, ids: [] };
      classes.set(id, row);
    }
    if (row.type !== type) row.type = 'Nhiều loại';
    row.ids.push(...group.studentIds);
  }
  const options = choices.map((list, index) => [...list].sort(([a, labelA], [b, labelB]) => {
    if (index === 3) return collator.compare(a, b);
    return index === 2 ? collator.compare(labelB, labelA) : collator.compare(labelA, labelB);
  }));
  const rows = [...classes.values()].sort((a, b) =>
    collator.compare(a.facultyName, b.facultyName) || collator.compare(a.type, b.type) || collator.compare(a.name, b.name));
  return { rows, options, sizes };
}

export type Stage = 'all' | 'complete' | 'partial' | 'none';
export type Counts = { count: number; selected: number; locked: number };
export interface FacultyRow extends Counts {
  id: string;
  name: string;
  classes: (ClassRow & Counts)[];
}

export function groupRoster(
  rows: ClassRow[],
  picked: ReadonlySet<string> | null,
  stage: Stage,
  frozen?: ReadonlyMap<string, string>,
) {
  const totals = { count: 0, selected: 0, locked: 0, classCount: 0 };
  const faculties = new Map<string, FacultyRow>();
  for (const row of rows) {
    const count = row.ids.length;
    let selected = 0;
    let locked = 0;
    if (picked) {
      for (const id of row.ids) {
        if (picked.has(id)) selected++;
        if (frozen?.has(id)) locked++;
      }
    }
    const status = !selected ? 'none' : selected === count ? 'complete' : 'partial';
    if (stage !== 'all' && status !== stage) continue;
    let faculty = faculties.get(row.facultyId);
    if (!faculty) {
      faculty = { id: row.facultyId, name: row.facultyName, classes: [], count: 0, selected: 0, locked: 0 };
      faculties.set(row.facultyId, faculty);
    }
    faculty.classes.push({ ...row, count, selected, locked });
    totals.classCount++;
    for (const target of [totals, faculty]) {
      target.count += count;
      target.selected += selected;
      target.locked += locked;
    }
  }
  return { ...totals, faculties: [...faculties.values()] };
}

export function* visibleIds(faculties: FacultyRow[]) {
  for (const faculty of faculties) {
    for (const row of faculty.classes) yield* row.ids;
  }
}

/** Apply only the previous explicit changes, never a replacement ballot or a newly attached student. */
export function reapplyEdit(latest: ReturnType<typeof buildRoster>, edit: RosterEdit) {
  const removed = new Set(edit.removeBallotIds);
  const next = new Set<string>();
  for (const [id, ballotId] of latest.saved) {
    if (!removed.has(ballotId)) next.add(id);
  }
  for (const id of edit.addStudentIds) {
    if (latest.students.has(id)) next.add(id);
  }
  return next;
}
