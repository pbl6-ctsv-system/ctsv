import test from 'node:test';
import assert from 'node:assert/strict';
import { Session } from '../src/auth/session.ts';

const base = 'https://127.0.0.1:8443';
const origin = 'https://127.0.0.1:5173';
const self = '/api/xac-thuc/toi';
const login = '/api/xac-thuc/dang-nhap';
const refresh = '/api/xac-thuc/lam-moi-token';
const logout = '/api/xac-thuc/dang-xuat';
const account = '00000000-0000-4000-8000-000000000001';
const deadline = '2030-01-01T10:00:00Z';

test('an expired seven-day refresh cookie forces login and is never retried', async () => {
  const {session,calls,restart}=fixture(path=>path===login ? token('first') : failure('REFRESH_INVALID'));
  await session.login('sv','pw');
  await assert.rejects(session.refresh(),{status:401,code:'REFRESH_INVALID'});
  assert.equal(session.accountId,null);
  assert.equal(await restart().restore(),false);
  assert.deepEqual(calls.map(c=>c.path),[login,refresh]);
});
function token(accessToken, accountId = account) {
  return Response.json({ accountId, accessToken, tokenType: 'Bearer', expiresIn: 900, refreshExpiresAt: deadline });
}
function failure(errorCode, status = 401, authzAction = 'NONE') {
  return Response.json({ errorCode, authzAction }, { status });
}
function fixture(handle) {
  const calls = [];
  let blocked = false;
  const marker = {
    read: async () => blocked,
    write: async (value) => { blocked = value; },
  };
  const transport = async (url, options) => {
    const path = url.slice(base.length);
    calls.push({ url, path, ...options, blocked });
    return handle(path, options);
  };
  const restart = () => new Session(transport, base, origin, marker);
  return { session: restart(), restart, calls, marker };
}

test('login guards rotation before sending credentials and keeps the bearer in memory', async () => {
  const { session, calls, marker } = fixture(path => path === login ? token('first') : Response.json({ accountId: account }));
  await session.login('sv', 'test-password');
  assert.equal(session.accountId, account);
  assert.equal(session.refreshExpiresAt, deadline);
  assert.equal(await marker.read(), false);
  assert.deepEqual(await session.get(self), { accountId: account });
  const [signIn, read] = calls;
  assert.equal(signIn.url, base + login);
  assert.equal(signIn.blocked, true);
  assert.equal(signIn.method, 'POST');
  assert.equal(signIn.credentials, 'include');
  assert.equal(signIn.redirect, 'error');
  assert.equal(signIn.headers.Origin, origin);
  assert.equal(signIn.headers['X-CSRF-Protection'], '1');
  assert.equal(signIn.headers['Content-Type'], 'application/json');
  assert.deepEqual(JSON.parse(signIn.body), { username: 'sv', password: 'test-password' });
  assert.equal(read.headers.Authorization, 'Bearer first');
  assert.equal(read.method, 'GET');
  assert.equal(read.redirect, 'error');
});

test('restore uses the native refresh cookie only, with no password, body or bearer', async () => {
  const { session, calls } = fixture(() => token('second'));
  assert.equal(await session.restore(), true);
  assert.equal(session.accountId, account);
  assert.equal(calls[0].path, refresh);
  assert.equal(calls[0].blocked, true);
  assert.equal(calls[0].credentials, 'include');
  assert.equal(calls[0].body, undefined);
  assert.equal(calls[0].headers.Authorization, undefined);
  assert.equal(calls[0].headers.Origin, origin);
  assert.equal(calls[0].headers['X-CSRF-Protection'], '1');
});

test('unknown refresh outcome prevents retries after process death until explicit login', async () => {
  const { session, restart, calls } = fixture(path => {
    if (path === login) return token('first');
    throw new Error('private transport detail');
  });
  await session.login('sv', 'pw');
  await assert.rejects(session.refresh(), { status: 0, code: 'NETWORK_ERROR', message: 'NETWORK_ERROR' });
  assert.equal(session.accountId, null);
  const next = restart();
  assert.equal(await next.restore(), false);
  assert.equal(calls.length, 2);
  await next.login('sv', 'pw');
  assert.equal(next.accountId, account);
});

test('crashed rotation is not replayed even before an error reaches JS', async () => {
  const gate = Promise.withResolvers();
  const sent = Promise.withResolvers();
  const { session, restart, calls } = fixture(() => { sent.resolve(); return gate.promise; });
  const first = session.restore();
  await sent.promise;
  const next = restart();
  assert.equal(await next.restore(), false);
  assert.equal(calls.length, 1);
  gate.resolve(failure('REFRESH_INVALID'));
  assert.equal(await first, false);
});

test('bad password and malformed token cannot resurrect previous cookies', async () => {
  for (const [response, code] of [[failure('AUTHENTICATION_FAILED'), 'AUTHENTICATION_FAILED'],
      [Response.json({ expiresIn: 900, accessToken: 'stale' }), 'INVALID_AUTH_RESPONSE']]) {
    const { session, restart, calls } = fixture(() => response);
    await assert.rejects(session.login('sv', 'pw'), { code });
    assert.equal(await restart().restore(), false);
    assert.equal(calls.length, 1);
  }
});

