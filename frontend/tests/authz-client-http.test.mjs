import test from 'node:test';
import assert from 'node:assert/strict';
import { ApiError, createAuthClient } from '../src/shared/auth/auth-client.mjs';
import {
  apiJson,
  downloadBlob,
  parseContentDispositionFilename,
  saveBlobAsFile,
  setDefaultAuthzHooks,
} from '../src/shared/api/http.ts';
import { errorMessage } from '../src/shared/api/error-message.ts';

function createBrowserEnv(customLocks) {
  const storage = new Map();
  let queue = Promise.resolve();
  return {
    locks: customLocks ?? {
      request: (_, fn) => {
        const result = queue.then(fn);
        queue = result.catch(() => {});
        return result;
      },
    },
    storage: {
      getItem: (k) => storage.get(k) ?? null,
      setItem: (k, v) => storage.set(k, v),
      removeItem: (k) => storage.delete(k),
    },
    channel: {
      onmessage: null,
      postMessage() {},
    },
  };
}

function tokenResponse(accessToken, accountId) {
  return Response.json({
    accessToken,
    expiresIn: 900,
    ...(accountId !== undefined ? { accountId } : {}),
  });
}

function authError(status, errorCode, authzAction = 'RELOGIN', headers) {
  return Response.json({ errorCode, authzAction }, { status, ...(headers ? { headers } : {}) });
}

async function createLoggedInClient(handler, { token = 'tok-1', accountId, locks, autoLogin = true } = {}) {
  const env = createBrowserEnv(locks);
  const ended = [];
  const client = createAuthClient({
    ...env,
    fetcher: async (url, init) => {
      if (autoLogin && url.endsWith('/dang-nhap')) {
        return tokenResponse(token, accountId);
      }
      return handler(url, init);
    },
  });
  client.onSessionEnded((reason) => ended.push(reason));
  await client.login('user', 'pass');
  return { client, env, ended };
}

async function withFakeClock(startMs, fn) {
  const realNow = Date.now;
  let now = startMs;
  Date.now = () => now;
  try {
    return await fn((deltaMs) => {
      now += deltaMs;
    });
  } finally {
    Date.now = realNow;
  }
}

test('401 TOKEN_EXPIRED on GET and HEAD refreshes at most once and retries with new access token', async () => {
  const calls = [];
  let tokenCounter = 0;

  const { client } = await createLoggedInClient(
    async (url, init) => {
      calls.push({ url, method: init?.method ?? 'GET', auth: init?.headers?.Authorization });
      if (url.endsWith('/dang-nhap') || url.endsWith('/lam-moi-token')) {
        tokenCounter++;
        return tokenResponse('tok-' + tokenCounter, 'acc-1');
      }
      if (init?.headers?.Authorization === 'Bearer tok-1') {
        return authError(401, 'TOKEN_EXPIRED');
      }
      return new Response(init?.method === 'HEAD' ? null : JSON.stringify({ ok: true }), {
        status: 200,
        headers: { 'X-Authz-Revision': 'c3-u1' },
      });
    },
    { autoLogin: false },
  );

  assert.equal(client.accountId(), 'acc-1');
  const resGet = await client.request('/api/ctsv/nen-tang/toi/quyen-han', { method: 'GET' });
  assert.equal(resGet.status, 200);
  assert.deepEqual(await resGet.json(), { ok: true });
  assert.equal(client.token(), 'tok-2');
  assert.equal(calls.filter((c) => c.url.endsWith('/lam-moi-token')).length, 1);

  // HEAD also retries at most once on TOKEN_EXPIRED
  let headRefreshCalls = 0;
  const { client: headClient } = await createLoggedInClient(
    async (url, init) => {
      if (url.endsWith('/lam-moi-token')) {
        headRefreshCalls++;
        return tokenResponse('h2', 'acc-h');
      }
      if (init?.headers?.Authorization === 'Bearer h1') {
        return authError(401, 'TOKEN_EXPIRED');
      }
      return new Response(null, { status: 200 });
    },
    { token: 'h1', accountId: 'acc-h' },
  );
  const headRes = await headClient.request('/api/ctsv/nen-tang/toi/quyen-han', { method: 'HEAD' });
  assert.equal(headRes.status, 200);
  assert.equal(headRefreshCalls, 1);
});

