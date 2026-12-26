import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';

const { classView } = await importTs('../src/features/drl/roster/classView.ts');

const data = [
  { studentId: '1', studentName: 'Đặng An', studentCode: '02110' },
  { studentId: '2', studentName: 'Phan Bình', studentCode: '02112' },
  { studentId: '3', studentName: 'Trần Châu', studentCode: '02113' },
];
const scope = new Set(['1', '2']);
const picked = new Set(['1', '3']);
const view = (query = '', stage = 'all', compare = false, items = data, selected = picked) =>
  classView(items, scope, selected, query, stage, compare);

test('bulk selection targets the filtered class only and does not depend on other selections', () => {
  assert.deepEqual(view().missing, ['2']);
  assert.deepEqual(view('', 'remaining').missing, ['2']);
  assert.deepEqual(view('', 'remaining').shown, [data[1]]);
  assert.deepEqual(view('', 'picked').shown, [data[0]]);
  assert.equal(view('', 'picked').missing, undefined);
  assert.equal(view('', 'all', false, data.slice(1)).missing, undefined);
  assert.equal(view('', 'all', false, data, null).missing, undefined);
  assert.deepEqual(view('', 'remaining', false, data, scope).missing, []);
});

test('search and read-only comparison use the intended scope and never offer bulk changes', () => {
  assert.deepEqual(view('  DANG  ').shown, [data[0]]);
  assert.deepEqual(view('Chau').shown, []);
  assert.deepEqual(view('Chau', 'all', true).shown, [data[2]]);
  assert.deepEqual(view('211').shown, data.slice(0, 2));
  assert.equal(view('211').missing, undefined);
  assert.equal(view('', 'all', true).missing, undefined);
  assert.equal(view('', 'all', true).selected, 2);
  assert.equal(view().selected, 1);
});

test('pending class scope excludes confirmed and out-of-filter ballots even across selections', () => {
  const ballots = data.map(item => ({ ...item, ballotId: '9' + item.studentId, confirmed: item.studentId === '1' }));
  const result = view('', 'pending', false, ballots);
  assert.equal(result.pending, 1);
  assert.deepEqual(result.shown, [ballots[1]]);
  assert.deepEqual(result.missing, ['2']);
  assert.equal(view('Binh', 'pending', false, ballots).missing, undefined);
  assert.equal(view('', 'pending', true, ballots).missing, undefined);
  assert.equal(view('', 'pending', false, ballots.slice(1)).missing, undefined);
});
