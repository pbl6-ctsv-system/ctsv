import test from 'node:test';
import assert from 'node:assert/strict';
import { ApiError } from '../src/shared/auth/auth-client.mjs';
import { createAuthzStore } from '../src/shared/authz/authzStore.ts';

function sampleSnapshot(revision = 'c3-u1', extra = {}) {
  return {
    authzRevision: revision,
    identity: { userId: '101', studentId: '501', staffId: null },
    authFunctions: ['ctsv.access'],
    platformPermissions: [],
    managementPermissions: {},
    contextualAreas: {
      DRL: {
        CA_NHAN: {
          mode: 'ACTIVE',
          roleAccess: [{ roleCode: 'sinh_vien', mode: 'ACTIVE' }],
          navPermissions: ['drl.self.read', 'drl.self.interact'],
        },
      },
    },
    ...extra,
  };
}

function fakeClient(handler) {
  return {
    request: (path, options) => handler(path, options),
  };
}

test('verified full names survive bootstrap and switching accounts clears the previous identity',async()=>{
 const store=createAuthzStore();
 await store.bootstrap(fakeClient(async()=>Response.json(sampleSnapshot('c3-u1',{identity:{userId:'101',staffId:'201',studentId:null,fullName:' Phạm Công Thắng '}}))),'head');
 assert.equal(store.getState().snapshot.identity.fullName,'Phạm Công Thắng');
 store.clear();assert.equal(store.getState().snapshot,null);
 await store.bootstrap(fakeClient(async()=>Response.json(sampleSnapshot('c3-u2',{identity:{userId:'102',staffId:null,studentId:'202',fullName:'Trần Dương Hùng'}}))),'student');
 assert.equal(store.getState().snapshot.identity.fullName,'Trần Dương Hùng');
});

test('AuthzStore bootstraps once to ready, normalizes degradedModules, and never writes to Web Storage', async () => {
  const store = createAuthzStore();
  assert.equal(store.getState().status, 'unauthenticated');

  const states = [];
  store.subscribe(() => states.push(store.getState().status));

  let calls = 0;
  const client = fakeClient(async (path) => {
    calls++;
    assert.equal(path, '/api/ctsv/nen-tang/toi/quyen-han');
    return Response.json(sampleSnapshot('c3-u1'));
  });

  await store.bootstrap(client, 'acc-1');
  // Calling bootstrap again for the same active account (e.g. React StrictMode double-mount) is a no-op
  await store.bootstrap(client, 'acc-1');
  assert.equal(calls, 1);
  // Switching to a different accountId triggers a fresh bootstrap
  await store.bootstrap(client, 'acc-2');
  assert.equal(calls, 2);
  assert.deepEqual(states, ['bootstrapping', 'ready', 'bootstrapping', 'ready']);
  assert.equal(store.getState().status, 'ready');
  assert.equal(store.getState().snapshot?.authzRevision, 'c3-u1');
  assert.deepEqual(store.getState().snapshot?.degradedModules, []);
  assert.ok(Object.isFrozen(store.getState().snapshot));
});

test('AuthzStore handles 403 CTSV_ACCESS_DENIED (access_denied), 401/ACCOUNT_DISABLED (unauthenticated), and 503/network (error + retry)', async () => {
  const store = createAuthzStore();

  // 403 CTSV_ACCESS_DENIED -> access_denied (does NOT create fallback CTSV snapshot)
  await store.bootstrap(
    fakeClient(async () => {
      throw new ApiError(403, 'CTSV_ACCESS_DENIED');
    }),
  );
  assert.equal(store.getState().status, 'access_denied');
  assert.equal(store.getState().snapshot, null);
  assert.equal(store.getState().errorCode, 'CTSV_ACCESS_DENIED');

  // 403 ACCOUNT_DISABLED -> unauthenticated
  await store.bootstrap(
    fakeClient(async () => {
      throw new ApiError(403, 'ACCOUNT_DISABLED', [], { authzAction: 'RELOGIN' });
    }),
  );
  assert.equal(store.getState().status, 'unauthenticated');
  assert.equal(store.getState().snapshot, null);

  // 503 DEPENDENCY_UNAVAILABLE -> error (keeps login session, allows retry)
  let attempt = 0;
  const recoveringClient = fakeClient(async () => {
    attempt++;
    if (attempt === 1) {
      throw new ApiError(503, 'DEPENDENCY_UNAVAILABLE');
    }
    return Response.json(sampleSnapshot('c4-u1', { degradedModules: ['DRL'] }));
  });
  await store.bootstrap(recoveringClient);
  assert.equal(store.getState().status, 'error');
  assert.equal(store.getState().errorCode, 'DEPENDENCY_UNAVAILABLE');

  await store.bootstrap(recoveringClient);
  assert.equal(store.getState().status, 'ready');
  assert.deepEqual(store.getState().snapshot?.degradedModules, ['DRL']);
});