test('persistent 401 TOKEN_EXPIRED on GET/HEAD refreshes at most once then ends session', async () => {
  for (const method of ['GET', 'HEAD']) {
    let refreshCalls = 0;
    let apiCalls = 0;
    const { client, ended } = await createLoggedInClient(
      async (url) => {
        if (url.endsWith('/lam-moi-token')) {
          refreshCalls++;
          return tokenResponse('p2', 'acc-p');
        }
        apiCalls++;
        return authError(401, 'TOKEN_EXPIRED');
      },
      { token: 'p1', accountId: 'acc-p' },
    );

    await assert.rejects(
      client.request('/api/ctsv/nen-tang/toi/quyen-han', { method }),
      (err) => err instanceof ApiError && err.status === 401 && err.code === 'TOKEN_EXPIRED',
    );
    assert.equal(refreshCalls, 1, `${method} must refresh at most once`);
    assert.equal(apiCalls, 2, `${method} must retry at most once`);
    assert.equal(client.token(), null);
    assert.deepEqual(ended, ['TOKEN_EXPIRED']);
  }
});

test('proactive and reactive refresh failures emit real errorCode to onSessionEnded without swallowing', async () => {
  // 1. Reactive refresh failure (403 ACCOUNT_DISABLED)
  const { client: reactiveClient, ended: reactiveEnded } = await createLoggedInClient(
    async (url) => (url.endsWith('/lam-moi-token') ? authError(403, 'ACCOUNT_DISABLED') : authError(401, 'TOKEN_EXPIRED')),
    { token: 'r1', accountId: 'acc-r' },
  );
  await assert.rejects(
    reactiveClient.request('/api/ctsv/nen-tang/toi/quyen-han', { method: 'GET' }),
    (err) => err instanceof ApiError && err.status === 403 && err.code === 'ACCOUNT_DISABLED',
  );
  assert.deepEqual(reactiveEnded, ['ACCOUNT_DISABLED']);

  // 2. Proactive refresh failure (token near expiry before request()) preserves real TOKEN_REVOKED code
  await withFakeClock(1_000_000, async (advance) => {
    const { client: proactiveClient, ended: proactiveEnded } = await createLoggedInClient(
      async (url) => (url.endsWith('/lam-moi-token') ? authError(401, 'TOKEN_REVOKED') : Response.json({ ok: true })),
      { token: 'pr1', accountId: 'acc-pr' },
    );
    advance(895_000); // within 10s expiry window -> triggers proactive refreshForActiveSession
    await assert.rejects(
      proactiveClient.request('/api/ctsv/nen-tang/toi/quyen-han', { method: 'GET' }),
      (err) => err instanceof ApiError && err.status === 401 && err.code === 'TOKEN_REVOKED',
    );
    assert.deepEqual(proactiveEnded, ['TOKEN_REVOKED']);
  });
});

test('late 401/403 from superseded session generation never mutates or terminates new session', async () => {
  let releaseOldRequest;
  let loginIndex = 0;
  const { client, ended } = await createLoggedInClient(
    async (url) => {
      if (url.endsWith('/dang-nhap')) {
        loginIndex++;
        return tokenResponse('gen-' + loginIndex, 'acc-' + loginIndex);
      }
      if (url.endsWith('/slow-old')) {
        return new Promise((resolve) => {
          releaseOldRequest = () => resolve(authError(403, 'ACCOUNT_DISABLED'));
        });
      }
      return Response.json({ ok: true });
    },
    { autoLogin: false },
  );

  const stalePromise = client.request('/api/ctsv/slow-old', { method: 'GET' });
  await client.login('user2', 'pass');
  assert.equal(client.token(), 'gen-2');
  assert.equal(client.accountId(), 'acc-2');

  releaseOldRequest();
  await assert.rejects(stalePromise, (err) => err instanceof ApiError && err.code === 'ACCOUNT_DISABLED');
  assert.equal(client.token(), 'gen-2', 'Active session token must stay untouched');
  assert.equal(client.accountId(), 'acc-2');
  assert.deepEqual(ended, [], 'Must NOT fire onSessionEnded for superseded generation');
});

