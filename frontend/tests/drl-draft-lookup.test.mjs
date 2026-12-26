import assert from 'node:assert/strict';
import test from 'node:test';
import { importTs } from './drl-import.mjs';

const { buildRoster } = await importTs('../src/features/drl/roster/selection.ts');
const { loadDraftMatches } = await importTs('../src/features/drl/roster/draftMatches.ts');

function fixture(savedCount, eligibleCount) {
  const ids = Array.from({ length: savedCount + eligibleCount }, (_, i) => String(100 + i));
  const saved = ids.slice(0, savedCount).map(studentId => ({
    studentId, ballotId: '8' + studentId, evaluationClassId: '7',
  }));
  const candidates = ids.map((studentId, i) => ({
    studentId, evaluationClassId: '9', reason: i < savedCount ? 'ALREADY_IN_ROUND' : 'ELIGIBLE',
  }));
  const roster = buildRoster([{ studentIds: ids.slice(0, savedCount), ballotIds: saved.map(row => row.ballotId),
    evaluationClassId: '7' }], [{ studentIds: ids.slice(savedCount), ballotIds: [], evaluationClassId: '9' }]);
  const calls = [];
  const client = { async request(path) {
    const url = new URL(path, 'https://ctsv.local');
    const incoming = url.pathname.endsWith('/ung-vien');
    const source = incoming ? candidates : saved;
    const number = Number(url.searchParams.get('page'));
    const size = Number(url.searchParams.get('size'));
    assert.equal(url.searchParams.get('keyword'), 'An');
    assert.equal(url.searchParams.has('evaluationClassId'), false);
    if (!incoming) assert.equal(url.searchParams.get('studentOnly'), 'true');
    calls.push([incoming, number]);
    return Response.json({
      items: source.slice(number * size, (number + 1) * size),
      page: { number, size, totalElements: source.length, totalPages: Math.ceil(source.length / size) },
      allowedActions: [], meta: { moduleCode: 'DRL', scope: 'QUAN_LY', roundId: '1',
        countsByReason: incoming ? { ELIGIBLE: eligibleCount, ALREADY_IN_ROUND: candidates.length - eligibleCount } : undefined },
    });
  } };
  return { calls, saved, candidates, read: (page, choosing = true) =>
    loadDraftMatches(client, '1', roster, choosing, 'An', page, new AbortController().signal) };
}

test('saved-only lookup does not need the live source and first selection reads only its requested candidate page', async () => {
  const saved = fixture(25, 0);
  assert.equal((await saved.read(1, false)).items.length, 5);
  assert.deepEqual(saved.calls, [[false, 1]]);
  const initial = fixture(0, 41);
  assert.equal((await initial.read(2)).items[0].studentId, '140');
  assert.deepEqual(initial.calls, [[true, 2]]);
});

test('edit counts saved students once, preserves their old class and paginates without losing eligible rows', async () => {
  const edit = fixture(19, 23);
  const pages = await Promise.all([edit.read(0), edit.read(1), edit.read(2)]);
  assert.deepEqual(pages.map(p => p.items.length), [20, 20, 2]);
  assert.deepEqual(pages.map(p => p.page.totalElements), [42, 42, 42]);
  assert.deepEqual(pages.flatMap(p => p.items), [...edit.saved, ...edit.candidates.slice(19)]);
});

test('lookup keeps a saved student missing from the live source and avoids loading unrelated candidate pages', async () => {
  const edit = fixture(124, 7);
  edit.candidates.shift();
  const first = await edit.read(0);
  assert.deepEqual(first.items[0], edit.saved[0]);
  assert.equal(first.page.totalElements, 131);
  assert.deepEqual(edit.calls, [[false, 0], [true, 0]]);
  const last = await edit.read(6);
  assert.equal(last.items.length, 11);
  assert.equal(last.items.at(-1).studentId, '230');
});

test('a replacement ballot cannot be selected through stale lookup results', async () => {
  const edit = fixture(1, 1);
  edit.saved[0].ballotId = '999999';
  await assert.rejects(edit.read(0), /thay đổi/);
});

test('a late candidate page can be reached directly when none of the live matches duplicate saved rows', async () => {
  const edit = fixture(1, 1000);
  edit.candidates.shift();
  const last = await edit.read(50);
  assert.deepEqual(last.items.map(item => item.studentId), ['1100']);
  assert.deepEqual(edit.calls, [[false, 50], [true, 0], [true, 9]]);
});