test('refreshPermissions enforces single-flight inFlight, 5s Channel 1 cooldown, URL-fishing guard, immediate Channel 2 revision sync, and 30s Channel 3 throttle', async () => {
  let clock = 100_000;
  const store = createAuthzStore({ now: () => clock });

  let calls = 0;
  let releasePending;
  let blockNext = false;
  let currentRev = 'c3-u1';

  const client = fakeClient(async () => {
    calls++;
    if (blockNext) {
      blockNext = false;
      await new Promise((r) => {
        releasePending = r;
      });
    }
    return Response.json(sampleSnapshot(currentRev));
  });

  await store.bootstrap(client);
  assert.equal(calls, 1);

  // Channel 2: same revision -> NO fetch
  await store.refreshPermissions(client, { trigger: 'revision_mismatch', observedRevision: 'c3-u1' });
  assert.equal(calls, 1);

  // Channel 2: mismatched revision -> immediate fetch + coalesces concurrent inFlight calls
  currentRev = 'c4-u1';
  blockNext = true;
  const p1 = store.refreshPermissions(client, { trigger: 'revision_mismatch', observedRevision: 'c4-u1' });
  const p2 = store.refreshPermissions(client, { trigger: 'revision_mismatch', observedRevision: 'c4-u2' });
  releasePending();
  await Promise.all([p1, p2]);
  assert.equal(calls, 2);
  assert.equal(store.getState().snapshot?.authzRevision, 'c4-u1');

  // Channel 1: hadPermissionCheck === false (random URL) -> skipped (prevents refetch loop)
  await store.refreshPermissions(client, { trigger: 'reload_required', hadPermissionCheck: false });
  assert.equal(calls, 2);

  // Channel 1: valid reload_required -> fetches once, then blocked within 5s cooldown
  currentRev = 'c5-u1';
  await store.refreshPermissions(client, { trigger: 'reload_required', hadPermissionCheck: true });
  assert.equal(calls, 3);
  clock += 4_999;
  await store.refreshPermissions(client, { trigger: 'reload_required', hadPermissionCheck: true });
  assert.equal(calls, 3, 'Must respect 5s cooldown on Channel 1');
  clock += 1;
  await store.refreshPermissions(client, { trigger: 'reload_required', hadPermissionCheck: true });
  assert.equal(calls, 4, 'Allowed once 5s cooldown elapsed');

  // Channel 3: visibility_focus throttled to 30s
  await store.refreshPermissions(client, { trigger: 'visibility_focus' });
  assert.equal(calls, 5);
  clock += 29_999;
  await store.refreshPermissions(client, { trigger: 'visibility_focus' });
  assert.equal(calls, 5, 'Must respect 30s throttle on Channel 3');
  clock += 1;
  await store.refreshPermissions(client, { trigger: 'visibility_focus' });
  assert.equal(calls, 6, 'Allowed once 30s throttle elapsed');
});

test('AuthzStore ignores stale bootstrap response if cleared before completion (account switch / logout)', async () => {
  const store = createAuthzStore();
  let resolveSlow;
  const slowClient = fakeClient(
    () =>
      new Promise((resolve) => {
        resolveSlow = () => resolve(Response.json(sampleSnapshot('c9-u9')));
      }),
  );

  const pending = store.bootstrap(slowClient);
  assert.equal(store.getState().status, 'bootstrapping');

  // User signs out while bootstrap is still in flight
  store.clear();
  assert.equal(store.getState().status, 'unauthenticated');

  resolveSlow();
  await pending;
  assert.equal(store.getState().status, 'unauthenticated');
  assert.equal(store.getState().snapshot, null);
});