test('refresh interrupted by BroadcastChannel or switched accountId aborts retry cleanly; concurrent GETs share one refresh', async () => {
  // 1a. BroadcastChannel signed-out during reactive refresh aborts retry and keeps RAM empty
  let apiCalls = 0;
  let releaseRefresh;
  const { client: bcClient, env: bcEnv } = await createLoggedInClient(
    async (url) => {
      if (url.endsWith('/lam-moi-token')) {
        return new Promise((resolve) => {
          releaseRefresh = () => resolve(tokenResponse('bc2', 'acc-1'));
        });
      }
      apiCalls++;
      return authError(401, 'TOKEN_EXPIRED');
    },
    { token: 'bc1', accountId: 'acc-1' },
  );
  const pending = bcClient.request('/api/ctsv/test', { method: 'GET' });
  await new Promise((r) => setTimeout(r, 10));
  bcEnv.channel.onmessage({ data: 'signed-out' });
  releaseRefresh();
  await assert.rejects(pending, (err) => err instanceof ApiError && err.code === 'TOKEN_EXPIRED');
  assert.equal(apiCalls, 1, 'Must NOT retry after BroadcastChannel invalidation');
  assert.equal(bcClient.token(), null, 'Signed-out tab must NOT resurrect refreshed token in RAM');
  assert.equal(bcClient.accountId(), null);

  // 1b. Queued lam-moi-token behind Web Locks after cross-tab login-changed must abort before fetcher
  let releaseLock;
  let queuedRefreshCalls = 0;
  const { client: queuedClient, env: queuedEnv } = await createLoggedInClient(
    async (url) => {
      if (url.endsWith('/lam-moi-token')) {
        queuedRefreshCalls++;
        return tokenResponse('q-user-b', 'acc-b');
      }
      return Response.json({ ok: true });
    },
    {
      token: 'q1',
      accountId: 'acc-q',
      locks: {
        request: async (_, fn) => {
          if (releaseLock) {
            await new Promise((r) => {
              const orig = releaseLock;
              releaseLock = () => {
                orig();
                r();
              };
            });
          }
          return fn();
        },
      },
    },
  );
  releaseLock = () => {};
  const queuedPending = queuedClient.refresh();
  queuedEnv.channel.onmessage({ data: 'login-changed' });
  const unlock = releaseLock;
  releaseLock = null;
  unlock();
  await assert.rejects(queuedPending, (err) => err instanceof ApiError && err.code === 'TOKEN_EXPIRED');
  assert.equal(queuedRefreshCalls, 0, 'Queued refresh must abort before calling /lam-moi-token');
  assert.equal(queuedClient.token(), null);

  // 1c. Proactive refresh interrupted by BroadcastChannel signed-out MUST abort POST without calling fetcher
  await withFakeClock(2_000_000, async (advance) => {
    let postCalls = 0;
    let releaseProRefresh;
    const { client: proClient, env: proEnv } = await createLoggedInClient(
      async (url, init) => {
        if (url.endsWith('/lam-moi-token')) {
          return new Promise((resolve) => {
            releaseProRefresh = () => resolve(tokenResponse('pro2', 'acc-pro'));
          });
        }
        if (init?.method === 'POST') {
          postCalls++;
        }
        return Response.json({ ok: true });
      },
      { token: 'pro1', accountId: 'acc-pro' },
    );
    advance(895_000);
    const proPending = proClient.request('/api/ctsv/write-op', { method: 'POST', body: '{}' });
    await new Promise((r) => setTimeout(r, 10));
    proEnv.channel.onmessage({ data: 'signed-out' });
    releaseProRefresh();
    await assert.rejects(proPending, (err) => err instanceof ApiError && err.code === 'TOKEN_EXPIRED');
    assert.equal(postCalls, 0, 'Proactive refresh invalidated mid-flight must NEVER dispatch POST');
    assert.equal(proClient.token(), null);
  });

  // 1d. TOKEN_MISSING on GET refreshes once, and caller AbortSignal cancels request
  let missingRefreshCalls = 0;
  const { client: missingClient } = await createLoggedInClient(
    async (url, init) => {
      if (url.endsWith('/lam-moi-token')) {
        missingRefreshCalls++;
        return tokenResponse('m2', 'acc-m');
      }
      if (init?.signal?.aborted) {
        throw init.signal.reason;
      }
      if (init?.headers?.Authorization === 'Bearer m1') {
        return authError(401, 'TOKEN_MISSING');
      }
      return Response.json({ ok: true });
    },
    { token: 'm1', accountId: 'acc-m' },
  );
  const mRes = await missingClient.request('/api/ctsv/missing-check', { method: 'GET' });
  assert.equal(mRes.status, 200);
  assert.equal(missingRefreshCalls, 1);
  const abortController = new AbortController();
  abortController.abort(new Error('caller-cancelled'));
  await assert.rejects(
    missingClient.request('/api/ctsv/aborted', { method: 'GET', signal: abortController.signal }),
    /caller-cancelled/,
  );

  // 2. Switched accountId across refresh aborts retry and fires TOKEN_REVOKED
  let switchApiCalls = 0;
  const { client: switchClient, ended: switchEnded } = await createLoggedInClient(
    async (url) => {
      if (url.endsWith('/lam-moi-token')) {
        return tokenResponse('sw2', 'acc-B');
      }
      switchApiCalls++;
      return authError(401, 'TOKEN_EXPIRED');
    },
    { token: 'sw1', accountId: 'acc-A' },
  );
  await assert.rejects(
    switchClient.request('/api/ctsv/test', { method: 'GET' }),
    (err) => err instanceof ApiError && err.code === 'TOKEN_REVOKED',
  );
  assert.equal(switchApiCalls, 1, 'Must NOT replay request under switched accountId');
  assert.deepEqual(switchEnded, ['TOKEN_REVOKED']);

  // 3. Concurrent 2 GETs returning 401 TOKEN_EXPIRED sequentially share ONE refresh (second sees access !== sentAccess)
  let concRefreshCalls = 0;
  let releaseSecond401;
  const { client: concClient } = await createLoggedInClient(
    async (url, init) => {
      if (url.endsWith('/lam-moi-token')) {
        concRefreshCalls++;
        return tokenResponse('c2', 'acc-c');
      }
      if (init?.headers?.Authorization === 'Bearer c1') {
        if (url.endsWith('/second')) {
          return new Promise((resolve) => {
            releaseSecond401 = () => resolve(authError(401, 'TOKEN_EXPIRED'));
          });
        }
        return authError(401, 'TOKEN_EXPIRED');
      }
      return Response.json({ ok: url });
    },
    { token: 'c1', accountId: 'acc-c' },
  );
  const pFirst = concClient.request('/api/ctsv/first', { method: 'GET' });
  const pSecond = concClient.request('/api/ctsv/second', { method: 'GET' });
  const rFirst = await pFirst;
  assert.equal(rFirst.status, 200);
  assert.equal(concRefreshCalls, 1);
  releaseSecond401();
  const rSecond = await pSecond;
  assert.equal(rSecond.status, 200);
  assert.equal(concRefreshCalls, 1, 'Second GET must reuse refreshed token instead of refreshing twice');
});

