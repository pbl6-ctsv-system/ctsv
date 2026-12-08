import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
const examples = JSON.parse(await readFile(new URL('./fixtures/bootstrap-examples.json', import.meta.url)));
test('Bootstrap CB A trả nguyên payload chuẩn §3.3, không mượn quyền upload hay C9', async () => {
  const client = new MockApiClient('101');
  const result = await client.request({ method: 'GET', path: '/api/ctsv/nen-tang/toi/quyen-han' });
  assert.deepEqual(result.data, examples[0]);
});

for (const [index, userId] of ['101', '103', '105', '106'].entries()) {
  test(`Payload ${userId} khớp toàn bộ ví dụ ${index + 1} trong contract`, async () => {
    const result = await new MockApiClient(userId).request({ method: 'GET', path: '/api/ctsv/nen-tang/toi/quyen-han' });
    assert.deepEqual(result.data, examples[index]);
    assert.equal(result.headers['cache-control'], 'no-store, private');
    assert.equal(result.headers['x-authz-revision'], examples[index].authzRevision);
  });
}
test('Đủ 9 tài khoản: admin không có ĐRL, admin2 không có đồng bộ, CV có C9, PTP không upload', async () => {
  const get = async id => (await new MockApiClient(id).request({ method: 'GET', path: '/api/ctsv/nen-tang/toi/quyen-han' })).data;
  const admin = await get('100'); assert.deepEqual(admin.managementPermissions, {});
  assert.ok(admin.platformPermissions.includes('ctsv.sync.manage'));
  assert.ok(!(await get('109')).platformPermissions.includes('ctsv.sync.manage'));
  assert.ok((await get('102')).managementPermissions.DRL.includes('drl.signing.reconcile'));
  assert.deepEqual((await get('104')).managementPermissions.DRL, ['drl.round.read', 'drl.approval.read', 'drl.round.approve']);
  assert.equal((await get('107')).contextualAreas.DRL.LOP.mode, 'ACTIVE');
});
test('403 cổng CTSV và tài khoản bị khóa phân biệt đúng errorCode', async () => {
  for (const [option, code] of [['accessDenied', 'CTSV_ACCESS_DENIED'], ['disabled', 'ACCOUNT_DISABLED']]) {
    const client = new MockApiClient('100', { [option]: true });
    await assert.rejects(client.request({ method: 'GET', path: '/api/ctsv/nen-tang/toi/quyen-han' }), e => e.problem.status === 403 && e.problem.errorCode === code);
  }
});
