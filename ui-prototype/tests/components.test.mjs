import './helpers/ui-loader.mjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import { createElement as h, act } from 'react';
import { createRoot } from 'react-dom/client';
const { Button, Badge, Tabs, Modal, StateView } = await import('../src/shared/ui/index.tsx');
const dom = new JSDOM('<!doctype html><body><button id="opener">Mở</button><div id="root"></div></body>', { url: 'http://localhost/' });
for (const key of ['window', 'document', 'HTMLElement', 'KeyboardEvent', 'MouseEvent', 'Event', 'Node']) globalThis[key] = dom.window[key];
globalThis.IS_REACT_ACT_ENVIRONMENT = true;
dom.window.HTMLDialogElement.prototype.showModal = function() { this.setAttribute('open', ''); };
dom.window.HTMLDialogElement.prototype.close = function() { this.removeAttribute('open'); };
const root = createRoot(document.querySelector('#root'));
const render = async node => act(async () => root.render(node));
const key = async (target, value, shiftKey = false) => act(async () => target.dispatchEvent(new KeyboardEvent('keydown', { key: value, shiftKey, bubbles: true, cancelable: true })));
test('Button loading chặn gửi lặp; Badge luôn có chữ và icon', async () => {
  let clicks = 0;
  await render(h('div', {}, h(Button, { loading: true, onClick: () => clicks++ }, 'Lưu'), h(Badge, { tone: 'history' }, 'Lịch sử')));
  const button = document.querySelector('#root button');
  assert.ok(button); assert.equal(button.disabled, true); assert.equal(button.getAttribute('aria-busy'), 'true');
  button.click(); assert.equal(clicks, 0);
  assert.ok(document.querySelector('#root svg[aria-hidden="true"]')); assert.match(document.querySelector('#root').textContent, /Lịch sử/);
});
test('Tabs ARIA liên kết panel; phím mũi tên, Home và End cập nhật focus + selection', async () => {
  await render(h(Tabs, { label: 'Vòng đời', items: [{ id: 'active', label: 'Đang mở', content: 'Hiện tại' }, { id: 'history', label: 'Lịch sử', content: 'Kỳ cũ' }] }));
  let tabs = document.querySelectorAll('[role="tab"]'); assert.equal(tabs.length, 2);
  tabs[0].focus(); await key(tabs[0], 'ArrowRight');
  assert.ok(document.activeElement === tabs[1]); assert.equal(tabs[1].getAttribute('aria-selected'), 'true');
  assert.equal(document.getElementById(tabs[1].getAttribute('aria-controls')).textContent, 'Kỳ cũ');
  await key(tabs[1], 'Home'); assert.ok(document.activeElement === tabs[0]);
  await key(tabs[0], 'End'); assert.ok(document.activeElement === tabs[1]);
});
test('Modal trap Tab/Shift+Tab, Esc đóng và trả focus về nút mở', async () => {
  const opener = document.querySelector('#opener'); opener.focus(); let closed = false;
  await render(h(Modal, { open: true, title: 'Xác nhận', onClose: () => { closed = true; } }, h('input', { 'aria-label': 'Lý do' }), h('button', {}, 'Xác nhận')));
  const dialog = document.querySelector('[role="dialog"]'); assert.ok(dialog);
  const controls = [...dialog.querySelectorAll('button,input')]; assert.ok(dialog.contains(document.activeElement));
  controls.at(-1).focus(); await key(controls.at(-1), 'Tab'); assert.ok(document.activeElement === controls[0], "Tab wraps to first control");
  await key(controls[0], 'Tab', true); assert.ok(document.activeElement === controls.at(-1), "Shift+Tab wraps to last control");
  await key(document.activeElement, 'Escape'); assert.equal(closed, true);
  await render(null); assert.ok(document.activeElement === opener, "Focus returns to opener");
});
test('StateView phân biệt loading, empty, error, 403 và 404; retry hoạt động', async () => {
  let retries = 0;
  for (const [state, text] of [['loading', 'Đang tải'], ['empty', 'Chưa có dữ liệu'], ['error', 'Không thể tải'], ['forbidden', '403'], ['not_found', '404']]) {
    await render(h(StateView, { state, onRetry: state === 'error' ? () => retries++ : undefined }));
    assert.match(document.querySelector('#root').textContent, new RegExp(text));
    if (state === 'error') await act(async () => document.querySelector('#root button').click());
  }
  assert.equal(retries, 1); await render(null);
});