test('401 TOKEN_EXPIRED on write methods (POST/PATCH/PUT/DELETE) NEVER auto-refreshes or replays', async () => {
  for (const method of ['POST', 'PATCH', 'PUT', 'DELETE']) {
    let refreshCalls = 0;
    let apiCalls = 0;
    const { client } = await createLoggedInClient(
      async (url) => {
        if (url.endsWith('/lam-moi-token')) {
          refreshCalls++;
          return tokenResponse('tok-w2');
        }
        apiCalls++;
        return authError(401, 'TOKEN_EXPIRED');
      },
      { token: 'tok-w' },
    );

    await assert.rejects(
      client.request('/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen', { method }),
      (err) => err instanceof ApiError && err.status === 401 && err.code === 'TOKEN_EXPIRED',
    );
    assert.equal(refreshCalls, 0, `${method} must never auto-refresh`);
    assert.equal(apiCalls, 1, `${method} must never replay`);
    assert.equal(client.token(), null);
  }
});

test('401 TOKEN_REVOKED and 403 ACCOUNT_DISABLED end session immediately without refresh', async () => {
  for (const scenario of [
    { status: 401, errorCode: 'TOKEN_REVOKED' },
    { status: 403, errorCode: 'ACCOUNT_DISABLED' },
  ]) {
    let refreshCalls = 0;
    const { client, ended } = await createLoggedInClient(
      async (url) => {
        if (url.endsWith('/lam-moi-token')) {
          refreshCalls++;
          return tokenResponse('tok-never');
        }
        return authError(scenario.status, scenario.errorCode);
      },
      { token: 'tok-s' },
    );
    const genBefore = client.sessionGeneration();

    await assert.rejects(
      client.request('/api/ctsv/nen-tang/toi/quyen-han', { method: 'GET' }),
      (err) =>
        err instanceof ApiError &&
        err.status === scenario.status &&
        err.code === scenario.errorCode &&
        err.authzAction === 'RELOGIN',
    );
    assert.equal(refreshCalls, 0);
    assert.equal(client.token(), null);
    assert.ok(client.sessionGeneration() > genBefore);
    assert.deepEqual(ended, [scenario.errorCode]);
  }
});

