import test from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { createRequire } from 'node:module';
import ts from 'typescript';

const source = readFileSync(new URL('../src/features/shcn/initialAccess.ts', import.meta.url), 'utf8');
const module = {};
const { outputText } = ts.transpileModule(source, {
  compilerOptions: { module: ts.ModuleKind.CommonJS, target: ts.ScriptTarget.ES2022 },
});
new Function('require', 'exports', outputText)(createRequire(import.meta.url), module);

function route() {
  const session = { account: 'staff', generation: 1 };
  const client = { accountId: () => session.account, sessionGeneration: () => session.generation };
  const controller = new AbortController();
  const { data, take } = module.createShcnInitialAccess(client, controller.signal);
  data.faculty = { khoa: [] };
  return { session, controller, data, take };
}

test('only the initial mount and synchronous StrictMode replay share the route read', async () => {
  const { take, data } = route();
  assert.equal(take(), data);
  assert.equal(take(), data);
  await Promise.resolve();
  assert.equal(take(), undefined);
  assert.notEqual(route().take(), data);
});

test('route abort, logout, account switch and same-account login invalidate pending data', () => {
  for (const change of [
    r => r.controller.abort(),
    r => { r.session.account = null; },
    r => { r.session.account = 'student'; },
    r => { r.session.generation++; },
  ]) {
    const r = route();
    change(r);
    assert.equal(r.take(), undefined);
  }
});
