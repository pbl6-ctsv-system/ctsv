import assert from 'node:assert/strict';
import test from 'node:test';
import { registerTsExtensionHook } from './helpers/ts-hooks.mjs';

const hook = registerTsExtensionHook();
const api = await import('../src/features/drl/api/publication.ts');
hook.deregister();

const signal = new AbortController().signal;
const ready = { roundId: '7', published: false, classCount: 2, sentCount: 2, signedCount: 2,
  confirmedCount: 2, facultyCount: 1, completedFacultyCount: 1, ballotCount: 5, validResultCount: 5,
  allowedActions: ['publish'] };
const client = data => ({ request: async () => Response.json(data) });

test('DRL-116 refuses publish action on incomplete, empty or published rounds', async () => {
  const read = data => api.progress(client(data), '7', signal);
  assert.deepEqual(await read(ready), ready);
  for (const change of [{ published: true }, { confirmedCount: 1 }, { completedFacultyCount: 0 },
    { validResultCount: 4 }, { ballotCount: 0, validResultCount: 0 }, { allowedActions: ['approve'] }]) {
    await assert.rejects(read({ ...ready, ...change }));
  }
});

test('DRL-116 validates round identity and accepts revision zero as a string', async () => {
  const receipt = { roundId: '7', published: true, resultRevision: '0', allowedActions: [] };
  await api.publish(client(receipt), '7', signal);
  await assert.rejects(api.publish(client(receipt), '8', signal));
  await assert.rejects(api.publish(client({ ...receipt, resultRevision: 0 }), '7', signal));
});