test('apiJson sends If-Match and Idempotency-Key, reads errorCode ?? code, and invokes Revision & Reload callbacks without auto-retrying 403', async () => {
  const seenHeaders = [];
  const observedRevisions = [];
  const observedReloads = [];
  let forbiddenCalls = 0;

  const { client } = await createLoggedInClient(
    async (url, init) => {
      seenHeaders.push(init?.headers ?? {});
      if (url.endsWith('/ok')) {
        return new Response(JSON.stringify({ grantId: '99' }), {
          status: 201,
          headers: {
            'Content-Type': 'application/json',
            ETag: '"abc123"',
            Location: '/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen/99',
            'X-Authz-Revision': 'c5-u2',
            'Idempotency-Replayed': 'false',
          },
        });
      }
      if (url.endsWith('/revoked')) {
        forbiddenCalls++;
        return authError(403, 'PERMISSION_REVOKED_OR_CHANGED', 'RELOAD_CAPABILITIES', {
          'X-Authz-Revision': 'c6-u3',
        });
      }
      return Response.json(
        {
          errorCode: 'VALIDATION_ERROR',
          authzAction: 'NONE',
          errors: [
            {
              field: 'reason',
              message: 'Lý do tối thiểu 5 ký tự',
              code: 'VALIDATION_ERROR',
              scope: 'BALLOT',
              ballotId: 42,
              groupId: 3,
              criterionId: null,
              column: 'SELF',
            },
          ],
        },
        { status: 400 },
      );
    },
    { token: 'tok-api' },
  );

  const ok = await apiJson(client, '/api/ctsv/ok', {
    method: 'POST',
    body: { roleCode: 'cv_ctsv' },
    ifMatch: '"etag-old"',
    idempotencyKey: '123e4567-e89b-42d3-a456-426614174000',
    onRevision: (rev) => observedRevisions.push(rev),
  });
  assert.equal(ok.status, 201);
  assert.deepEqual(ok.data, { grantId: '99' });
  assert.equal(ok.etag, '"abc123"');
  assert.equal(ok.authzRevision, 'c5-u2');
  assert.equal(ok.idempotencyReplayed, false);
  assert.equal(seenHeaders[0]['If-Match'], '"etag-old"');
  assert.equal(seenHeaders[0]['Idempotency-Key'], '123e4567-e89b-42d3-a456-426614174000');
  assert.equal(seenHeaders[0]['Content-Type'], 'application/json');

  // 403 RELOAD_CAPABILITIES triggers callback and NEVER auto-retries
  await assert.rejects(
    apiJson(client, '/api/ctsv/revoked', {
      onRevision: (rev) => observedRevisions.push(rev),
      onReloadCapabilities: (code) => observedReloads.push(code),
    }),
    (err) => err instanceof ApiError && err.status === 403 && err.code === 'PERMISSION_REVOKED_OR_CHANGED',
  );
  assert.equal(forbiddenCalls, 1);
  assert.deepEqual(observedReloads, ['PERMISSION_REVOKED_OR_CHANGED']);
  assert.deepEqual(observedRevisions, ['c5-u2', 'c6-u3']);

  // Validation error preserves both legacy fields[] and rich fieldErrors[] (including DRL locators; omits null locators)
  await assert.rejects(
    apiJson(client, '/api/ctsv/bad', { method: 'POST', body: {} }),
    (err) =>
      err instanceof ApiError &&
      err.code === 'VALIDATION_ERROR' &&
      err.fields.includes('reason') &&
      err.fieldErrors[0]?.message === 'Lý do tối thiểu 5 ký tự' &&
      err.fieldErrors[0]?.scope === 'BALLOT' &&
      err.fieldErrors[0]?.ballotId === '42' &&
      err.fieldErrors[0]?.groupId === '3' &&
      err.fieldErrors[0]?.criterionId === undefined &&
      err.fieldErrors[0]?.column === 'SELF',
  );
});

