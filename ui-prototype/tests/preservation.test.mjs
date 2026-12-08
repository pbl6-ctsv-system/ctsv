import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { createHash } from 'node:crypto';
const hashes = JSON.parse(await readFile(new URL('./fixtures/preserved-hashes.json', import.meta.url)));
test('Giữ nguyên byte Login DUT, tài khoản mẫu, logo và package/lockfile', async () => {
  for (const [file, hash] of Object.entries(hashes)) {
    const content = await readFile(new URL('../' + file, import.meta.url));
    assert.equal(createHash('sha256').update(content).digest('hex'), hash, file);
  }
});
