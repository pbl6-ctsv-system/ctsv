import assert from 'node:assert/strict';
import test from 'node:test';
import { checkM2Verification, checkM2Resume, matchesScores, runM2Command } from './m2-command.mjs';

test('read-back proof checks every pinned cell, including blank drafts and misplaced points', () => {
  const form = { groups: [{ criteria: [
    { criterionId: '9', kind: 'GUIDANCE' }, { criterionId: '3', kind: 'SCORING' }, { criterionId: '1', kind: 'SCORING' },
  ] }] };
  const draft = { form, scores: [{ criterionId: '1', selfScore: null }, { criterionId: '3', selfScore: '2.4' }] };
  assert.ok(matchesScores(draft, 'selfScore', '2.4', null));
  assert.ok(!matchesScores(draft, 'selfScore', '2.4', '0.0'));
  const saved = { form, scores: [{ criterionId: '1', classScore: '2.4' }, { criterionId: '3', classScore: '0.0' }] };
  assert.ok(!matchesScores(saved, 'classScore', '2.4', '0.0'));
  assert.ok(!matchesScores({ form, scores: [] }, 'classScore', '0.0', '0.0'));
});

test('resume refuses to credit past cases to a different HEAD or modified acceptance runner', () => {
  const manifest = { root: 'fixture', databaseGuid: 'db', sourceHead: 'A', applicationHash: 'old' };
  const marker = { ...manifest, version: 1, manifestScope: 'scope', runnerHash: 'one', phase: 'STARTED', cases: [{ status: 'PASS' }] };
  checkM2Resume(marker, manifest, 'scope', 'one');
  assert.throws(() => checkM2Resume(marker, { ...manifest, sourceHead: 'B' }, 'scope', 'one'), /HEAD/);
  assert.throws(() => checkM2Resume(marker, manifest, 'scope', 'two'), /runner/);
  assert.throws(() => checkM2Resume(marker, { ...manifest, applicationHash: 'new' }, 'scope', 'one'), /application/);
});

test('a pending replay cannot pass on the strength of an existing dossier or be resent', async () => {
  const state = { commands: [], pending: 'replay-11' };
  let sends = 0;
  await assert.rejects(runM2Command(state, 'replay-11', async () => {}, async () => { sends++; }), /response evidence/);
  assert.equal(sends, 0);
  assert.deepEqual(state, { commands: [], pending: 'replay-11' });
});
test('a successful denial or replay with no state change is proven by the HTTP response alone', async () => {
  const state = { commands: [], pending: null };
  let sent = false;
  await runM2Command(state, 'replay-11', async () => {}, async () => { sent = true; });
  assert.equal(sent, true);
  assert.deepEqual(state, { commands: ['replay-11'], pending: null });
});
test('a replay needs a verified HTTP response even if the dossier remains unchanged', async () => {
  const state = { commands: [], pending: null };
  const send = async () => { throw new Error('Replay failed'); };
  await assert.rejects(runM2Command(state, 'replay-11', async () => {}, send), /Replay failed/);
  await assert.rejects(runM2Command(state, 'replay-11', async () => {}, send), /response evidence/);
  assert.deepEqual(state, { commands: [], pending: 'replay-11' });
});

test('an unresolved upload without GET proof stops without another HTTP write', async () => {
  const state = { commands: [], pending: 'generate' }; let sends = 0;
  await assert.rejects(runM2Command(state, 'generate', async () => {}, async () => { sends++; }, async () => false), /not proven committed/);
  assert.equal(sends, 0); assert.equal(state.pending, 'generate'); assert.deepEqual(state.commands, []);
});
test('GET proof of a committed upload completes recovery without uploading again', async () => {
  const state = { commands: [], pending: 'generate' }; let sends = 0;
  await runM2Command(state, 'generate', async () => {}, async () => { sends++; }, async () => true);
  assert.equal(sends, 0); assert.equal(state.pending, null); assert.deepEqual(state.commands, ['generate']);
});
test('a fresh command persists its intent before HTTP and requires read-back proof', async () => {
  const state = { commands: [], pending: null }; let persisted, sends = 0;
  const save = async () => { persisted = structuredClone(state); };
  await runM2Command(state, 'score', save, async () => { assert.equal(persisted?.pending, 'score'); sends++; }, async () => true);
  assert.equal(sends, 1); assert.equal(persisted.pending, null); assert.deepEqual(persisted.commands, ['score']);
});
test('a timeout retains the command identity and a proved resume never resends', async () => {
  const state = { commands: [], pending: null }; let sends = 0;
  const send = async () => { sends++; throw new Error('response lost after commit'); };
  await assert.rejects(runM2Command(state, 'confirm', async () => {}, send, async () => true), /response lost/);
  assert.equal(state.pending, 'confirm');
  await runM2Command(state, 'confirm', async () => {}, send, async () => true);
  assert.equal(sends, 1); assert.equal(state.pending, null);
});
test('another pending command blocks a different mutation before HTTP', async () => {
  const state = { commands: [], pending: 'generate' }; let sends = 0;
  await assert.rejects(runM2Command(state, 'meeting', async () => {}, async () => { sends++; }, async () => true), /Another command is unresolved/);
  assert.equal(sends, 0); assert.equal(state.pending, 'generate');
});

test('supplementary checks require a completed journey on the same fixture and its locked private draft', () => {
  const manifest = { root: 'fixture', databaseGuid: 'db' };
  const marker = { ...manifest, version: 1, manifestScope: 'scope', phase: 'FINISHED_PASS', pending: null };
  const draft = { classLockedAt: '2026-12-22T10:00:00Z', selfConfirmed: false, draftTotal: '2.4' };
  checkM2Verification(marker, manifest, 'scope', draft);
  for (const change of [{ phase: 'STARTED' }, { pending: 'confirm' }, { databaseGuid: 'another' }, { manifestScope: 'other' }]) {
    assert.throws(() => checkM2Verification({ ...marker, ...change }, manifest, 'scope', draft));
  }
  for (const change of [{ classLockedAt: null }, { selfConfirmed: true }, { draftTotal: '0.0' }]) {
    assert.throws(() => checkM2Verification(marker, manifest, 'scope', { ...draft, ...change }));
  }
});
