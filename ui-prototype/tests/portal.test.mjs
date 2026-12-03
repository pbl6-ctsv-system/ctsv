import './helpers/ui-loader.mjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import { createElement as h, act } from 'react';
import { createRoot } from 'react-dom/client';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
import { AuthzStore } from '../src/shared/authz/AuthzStore.ts';
import { DEMO_ACCOUNTS } from '../src/features/auth/demoAccounts.ts';
const dom = new JSDOM('<!doctype html><body><div id="root"></div></body>', { url: 'http://localhost/' });
for (const k of ['window', 'document', 'HTMLElement', 'KeyboardEvent', 'MouseEvent', 'Event', 'Node', 'PopStateEvent']) globalThis[k] = dom.window[k];
globalThis.IS_REACT_ACT_ENVIRONMENT = true;
const { App } = await import('../src/app/App.tsx');
const root = createRoot(document.querySelector('#root'));
const flush = async () => { for (let i = 0; i < 15; i++) await Promise.resolve(); };
const click = async text => act(async () => { const b = [...document.querySelectorAll('button')].find(e => e.textContent.includes(text)); assert.ok(b, text); b.click(); await flush(); });
const signIn = async (username, pathname = '/') => {
  await act(async () => root.render(null));
  window.history.replaceState(null, '', pathname);
  await act(async () => root.render(h(App, { runtime: { signIn: async () => {
    const account = DEMO_ACCOUNTS.find(a => a.username === username);
    return { account, store: new AuthzStore(new MockApiClient(account.userId)) };
  } } })));
  await click('Tài khoản mẫu');
  await click(username);
};
test('Home dùng snapshot để điều hướng, snapshot kỹ thuật đóng mặc định, giữ thương hiệu/sidebar gốc', async () => {
  await signIn('dev.cba');
  assert.ok(document.querySelector('nav[aria-label="Điều hướng chính"]'));
  assert.equal(document.querySelector('details').open, false);
  assert.ok(document.querySelector('a[href="/quan-ly/drl/bieu-mau"]'));
  assert.equal(document.querySelector('a[href="/quan-ly/drl/doi-soat-ky-so"]'), null);
  assert.match(document.querySelector('#main-content').textContent, /Không gian làm việc/);
});
test('Deep link HISTORY_ONLY không nháy ACTIVE và hiện banner chỉ đọc', async () => {
  await signIn('dev.cbdv.b', '/don-vi/drl');
  assert.equal(window.location.search, '?roundLifecycle=HISTORY');
  assert.match(document.querySelector('#main-content').textContent, /Chế độ lịch sử/);
  assert.equal(document.querySelector('[role="tab"][aria-selected="true"]').textContent, 'Lịch sử');
});
test('Admin URL trực tiếp bị chặn nghiệp vụ ĐRL; không tự mở C9', async () => {
  await signIn('dev.admin', '/quan-ly/drl/doi-soat-ky-so');
  assert.match(document.querySelector('#main-content').textContent, /403/);
  assert.ok(document.querySelector('a[href="/quan-tri/phan-quyen"]'));
  await act(async () => root.render(null));
});

test('Đăng xuất rồi đăng nhập lại từ /login phải về Home', async () => {
  await signIn('dev.cba');
  await click('Đăng xuất');
  assert.equal(window.location.pathname, '/login');
  await click('Tài khoản mẫu'); await click('dev.cba');
  assert.equal(window.location.pathname, '/');
  assert.match(document.querySelector('#main-content').textContent, /Không gian làm việc/);
  await act(async () => root.render(null));
});
