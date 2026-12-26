import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';

const { assignmentList, nextKey } = await importTs('../src/features/drl/assignments/assignmentList.ts');

const missing = { assigned: null, issue: 'MISSING', allowedActions: ['update'] };
const valid = { ...missing, assigned: { name: 'Đỗ Hà', code: 'CB001' }, issue: null };
const data = {
  facultyScopes: Array.from({ length: 9 }, (_, i) => ({ status: 'DRAFT', facultyRoundId: String(i), name: 'Bộ ' + i,
    representative: i ? valid : missing })),
  classScopes: Array.from({ length: 396 }, (_, i) => ({ status: 'DRAFT', classRoundId: String(i), name: 'L' + i,
    facultyRoundId: String(i % 9), leader: missing, advisor: !i ? missing : valid })),
};
function view(mode, query = '', faculties = [], issue = '') {
  return assignmentList(data, mode, query, faculties, issue);
}

test('396 classes grouped once, role totals independent of selected role', () => {
  const all = view('issues');
  assert.equal(all.groups.length, 9);
  assert.equal(all.queue.length, 398);
  assert.equal(all.groups[0].classes.length, 44);
  assert.deepEqual(all.queue.slice(0,3), ['REPRESENTATIVE:0','LEADER:0','ADVISOR:0']);
  assert.equal(nextKey(all.queue, 'LEADER:0'), 'ADVISOR:0');
  assert.equal(nextKey(all.queue, all.queue.at(-1)), 'REPRESENTATIVE:0');
  const scoped = view('ADVISOR', '', ['0','1']);
  assert.deepEqual(scoped.counts, { LEADER: 88, ADVISOR: 1, REPRESENTATIVE: 1 });
  assert.deepEqual(scoped.queue, ['ADVISOR:0']);
  assert.equal(nextKey(scoped.queue, 'ADVISOR:0'), undefined);
  assert.equal(view('REPRESENTATIVE').groups[0].classes.length, 0);
});

test('global search ignores role, faculty and issue, ranks exact code and class first', () => {
  assert.equal(view('LEADER','do ha',['0'],'INVALID').groups.length,9);
  assert.equal(view('issues','CB001').groups.length,9);
  assert.equal(view('all','L1').groups[0].classes[0].name, 'L1');
  assert.equal(view('issues','bo 2').groups[0].classes.length,44);
  assert.equal(view('issues','none').groups.length,0);
});

test('no automatic advance to locked or out-of-scope positions', () => {
  const rows = [{ ...data.classScopes[0], leader: { ...missing, issue: 'SCOPE_CHANGED' },
    advisor: { ...missing, allowedActions: [] } }];
  const result = assignmentList({ ...data, classScopes: rows }, 'issues', '', [], '');
  assert.deepEqual(result.queue,['REPRESENTATIVE:0']);
  assert.equal(result.groups[0].issues,3);
});

test('a mismatched scope status never enters the draft edit queue', () => {
  const mixed = { facultyScopes: [{ ...data.facultyScopes[0], status: 'OPEN' }],
    classScopes: [{ ...data.classScopes[0], status: 'PUBLISHED' }] };
  assert.deepEqual(assignmentList(mixed, 'issues', '', [], '').queue, []);
});

test('class filter limits displayed rows, role counts and save queue, except for global lookup', () => {
  const scoped = assignmentList(data, 'issues', '', ['0'], '', new Set(['9']));
  assert.deepEqual(scoped.groups[0].classes.map(row => row.name), ['L9']);
  assert.deepEqual(scoped.counts, { LEADER: 1, ADVISOR: 0, REPRESENTATIVE: 0 });
  assert.deepEqual(scoped.queue, ['LEADER:9']);
  assert.equal(assignmentList(data, 'all', 'L2', ['0'], '', new Set(['9'])).groups[0].classes[0].name, 'L2');
});

test('OPEN · locks are independent of issues, permissions and the other position', () => {
  const signed = { ...valid, blockedBy: 'SIGNED', allowedActions: [] };
  const pending = { ...valid, blockedBy: 'SIGNING_UNVERIFIED', issue: 'INVALID', allowedActions: [] };
  const editable = { ...valid, allowedActions: ['reassign'] };
  const overview = { status: 'OPEN', facultyScopes: [{status:'OPEN',facultyRoundId:'5',representative:pending}],
    classScopes: [{status:'OPEN',facultyRoundId:'5',classRoundId:'6',leader:signed,advisor:editable}] };
  const filter = (issue, mode = 'all') => assignmentList(overview, mode, '', [], issue);
  assert.deepEqual(filter('').totals, { LEADER:0, ADVISOR:0, REPRESENTATIVE:1 });
  assert.equal(filter('SIGNED').groups[0].classes.length, 1);
  assert.equal(filter('SIGNED','issues').groups.length, 0);
  assert.equal(filter('SIGNING_UNVERIFIED','issues').groups[0].classes.length, 0);
  assert.equal(filter('reassign').groups[0].classes.length, 1);
  editable.allowedActions = [];
  assert.equal(filter('reassign').groups.length, 0);
  assert.deepEqual(filter('','issues').queue, []);
});