test('apiJson handles HEAD/204 empty responses cleanly and chains setDefaultAuthzHooks with per-call hooks', async () => {
  const defaultRevs = [];
  const defaultReloads = [];
  const localRevs = [];
  const localReloads = [];
  const cleanup = setDefaultAuthzHooks({
    onRevision: (rev) => defaultRevs.push(rev),
    onReloadCapabilities: (code) => defaultReloads.push(code),
  });
  try {
    const { client } = await createLoggedInClient(
      async (url, init) => {
        if (init?.method === 'HEAD') {
          return new Response(null, { status: 200, headers: { 'X-Authz-Revision': 'c8-u1' } });
        }
        if (url.endsWith('/empty')) {
          return new Response(null, { status: 204, headers: { 'X-Authz-Revision': 'c8-u2' } });
        }
        return authError(403, 'FEATURE_DISABLED_BY_KILLSWITCH', 'RELOAD_CAPABILITIES', {
          'X-Authz-Revision': 'c8-u3',
        });
      },
      { token: 'tok-def' },
    );

    const headRes = await apiJson(client, '/api/ctsv/head', { method: 'HEAD' });
    assert.equal(headRes.status, 200);
    assert.equal(headRes.data, undefined);

    const noContent = await apiJson(client, '/api/ctsv/empty', {
      method: 'DELETE',
      onRevision: (rev) => localRevs.push(rev),
    });
    assert.equal(noContent.status, 204);
    assert.equal(noContent.data, undefined);

    await assert.rejects(
      apiJson(client, '/api/ctsv/killed', {
        onReloadCapabilities: (code) => localReloads.push(code),
      }),
      (err) => err instanceof ApiError && err.code === 'FEATURE_DISABLED_BY_KILLSWITCH',
    );
    assert.deepEqual(defaultRevs, ['c8-u1', 'c8-u2', 'c8-u3']);
    assert.deepEqual(defaultReloads, ['FEATURE_DISABLED_BY_KILLSWITCH']);
    assert.deepEqual(localRevs, ['c8-u2']);
    assert.deepEqual(localReloads, ['FEATURE_DISABLED_BY_KILLSWITCH']);
  } finally {
    cleanup();
  }
});