test('five concurrent GETs and a late 401 share a single rotation', async () => {
  const late = Promise.withResolvers();
  const { session, calls } = fixture((path, { headers }) => {
    if (path === login) return token('first');
    if (path === refresh) return token('second');
    if (headers.Authorization === 'Bearer second') return Response.json({ ok: true });
    if (path === self) return late.promise;
    return failure('TOKEN_EXPIRED');
  });
  await session.login('sv', 'pw');
  const old = session.get(self);
  const values = await Promise.all(Array.from({ length: 5 }, () => session.get('/api/ctsv/drl/ca-nhan/phieu')));
  late.resolve(failure('TOKEN_MISSING'));
  assert.deepEqual(await old, { ok: true });
  assert.equal(values.filter(value => value.ok).length, 5);
  assert.equal(calls.filter(call => call.path === refresh).length, 1);
  assert.equal(calls.length, 14);
});

test('retry at most once on expiry and never refresh a revoked token or disabled account', async () => {
  for (const [code, status, count] of [['TOKEN_EXPIRED', 401, 1], ['TOKEN_REVOKED', 401, 0], ['ACCOUNT_DISABLED', 403, 0]]) {
    const { session, calls } = fixture(path => {
      if (path === login || path === refresh) return token(path);
      return failure(code, status);
    });
    await session.login('sv', 'pw');
    await assert.rejects(session.get(self), { code, status });
    assert.equal(calls.filter(item => item.path === refresh).length, count);
    assert.equal(session.accountId, null);
  }
});

test('business refusal keeps the user signed in and propagates authzAction', async () => {
  const { session, calls } = fixture(path => path === login ? token('first') :
    failure('FORBIDDEN', 403, 'RELOAD_CAPABILITIES'));
  await session.login('sv', 'pw');
  await assert.rejects(session.get(self), { code: 'FORBIDDEN', authzAction: 'RELOAD_CAPABILITIES' });
  assert.equal(session.accountId, account);
  assert.equal(calls.length, 2);
});

test('a stale response, including success, cannot update the newly signed-in account', async () => {
  for (const late of [Response.json({ private: true }), failure('TOKEN_EXPIRED'), failure('TOKEN_REVOKED')]) {
    const gate = Promise.withResolvers();
    const { session, calls } = fixture(path => path === login ? token('login-' + calls.length) : gate.promise);
    await session.login('sv', 'pw');
    const pending = session.get(self);
    await session.login('sv', 'pw');
    gate.resolve(late);
    await assert.rejects(pending, { code: 'SESSION_CHANGED' });
    assert.equal(session.accountId, account);
    assert.equal(calls.length, 3);
  }
});

test('mismatched account on rotation is never used to replay the request', async () => {
  const { session, calls, restart } = fixture(path => {
    if (path === login) return token('first');
    if (path === refresh) return token('other', '00000000-0000-4000-8000-000000000002');
    return failure('TOKEN_EXPIRED');
  });
  await session.login('sv', 'pw');
  await assert.rejects(session.get(self), { code: 'TOKEN_REVOKED' });
  assert.equal(await restart().restore(), false);
  assert.equal(calls.length, 3);
});

test('only local API paths can receive a bearer', async () => {
  const { session, calls, marker } = fixture(() => token('first'));
  await session.login('sv', 'pw');
  for (const path of ['https://external.test/api/', '//external.test/api/', '/api/../path', '/api/%2e%2e/path',
      '/api/ctsv/test#fragment', '/api/ctsv/\\evil', '/api/xac-thuc/dang-xuat']) {
    await assert.rejects(session.get(path), { code: 'INVALID_API_PATH' });
  }
  assert.throws(() => new Session(fetch, 'http://localhost', origin, marker), { code: 'INVALID_ORIGIN' });
  assert.throws(() => new Session(fetch, base, origin + '/path', marker), { code: 'INVALID_ORIGIN' });
  assert.equal(calls.length, 1);
});

test('logout during rotation invalidates old reads and prevents automatic restore', async () => {
  const sent = Promise.withResolvers();
  const rotated = Promise.withResolvers();
  const { session, restart, calls } = fixture(path => {
    if (path === login) return token('first');
    if (path === refresh) { sent.resolve(); return rotated.promise; }
    if (path === logout) return new Response(null, { status: 204 });
    return failure('TOKEN_EXPIRED');
  });
  await session.login('sv', 'pw');
  const old = session.get(self);
  await sent.promise;
  const ending = session.logout();
  rotated.resolve(token('second'));
  await assert.rejects(old, { code: 'SESSION_CHANGED' });
  await ending;
  assert.equal(await restart().restore(), false);
  assert.deepEqual(calls.map(call => call.path), [login, self, refresh, logout]);
});

