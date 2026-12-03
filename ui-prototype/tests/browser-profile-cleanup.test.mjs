import test from 'node:test';
import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { access, mkdir, mkdtemp, readFile, rm, writeFile } from 'node:fs/promises';
import { dirname, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { createChromeCleanup } from './helpers/chrome-cleanup.mjs';

const output = resolve(dirname(fileURLToPath(import.meta.url)), '../test-results');

async function fixture(t) {
  await mkdir(output, { recursive: true });
  const directory = await mkdtemp(resolve(output, 'cleanup-unit-'));
  assert.equal(dirname(directory), output);
  t.after(() => rm(directory, { recursive: true, force: true }));
  const profile = resolve(directory, 'chrome-unit-profile');
  await mkdir(profile);
  await writeFile(resolve(profile, 'cache'), 'temporary browser cache');
  await writeFile(resolve(directory, 'smoke.log'), 'test output');
  await writeFile(resolve(directory, 'screenshot.png'), Buffer.from([137, 80, 78, 71]));
  return { directory, profile };
}

function childProcess(t, executable = process.execPath, args = ['-e', 'setInterval(() => {}, 1000)']) {
  const child = spawn(executable, args, { windowsHide: true, stdio: 'ignore' });
  const closed = new Promise(resolve => child.once('close', resolve));
  t.after(async () => {
    if (child.pid && child.exitCode === null && child.signalCode === null) child.kill();
    await closed;
  });
  return child;
}

test('Cleanup xóa profile sau khi child kết thúc, giữ nguyên log và ảnh bên cạnh', async t => {
  const { directory, profile } = await fixture(t);
  const child = childProcess(t);
  const cleanup = createChromeCleanup(child, profile, directory);
  await cleanup();
  await assert.rejects(access(profile), { code: 'ENOENT' });
  assert.ok(child.exitCode !== null || child.signalCode !== null, 'child đã thoát trước khi cleanup trả về');
  assert.equal(await readFile(resolve(directory, 'smoke.log'), 'utf8'), 'test output');
  assert.deepEqual(await readFile(resolve(directory, 'screenshot.png')), Buffer.from([137, 80, 78, 71]));
});

test('Lỗi đóng WebSocket vẫn dừng child và dọn profile, giữ nguyên lỗi để smoke thất bại', async t => {
  const { directory, profile } = await fixture(t);
  const child = childProcess(t);
  const cleanup = createChromeCleanup(child, profile, directory);
  const failure = new Error('WebSocket close failed');
  await assert.rejects(cleanup({ close() { throw failure; } }), error => error === failure);
  await assert.rejects(access(profile), { code: 'ENOENT' });
  assert.ok(child.exitCode !== null || child.signalCode !== null);
});

test('Cleanup từ chối thư mục gốc, đường dẫn ngoài phạm vi và file bằng chứng', async t => {
  const { directory } = await fixture(t);
  const child = childProcess(t);
  for (const target of [directory, resolve(directory, '../chrome-unit-profile'), resolve(directory, 'nested/chrome-unit-profile'), resolve(directory, 'screenshot.png')]) {
    assert.throws(() => createChromeCleanup(child, target, directory), RangeError);
  }
  assert.equal(await readFile(resolve(directory, 'smoke.log'), 'utf8'), 'test output');
});

test('Smoke ném lỗi vẫn cleanup qua finally và giữ nguyên lỗi cùng bằng chứng', async t => {
  const { directory, profile } = await fixture(t);
  const child = childProcess(t);
  const cleanup = createChromeCleanup(child, profile, directory);
  const failure = new Error('Smoke assertion failed');
  await assert.rejects((async () => {
    try { throw failure; }
    finally { await cleanup(); }
  })(), error => error === failure);
  await assert.rejects(access(profile), { code: 'ENOENT' });
  assert.equal(await readFile(resolve(directory, 'smoke.log'), 'utf8'), 'test output');
  assert.deepEqual(await readFile(resolve(directory, 'screenshot.png')), Buffer.from([137, 80, 78, 71]));
});

test('Chrome đã thoát trước finally vẫn dọn được profile, không chờ sự kiện đã mất', async t => {
  const { directory, profile } = await fixture(t);
  const child = childProcess(t, process.execPath, ['-e', '']);
  const cleanup = createChromeCleanup(child, profile, directory);
  await new Promise(resolve => child.once('close', resolve));
  await cleanup();
  await assert.rejects(access(profile), { code: 'ENOENT' });
  assert.equal(child.exitCode, 0);
});

test('Không khởi động được Chrome vẫn xóa profile và báo đúng lỗi spawn', async t => {
  const { directory, profile } = await fixture(t);
  const child = childProcess(t, resolve(directory, 'missing-chrome.exe'), []);
  let spawnError;
  child.once('error', error => { spawnError = error; });
  const cleanup = createChromeCleanup(child, profile, directory);
  await assert.rejects(cleanup(), error => error === spawnError && error.code === 'ENOENT');
  await assert.rejects(access(profile), { code: 'ENOENT' });
  assert.equal(await readFile(resolve(directory, 'smoke.log'), 'utf8'), 'test output');
});
