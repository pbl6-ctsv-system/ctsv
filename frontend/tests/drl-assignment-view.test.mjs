import assert from 'node:assert/strict';
import test from 'node:test';
import { registerHooks } from 'node:module';

const resolver = registerHooks({
  resolve(specifier, context, next) {
    const local = ['./assignmentLabels', '../../../shared/api/error-message'];
    return next(local.includes(specifier) ? specifier + '.ts' : specifier, context);
  },
});
const assignments = await import('../src/features/drl/assignments/assignmentView.ts');
const { scopeName } = await import('../src/features/drl/assignments/assignmentLabels.ts');
resolver.deregister();

const assigned = { assigned: { name: 'Lê An', code: 'NV07' }, suggested: null, issue: null };
const suggested = { assigned: null, suggested: { name: 'Đặng Thùy', code: 'GV08' }, issue: 'MISSING' };
const facultyScopes = [
  { facultyRoundId: '3', facultyId: '99', name: 'Cơ khí', representative: assigned },
  { facultyRoundId: '8', facultyId: '11', name: 'Điện', representative: suggested },
];
const classScopes = Array.from({ length: 12 }, (_, i) => ({
  classRoundId: String(41 + i), facultyRoundId: i < 11 ? '3' : '8', name: '23CK' + (i + 1),
  ballotCount: 20, leader: assigned, advisor: i === 1 ? suggested : assigned,
}));
const overview = { facultyScopes, classScopes, ballotCount: 240, status: 'DRAFT' };
test('tên Khoa chỉ có một tiền tố khi nguồn viết tắt hoặc đã ghi đầy đủ', () => {
  const label = name => scopeName({ ...facultyScopes[0], name });
  assert.equal(label('K. Kiến trúc'), 'Khoa Kiến trúc');
  assert.equal(label('K. Công nghệ Thông tin'), 'Khoa Công nghệ Thông tin');
  assert.equal(label('Khoa Điện'), 'Khoa Điện');
  assert.equal(label('Cơ khí'), 'Khoa Cơ khí');
  assert.equal(label(null), 'Khoa 99');
  assert.equal(scopeName(classScopes[0]), 'Lớp 23CK1');
});

const view = changes => assignments.assignmentView(overview, ['class:43', 'faculty:8'], {
  faculty: '', keyword: '', status: '', page: 0, ...changes,
});

test('page size counts classes, not faculty headers, and missing faculty positions are counted only once', () => {
  const first = view({});
  assert.equal(first.groups.length, 1);
  assert.equal(first.groups[0].classes.length, 10);
  assert.equal(first.remaining, 2);
  assert.deepEqual(first.faculties.map(item => [item.ready, item.total]), [[10, 11], [0, 1]]);
  assert.deepEqual(view({ page: 1 }).groups.map(group => group.classes.map(row => row.classRoundId)), [['51'], ['52']]);
});

const ids = query => view(query).groups.flatMap(group => group.classes.map(row => row.classRoundId));

test('search intersects faculty, class and role filters before paging and handles Vietnamese accents', () => {
  assert.deepEqual(ids({ keyword: '  dang thuy ' }), ['42', '52']);
  assert.deepEqual(ids({ keyword: 'GV08', faculty: '3' }), ['42']);
  assert.deepEqual(ids({ keyword: '23ck12', faculty: '3' }), []);
  assert.deepEqual(ids({ keyword: 'dien', page: 4 }), ['52']);
  assert.equal(view({ faculty: '3', status: 'ready' }).students, 200);
});

test('suggestions and invalid assignments stay unresolved, unsaved drafts are independently findable', () => {
  assert.deepEqual(ids({ status: 'pending' }), ['42', '52']);
  assert.deepEqual(ids({ status: 'draft' }), ['43', '52']);
  const changed = { ...overview, classScopes: [{ ...classScopes[0], leader: { ...assigned, issue: 'INVALID' } }] };
  assert.equal(assignments.assignmentView(changed, [], { ...assignments.initialFilters, status: 'pending' }).groups[0].ready, 0);
  assert.equal(view({ status: 'draft' }).remaining, 2);
});