test('storage errors stop dispatch and malformed server errors never reach the user as messages', async () => {
  const { session, marker, calls } = fixture(() => Response.json({ code: 'private text with spaces' }, { status: 500 }));
  await assert.rejects(session.login('sv', 'pw'), { code: 'REQUEST_FAILED', status: 500 });
  marker.write = async () => { throw new Error('storage unavailable'); };
  await assert.rejects(session.login('sv', 'pw'), { code: 'SESSION_STORAGE_ERROR' });
  assert.equal(calls.length, 1);
});

test('network timeouts during refresh block the next automatic restoration', async t => {
  const sent = Promise.withResolvers();
  const { session, restart, calls } = fixture((path, { signal }) => {
    if (path === login) return token('first');
    sent.resolve();
    return new Promise((_, reject) => signal.addEventListener('abort', () => reject(new Error('aborted'))));
  });
  await session.login('sv', 'pw');
  t.mock.timers.enable({ apis: ['setTimeout'] });
  const pending = session.refresh();
  await sent.promise;
  t.mock.timers.tick(20_001);
  await assert.rejects(pending, { code: 'TIMEOUT', status: 0 });
  assert.equal(await restart().restore(), false);
  assert.equal(calls.length, 2);
});

for (const slowPath of [login, refresh, self]) {
  test('timeout covers the response body for ' + slowPath, async t => {
    const reading = Promise.withResolvers();
    const { session, restart, calls } = fixture((path, { signal }) => {
      if (path !== slowPath) return token('first');
      const response = token('late');
      response.json = async () => {
        reading.resolve();
        await new Promise((resolve, reject) => {
          signal.addEventListener('abort', () => reject(new Error('aborted')));
          setTimeout(resolve, 20_001);
        });
        return { accountId: account };
      };
      return response;
    });
    if (slowPath !== login) await session.login('sv', 'pw');
    t.mock.timers.enable({ apis: ['setTimeout'] });
    const pending = slowPath === login ? session.login('sv', 'pw')
      : slowPath === refresh ? session.refresh() : session.get(self);
    await reading.promise;
    t.mock.timers.tick(20_001);
    await assert.rejects(pending, { code: 'TIMEOUT', status: 0 });
    assert.equal(calls.at(-1).signal.aborted, true);
    if (slowPath === self) assert.equal(session.accountId, account);
    else assert.equal(await restart().restore(), false);
  });
}

test('logout tries server revocation when storage fails and allows a safe retry', async () => {
  for (const offline of [false, true]) {
    const { session, marker, calls, restart } = fixture(path => {
      if (path === login) return token('first');
      if (offline && calls.length === 2) throw new Error('offline');
      return new Response(null, { status: 204 });
    });
    await session.login('sv', 'pw');
    const write = marker.write;
    marker.write = async () => { throw new Error('storage unavailable'); };
    await assert.rejects(session.logout(), { code: 'SESSION_STORAGE_ERROR' });
    assert.equal(session.accountId, null);
    assert.deepEqual(calls.map(c => c.path), [login, logout]);
    marker.write = write;
    assert.equal(await session.restore(), false);
    await session.logout();
    assert.equal(await restart().restore(), false);
    assert.deepEqual(calls.map(c => c.path), [login, logout, logout]);
  }
});

test('a second refresh with a different absolute expiry fails closed', async () => {
  const { session, restart } = fixture(path => path === login ? token('first') : Response.json({
    accessToken: 'second', tokenType: 'Bearer', expiresIn: 900, accountId: account,
    refreshExpiresAt: '2030-01-02T10:00:00Z',
  }));
  await session.login('sv', 'pw');
  await assert.rejects(session.refresh(), { code: 'INVALID_AUTH_RESPONSE' });
  assert.equal(await restart().restore(), false);
});

test('invalid credentials and duplicate submits do not trigger extra requests', async () => {
  const { session, calls } = fixture(() => token('first'));
  await assert.rejects(session.login('  ', 'pw'), { code: 'INVALID_CREDENTIALS' });
  await assert.rejects(session.login('sv', ''), { code: 'INVALID_CREDENTIALS' });
  const first = session.login('sv', 'pw');
  await assert.rejects(session.login('sv', 'pw'), { code: 'AUTH_BUSY' });
  await first;
  assert.equal(calls.length, 1);
});

test('logout is local even if the server response is lost, and never restores a stale cookie', async () => {
  for (const offline of [true, false]) {
    const { session, restart, calls } = fixture(path => {
      if (path === login) return token('first');
      if (offline) throw new Error('offline');
      return new Response(null, { status: 204 });
    });
    await session.login('sv', 'pw');
    if (offline) await assert.rejects(session.logout(), { code: 'NETWORK_ERROR' });
    else await session.logout();
    assert.equal(session.accountId, null);
    assert.equal(await restart().restore(), false);
    assert.equal(calls[1].path, logout);
    assert.equal(calls[1].credentials, 'include');
    assert.equal(calls.length, 2);
  }
});
