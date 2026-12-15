import test from 'node:test';
import assert from 'node:assert/strict';
import { authzAdminTabUrl, parseAuthzAdminUrl } from '../src/features/foundation/authz/authzAdminModel.ts';

test('a grant link carries the exact selected CTSV identity across permission tabs', () => {
  const path = '/quan-tri/phan-quyen';
  for (const tab of ['grants', 'audit']) {
    assert.deepEqual(parseAuthzAdminUrl(`${path}?tab=${tab}&userId=9007199254740993`), {
      tab, activateAccountId: '', targetUserId: '9007199254740993',
    });
  }
});

test('permission links discard invalid and ambiguous identity IDs and keep legacy account handoff', () => {
  const path = '/quan-tri/phan-quyen?tab=grants';
  for (const id of ['0', '-1', '1.2', '2e4', '9223372036854775808', '5&userId=6']) {
    assert.deepEqual(parseAuthzAdminUrl(`${path}&userId=${id}`), { tab: 'grants', activateAccountId: '' });
  }
  assert.deepEqual(parseAuthzAdminUrl(`${path}&userId=5&activateAccountId=legacy`), {
    tab: 'grants', activateAccountId: 'legacy',
  });
});

test('permission links retain the selected view and exact filtered account context', () => {
  const account = '/quan-tri/nguoi-dung?tab=accounts&profileType=staff&status=ACTIVE&keyword=Nguy%E1%BB%85n&page=2&size=50' +
    '&accountId=00000000-0000-4000-8000-000000000010';
  const people = authzAdminTabUrl('grants', '10', { returnTo: account });
  assert.deepEqual(parseAuthzAdminUrl(people), {
    tab: 'grants', activateAccountId: '', targetUserId: '10', returnTo: account,
  });
  const byGrant = authzAdminTabUrl('audit', '10', { view: 'grants', returnTo: account });
  assert.deepEqual(parseAuthzAdminUrl(byGrant), {
    tab: 'audit', activateAccountId: '', targetUserId: '10', view: 'grants', returnTo: account,
  });
});

test('permission links reject unrelated, external and ambiguous destinations', () => {
  const account = '/quan-tri/nguoi-dung?tab=accounts&accountId=00000000-0000-4000-8000-000000000010';
  const badDestinations = [
    'https://example.invalid' + account,
    '//example.invalid' + account,
    '/quan-tri/phan-quyen?tab=grants&userId=10',
    account + '&accountId=00000000-0000-4000-8000-000000000011',
    account + '&next=%2Fquan-tri%2Fdong-bo',
    account + '#new',
  ];
  for (const returnTo of badDestinations) {
    const params = new URLSearchParams({ tab: 'grants', userId: '10', returnTo });
    assert.deepEqual(parseAuthzAdminUrl(`/quan-tri/phan-quyen?${params}`), {
      tab: 'grants', activateAccountId: '', targetUserId: '10',
    });
  }
});
