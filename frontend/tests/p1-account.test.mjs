import test from 'node:test';
import assert from 'node:assert/strict';
import { accountFormErrors } from '../src/features/auth/pages/account-model.mjs';
test('account form rejects missing username/blank password and unresolved source choices', () => {
  const errors = accountFormErrors(
    { username: ' ', password: '  ', profileLinks: [{ sourceSystem: '', profileType: 'student', sourceId: '' }] },
    true,
  );
  assert.ok(errors.username);
  assert.ok(errors.password);
  assert.ok(errors.profileLinks);
});
test('Unicode password counts code points; source links and password bytes are not rewritten', () => {
  const value = { username: 'P1 thử', password: '😀'.repeat(12), profileLinks: [] };
  assert.deepEqual(accountFormErrors(value, true), {});
  assert.equal(value.password, '😀'.repeat(12));
  assert.ok(accountFormErrors({ newPassword: '123456789012', reason: '' }, false).reason);
});
test('U07 – new passwords use code points in both create and reset, never mutate input', () => {
  const accepted = [1, 5, 9, 11, 12, 1024].map((n) => '😀'.repeat(n)).concat([' x ', '0']);
  const rejected = ['', ' ', '\u00a0\t\u0085', '\ud800', '\udfff', '😀'.repeat(1025)];
  for (const creating of [true, false]) {
    for (const value of [...accepted, ...rejected]) {
      const field = creating ? 'password' : 'newPassword';
      const model = { username: 'test', reason: 'Thử nghiệm', [field]: value };
      assert.equal(Boolean(accountFormErrors(model, creating).password), rejected.includes(value));
      assert.equal(model[field], value);
    }
  }
});