test('downloadBlob attaches Bearer, parses RFC 5987 filename, observes revision, and saveBlobAsFile revokes ObjectURL', async () => {
  const observedRevisions = [];
  const { client } = await createLoggedInClient(
    async (url, init) => {
      assert.equal(init?.headers?.Authorization, 'Bearer tok-dl');
      assert.ok(!url.includes('tok-dl'), 'JWT must never appear in URL');
      return new Response(new Uint8Array([37, 80, 68, 70]), {
        status: 200,
        headers: {
          'Content-Type': 'application/pdf',
          'Content-Disposition': "attachment; filename=\"fallback.pdf\"; filename*=UTF-8''Bi%C3%AAn%20b%E1%BA%A3n%20%C4%90RL.pdf",
          'X-Authz-Revision': 'c7-u4',
        },
      });
    },
    { token: 'tok-dl' },
  );

  const dl = await downloadBlob(client, '/api/ctsv/drl/files/1', {
    onRevision: (rev) => observedRevisions.push(rev),
  });
  assert.equal(dl.filename, 'Biên bản ĐRL.pdf');
  assert.equal(dl.contentType, 'application/pdf');
  assert.equal(dl.authzRevision, 'c7-u4');
  assert.equal(dl.blob.size, 4);
  assert.deepEqual(observedRevisions, ['c7-u4']);

  assert.equal(parseContentDispositionFilename('attachment; filename="report.pdf"'), 'report.pdf');
  assert.equal(parseContentDispositionFilename(null), 'tai-xuong');

  const revoked = [];
  let clickedHref = null;
  let clickedDownload = null;
  saveBlobAsFile(dl.blob, dl.filename, {
    createObjectURL: () => 'blob:synthetic-1',
    revokeObjectURL: (u) => revoked.push(u),
    scheduleRevoke: (fn) => fn(),
    createAnchor: () => ({
      href: '',
      download: '',
      click() {
        clickedHref = this.href;
        clickedDownload = this.download;
      },
      remove() {},
    }),
  });
  assert.equal(clickedHref, 'blob:synthetic-1');
  assert.equal(clickedDownload, 'Biên bản ĐRL.pdf');
  assert.deepEqual(revoked, ['blob:synthetic-1']);

  // Immediate revoke when anchor.click() throws (no leak)
  const errRevoked = [];
  let scheduled = false;
  assert.throws(() => {
    saveBlobAsFile(dl.blob, dl.filename, {
      createObjectURL: () => 'blob:synthetic-err',
      revokeObjectURL: (u) => errRevoked.push(u),
      scheduleRevoke: () => {
        scheduled = true;
      },
      createAnchor: () => ({
        href: '',
        download: '',
        click() {
          throw new Error('click blocked');
        },
        remove() {},
      }),
    });
  }, /click blocked/);
  assert.deepEqual(errRevoked, ['blob:synthetic-err']);
  assert.equal(scheduled, false);

  // Immediate revoke when createAnchor() throws (no ObjectURL leak)
  const anchorErrRevoked = [];
  assert.throws(() => {
    saveBlobAsFile(dl.blob, dl.filename, {
      createObjectURL: () => 'blob:synthetic-anchor-err',
      revokeObjectURL: (u) => anchorErrRevoked.push(u),
      createAnchor: () => {
        throw new Error('dom unavailable');
      },
    });
  }, /dom unavailable/);
  assert.deepEqual(anchorErrRevoked, ['blob:synthetic-anchor-err']);

  // downloadBlob observes 403 RELOAD_CAPABILITIES and defaults empty Content-Type to octet-stream
  const dlReloads = [];
  const dlFailRevs = [];
  const { client: dlEdgeClient } = await createLoggedInClient(
    async (url) => {
      if (url.endsWith('/denied-file')) {
        return authError(403, 'PERMISSION_REVOKED_OR_CHANGED', 'RELOAD_CAPABILITIES', {
          'X-Authz-Revision': 'c9-u1',
        });
      }
      return new Response(new Blob([new Uint8Array([1, 2])]), { status: 200 });
    },
    { token: 'tok-dl2' },
  );
  await assert.rejects(
    downloadBlob(dlEdgeClient, '/api/ctsv/denied-file', {
      onRevision: (rev) => dlFailRevs.push(rev),
      onReloadCapabilities: (code) => dlReloads.push(code),
    }),
    (err) => err instanceof ApiError && err.status === 403 && err.code === 'PERMISSION_REVOKED_OR_CHANGED',
  );
  assert.deepEqual(dlFailRevs, ['c9-u1']);
  assert.deepEqual(dlReloads, ['PERMISSION_REVOKED_OR_CHANGED']);

  const untyped = await downloadBlob(dlEdgeClient, '/api/ctsv/raw-file');
  assert.equal(untyped.contentType, 'application/octet-stream');
});

test('errorMessage translates AUTHZ and §6.2 error codes cleanly into Vietnamese without leaking raw details', () => {
  assert.match(errorMessage(new ApiError(403, 'PERMISSION_REVOKED_OR_CHANGED')), /quyền/i);
  assert.match(errorMessage(new ApiError(403, 'FEATURE_DISABLED_BY_KILLSWITCH')), /tạm khóa|tạm ngưng/i);
  assert.match(errorMessage(new ApiError(403, 'ACCOUNT_DISABLED')), /vô hiệu hóa|khóa/i);
  assert.match(errorMessage(new ApiError(412, 'ETAG_MISMATCH')), /cập nhật|phiên bản/i);
  assert.match(errorMessage(new ApiError(409, 'LAST_ADMIN_PROTECTED')), /quản trị/i);
  for (const code of [
    'PROTECTED_ROLE_LOCKED',
    'GRANT_RECIPIENT_INELIGIBLE',
    'EMPLOYMENT_CONFIRMATION_REQUIRED',
    'UNRECOGNIZED_AUTHZ_FAILURE',
    'GRANT_ALREADY_ENDED',
    'GRANT_ALREADY_ACTIVE',
    'IDEMPOTENCY_IN_PROGRESS',
    'PAYLOAD_TOO_LARGE',
    'UNSUPPORTED_MEDIA_TYPE',
    'INTERNAL_ERROR',
  ]) {
    const msg = errorMessage(new ApiError(409, code));
    assert.ok(msg.length > 10 && !msg.includes(code), `${code} must map to localized Vietnamese text`);
  }
});
