import assert from 'node:assert/strict';
import test from 'node:test';
import {
  DEMO_ACCOUNTS,
  DEMO_PASSWORD,
  authenticateDemoAccount,
} from '../src/features/auth/demoAccounts.ts';

test('Đăng nhập thành công với các tài khoản mẫu chuẩn nghiệp vụ', () => {
  assert.equal(DEMO_ACCOUNTS.length, 9);
  for (const acc of DEMO_ACCOUNTS) {
    const res = authenticateDemoAccount(acc.username, DEMO_PASSWORD);
    assert.equal(res.ok, true);
    if (res.ok) {
      assert.equal(res.account.userId, acc.userId);
    }
  }
});

test('Từ chối sai mật khẩu hoặc tài khoản không tồn tại', () => {
  const wrongPw = authenticateDemoAccount('dev.admin', 'sai-mat-khau');
  assert.equal(wrongPw.ok, false);

  const missingUser = authenticateDemoAccount('khong.ton.tai', DEMO_PASSWORD);
  assert.equal(missingUser.ok, false);

  const empty = authenticateDemoAccount('   ', '');
  assert.equal(empty.ok, false);
});