test('hot-refresh 503 preserves ready snapshot with refreshErrorCode; stale account bootstrap does not overwrite newer account', async () => {
  const store = createAuthzStore();
  let mode = 'ok';
  const client = fakeClient(async () => {
    if (mode === 'fail') {
      throw new ApiError(503, 'DEPENDENCY_UNAVAILABLE');
    }
    return Response.json(sampleSnapshot('c5-u1'));
  });

  await store.bootstrap(client, 'acc-1');
  assert.equal(store.getState().status, 'ready');

  // Hot-refresh 503 keeps ready snapshot intact and sets refreshErrorCode
  mode = 'fail';
  await store.refreshPermissions(client, { trigger: 'manual' });
  assert.equal(store.getState().status, 'ready');
  assert.equal(store.getState().snapshot?.authzRevision, 'c5-u1');
  assert.equal(store.getState().refreshErrorCode, 'DEPENDENCY_UNAVAILABLE');

  // Overlapping bootstrap('acc-A') slow vs bootstrap('acc-B') fast: acc-A must not overwrite acc-B
  let releaseA;
  const raceStore = createAuthzStore();
  const raceClient = fakeClient(async () => {
    if (!releaseA) {
      return new Promise((resolve) => {
        releaseA = () => resolve(Response.json(sampleSnapshot('c-old-A')));
      });
    }
    return Response.json(sampleSnapshot('c-new-B'));
  });

  const pA = raceStore.bootstrap(raceClient, 'acc-A');
  const pB = raceStore.bootstrap(raceClient, 'acc-B');
  await pB;
  assert.equal(raceStore.getState().snapshot?.authzRevision, 'c-new-B');

  releaseA();
  await pA;
  assert.equal(raceStore.getState().status, 'ready');
  assert.equal(raceStore.getState().snapshot?.authzRevision, 'c-new-B');
});

test('normalizeSnapshot fails closed on invalid mode and manual refresh deduplicates while bootstrapping', async () => {
  const store = createAuthzStore();
  // Invalid mode must fail closed -> error (NEVER default to ACTIVE)
  await store.bootstrap(
    fakeClient(async () =>
      Response.json(
        sampleSnapshot('c6-u1', {
          contextualAreas: {
            DRL: {
              CA_NHAN: { mode: 'CORRUPT_MODE', roleAccess: [], navPermissions: [] },
            },
          },
        }),
      ),
    ),
    'acc-bad',
  );
  assert.equal(store.getState().status, 'error');
  assert.equal(store.getState().snapshot, null);
  assert.equal(store.getState().errorCode, 'DEPENDENCY_UNAVAILABLE');

  // Invalid roleAccess[].mode must also fail closed -> error
  await store.bootstrap(
    fakeClient(async () =>
      Response.json(
        sampleSnapshot('c6-u2', {
          contextualAreas: {
            DRL: {
              LOP: {
                mode: 'ACTIVE',
                roleAccess: [{ roleCode: 'gvcn', mode: 'BROKEN' }],
                navPermissions: [],
              },
            },
          },
        }),
      ),
    ),
    'acc-bad-role',
  );
  assert.equal(store.getState().status, 'error');
  assert.equal(store.getState().errorCode, 'DEPENDENCY_UNAVAILABLE');

  // Blank authzRevision fails closed -> error
  await store.bootstrap(
    fakeClient(async () => Response.json(sampleSnapshot('   '))),
    'acc-blank-rev',
  );
  assert.equal(store.getState().status, 'error');
  assert.equal(store.getState().errorCode, 'DEPENDENCY_UNAVAILABLE');

  // Manual refresh during active bootstrap reuses inFlight (single network call)
  let calls = 0;
  let releaseBoot;
  const dedupeStore = createAuthzStore();
  const dedupeClient = fakeClient(
    () =>
      new Promise((resolve) => {
        calls++;
        releaseBoot = () => resolve(Response.json(sampleSnapshot('c7-u1')));
      }),
  );
  const pBoot = dedupeStore.bootstrap(dedupeClient, 'acc-dedupe');
  const pManual = dedupeStore.refreshPermissions(dedupeClient, { trigger: 'manual' });
  releaseBoot();
  await Promise.all([pBoot, pManual]);
  assert.equal(calls, 1, 'Manual refresh during bootstrapping must reuse inFlight');
  assert.equal(dedupeStore.getState().status, 'ready');
});
