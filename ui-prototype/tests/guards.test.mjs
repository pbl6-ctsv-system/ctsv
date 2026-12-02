import test from 'node:test';
import assert from 'node:assert/strict';
import { readFile } from 'node:fs/promises';
import { navigation, resolveRoute } from '../src/app/navigation/access.ts';
const [cba, unit, history, student] = JSON.parse(await readFile(new URL('./fixtures/bootstrap-examples.json', import.meta.url)));
test('Guard chặn khi chưa bootstrap, chặn vùng thiếu quyền; cho phép deep link để BE kiểm anti-IDOR', () => {
  assert.equal(resolveRoute(null, '/lop/drl').kind, 'loading');
  assert.equal(resolveRoute(cba, '/lop/drl').kind, 'forbidden');
  assert.equal(resolveRoute(unit, '/lop/drl/ho-so/999').kind, 'allowed');
  assert.equal(resolveRoute(cba, '/sai-duong-dan').kind, 'not_found');
});
test('HISTORY_ONLY mở thẳng HISTORY; ACTIVE có mặc định ACTIVE; không cho DRAFT ở vùng động', () => {
  assert.equal(resolveRoute(history, '/don-vi/drl?roundLifecycle=ACTIVE').href, '/don-vi/drl?roundLifecycle=HISTORY');
  assert.equal(resolveRoute(student, '/lop/drl').href, '/lop/drl?roundLifecycle=HISTORY');
  assert.equal(resolveRoute(student, '/ca-nhan/drl').href, '/ca-nhan/drl?roundLifecycle=ACTIVE');
  assert.equal(resolveRoute(unit, '/lop/drl?roundLifecycle=DRAFT').kind, 'forbidden');
});
test('Submenu CV bị DENY và C9 bị ẩn; admin không tự có nghiệp vụ ĐRL', () => {
  const hrefs = navigation(cba).flatMap(g => [g.href, ...(g.children ?? []).map(c => c.href)]);
  assert.ok(hrefs.includes('/quan-ly/drl/bieu-mau'));
  assert.ok(!hrefs.includes('/quan-ly/drl/quan-ly-dot'));
  assert.ok(!hrefs.includes('/quan-ly/drl/doi-soat-ky-so'));
  assert.equal(resolveRoute(cba, '/quan-ly/drl/doi-soat-ky-so').kind, 'forbidden');
  const admin = { ...cba, managementPermissions: {}, platformPermissions: ['ctsv.roles.manage'] };
  assert.equal(resolveRoute(admin, '/quan-tri/phan-quyen').kind, 'allowed');
  assert.equal(resolveRoute(admin, '/quan-tri/dong-bo').kind, 'forbidden');
  assert.equal(resolveRoute(admin, '/quan-ly/drl').kind, 'forbidden');
});
test('SPI ĐRL lỗi chỉ báo degraded tại ĐRL; MGHP và admin vẫn vào được', () => {
  const degraded = { ...cba, degradedModules: ['DRL'], platformPermissions: ['ctsv.roles.manage'] };
  assert.equal(resolveRoute(degraded, '/quan-ly/drl').kind, 'degraded');
  assert.equal(resolveRoute(degraded, '/quan-ly/mghp').kind, 'allowed');
  assert.equal(resolveRoute(degraded, '/quan-tri/phan-quyen').kind, 'allowed');
  assert.ok(navigation(degraded).some(g => g.degraded));
});
