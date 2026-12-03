import { spawn } from 'node:child_process';
import { readFile, mkdir, writeFile, rm } from 'node:fs/promises';
import { resolve, dirname } from 'node:path';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import { createChromeCleanup } from './helpers/chrome-cleanup.mjs';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const output = resolve(root, 'test-results');
const profile = resolve(output, 'chrome-task1-profile');
assert.equal(dirname(profile), output);
await mkdir(output, { recursive: true });
await rm(profile, { recursive: true, force: true });
const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe', ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--disable-extensions', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { windowsHide: true, stdio: 'ignore' });
const cleanupChrome = createChromeCleanup(chrome, profile, output);
const delay = ms => new Promise(resolve => setTimeout(resolve, ms));
let socket; let id = 0; const pending = new Map(); const errors = [];
try {
  let port;
  for (let attempt = 0; attempt < 100; attempt++) {
    try { port = Number((await readFile(resolve(profile, 'DevToolsActivePort'), 'utf8')).split('\n')[0]); break; }
    catch { await delay(100); }
  }
  assert.ok(port, 'Chrome CDP started');
  const targets = await (await fetch(`http://127.0.0.1:${port}/json/list`)).json();
  socket = new WebSocket(targets.find(t => t.type === 'page').webSocketDebuggerUrl);
  await new Promise((resolve, reject) => { socket.addEventListener('open', resolve, { once: true }); socket.addEventListener('error', reject, { once: true }); });
  socket.addEventListener('message', event => {
    const message = JSON.parse(event.data);
    if (message.method === 'Runtime.exceptionThrown') errors.push(message.params.exceptionDetails.exception?.description ?? message.params.exceptionDetails.text);
    if (message.id) { const callback = pending.get(message.id); pending.delete(message.id); if (message.error) callback?.reject(new Error(message.error.message)); else callback?.resolve(message.result); }
  });
  const send = (method, params = {}) => new Promise((resolve, reject) => { const requestId = ++id; pending.set(requestId, { resolve, reject }); socket.send(JSON.stringify({ id: requestId, method, params })); });
  const evaluate = async expression => { const r = await send('Runtime.evaluate', { expression, returnByValue: true, awaitPromise: true }); if (r.exceptionDetails) throw new Error(r.exceptionDetails.exception?.description ?? 'Evaluation failed'); return r.result.value; };
  const until = async expression => { for (let i = 0; i < 80; i++) { if (await evaluate(expression)) return; await delay(50); } throw new Error(`UI condition failed: ${expression}`); };
  const click = text => evaluate(`(() => { const b = [...document.querySelectorAll('button')].find(e => e.textContent.includes(${JSON.stringify(text)})); if (!b) throw new Error('Missing button'); b.click(); })()`);
  const screenshot = async name => { const r = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false }); await writeFile(resolve(output, name + '.png'), Buffer.from(r.data, 'base64')); };
  const signIn = async username => { await click('Tài khoản mẫu'); await click(username); await until(`Boolean(document.querySelector('#main-content') && document.querySelector('nav[aria-label="Điều hướng chính"] a'))`); };
  const frameWidth = () => evaluate(`getComputedStyle(document.querySelector('[class*="frame_"]')).gridTemplateColumns.split(' ')[0]`);
  await send('Page.enable'); await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 980, deviceScaleFactor: 1, mobile: false });
  await send('Page.navigate', { url: 'http://127.0.0.1:5174/' }); await until(`Boolean(document.querySelector('#login-heading'))`);
  await screenshot('login-desktop'); await signIn('dev.cba');
  assert.equal(await evaluate(`document.querySelector('details').open`), false);
  assert.equal(await evaluate(`Boolean(document.querySelector('a[href="/quan-ly/drl/doi-soat-ky-so"]'))`), false);
  assert.equal(await frameWidth(), '244px'); await screenshot('home-desktop');
  const contrasts = await evaluate(`(() => {
    const luminance = rgb => { const c = rgb.map(x => x / 255).map(x => x <= .04045 ? x / 12.92 : ((x + .055) / 1.055) ** 2.4); return .2126*c[0]+.7152*c[1]+.0722*c[2]; };
    return ['h1','.ds-card-header p','.ds-table td','.ds-badge--success','.home-note','footer'].map(selector => {
      const el = document.querySelector(selector); const color = getComputedStyle(el).color.match(/[0-9.]+/g).map(Number).slice(0,3);
      let parent = el; let background;
      while(parent) { const value = getComputedStyle(parent).backgroundColor; if (value !== 'rgba(0, 0, 0, 0)') { background = value.match(/[0-9.]+/g).map(Number).slice(0,3); break; } parent = parent.parentElement; }
      const fg = luminance(color), bg = luminance(background ?? [255,255,255]); return { selector, ratio: (Math.max(fg,bg)+.05)/(Math.min(fg,bg)+.05) };
    });
  })()`);
  for (const check of contrasts) assert.ok(check.ratio >= 4.5, check.selector + ' contrast=' + check.ratio);
  console.log('Measured content text contrast: all sampled pairs >=4.5:1.');
  await evaluate(`document.querySelector('button[aria-label="Thu gọn thanh điều hướng"]').click()`);
  assert.equal(await frameWidth(), '72px'); await screenshot('home-collapsed');
  await evaluate(`document.querySelector('button[aria-label="Mở rộng thanh điều hướng"]').click()`);
  await click('Giả lập lỗi SPI ĐRL'); await until(`document.querySelector('#main-content').textContent.includes('tạm thời gián đoạn')`);
  assert.ok(await evaluate(`Boolean(document.querySelector('a[href="/quan-ly/mghp"]'))`)); await screenshot('home-degraded');
  await click('Giả lập lỗi SPI ĐRL'); await evaluate(`document.querySelector('a[href="/quan-ly/drl/bieu-mau"]').click()`);
  await until(`document.querySelector('h1')?.textContent === 'Biểu mẫu đánh giá'`);
  await click('Giả lập 403 Đổi quyền không đăng xuất'); await until(`location.pathname === '/quan-ly/mghp'`);
  assert.ok(await evaluate(`document.querySelector('#main-content').textContent.includes('Quyền của bạn vừa thay đổi')`));
  await click('Đăng xuất'); await until(`Boolean(document.querySelector('#login-heading'))`); await signIn('dev.cbdv.b');
  assert.equal(await evaluate('location.pathname'), '/');
  await evaluate(`document.querySelector('a[href="/don-vi/drl?roundLifecycle=HISTORY"]').click()`);
  await until(`document.querySelector('#main-content').textContent.includes('Chế độ lịch sử')`);
  assert.equal(await evaluate('location.search'), '?roundLifecycle=HISTORY'); await screenshot('history-desktop');
  await send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 1, mobile: true });
  await screenshot('history-mobile'); assert.ok(await evaluate('document.documentElement.scrollWidth <= innerWidth'), 'No mobile page overflow');
  await evaluate(`document.querySelector('#navigation-toggle').click()`); await screenshot('sidebar-mobile');
  assert.equal(await evaluate(`document.querySelector('#navigation-toggle').getAttribute('aria-expanded')`), 'true');
  await evaluate(`document.querySelector('#navigation-toggle').focus()`); await send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'Escape', code: 'Escape' });
  assert.equal(await evaluate(`document.querySelector('#navigation-toggle').getAttribute('aria-expanded')`), 'false');
  await evaluate(`document.querySelector('a[aria-label="DUT · Trang chủ"]').click()`); await screenshot('home-mobile');
  assert.ok(await evaluate('document.documentElement.scrollWidth <= innerWidth'), 'Home table scroll contained');
  await send('Emulation.setDeviceMetricsOverride', { width: 720, height: 490, deviceScaleFactor: 2, mobile: false });
  await screenshot('home-reflow-200'); assert.ok(await evaluate('document.documentElement.scrollWidth <= innerWidth'), '200%-equivalent viewport reflow contained');
  await send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 980, deviceScaleFactor: 1, mobile: false });
  await evaluate(`(async () => {
    const { default: React } = await import('/node_modules/.vite/deps/react.js'); const { default: ReactDOM } = await import('/node_modules/.vite/deps/react-dom_client.js');
    const { Tabs, Modal } = await import('/src/shared/ui/index.tsx');
    const host = document.createElement('div'); host.id = 'ds-browser-check'; host.className = 'workspace-app'; document.body.append(host);
    const opener = document.createElement('button'); opener.id = 'ds-opener'; opener.textContent = 'Open'; document.body.append(opener);
    const root = ReactDOM.createRoot(host); window.__dsCheck = { root, host, opener, React, Modal };
    root.render(React.createElement(Tabs, { label: 'Check', items: [{ id:'a',label:'A',content:'Panel A' },{id:'b',label:'B',content:'Panel B'}] }));
  })()`);
  await until(`document.querySelectorAll('#ds-browser-check [role="tab"]').length === 2`);
  await evaluate(`document.querySelector('#ds-browser-check [role="tab"]').focus()`);
  await send('Input.dispatchKeyEvent', { type: 'keyDown', key: 'ArrowRight', code: 'ArrowRight', windowsVirtualKeyCode: 39 });
  assert.equal(await evaluate(`document.activeElement.textContent`), 'B');
  assert.equal(await evaluate(`document.activeElement.getAttribute('aria-selected')`), 'true');
  await evaluate(`(() => { const { root, opener, React, Modal } = window.__dsCheck; opener.focus(); root.render(React.createElement(Modal, { open:true, title:'Xác nhận kiểm thử', onClose:() => { root.render(null); } }, React.createElement('input', { 'aria-label':'Lý do' }), React.createElement('button', null, 'Lưu'))); })()`);
  await until(`Boolean(document.querySelector('#ds-browser-check dialog[open]'))`);
  await evaluate(`document.querySelector('#ds-browser-check .ds-modal-body button').focus()`);
  await send('Input.dispatchKeyEvent', { type:'keyDown',key:'Tab',code:'Tab',windowsVirtualKeyCode:9 });
  assert.equal(await evaluate(`document.activeElement.getAttribute('aria-label')`), 'Đóng hộp thoại');
  await send('Input.dispatchKeyEvent', { type:'keyDown',key:'Tab',code:'Tab',windowsVirtualKeyCode:9,modifiers:8 });
  assert.equal(await evaluate('document.activeElement.textContent'), 'Lưu');
  await send('Input.dispatchKeyEvent', { type:'keyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27 });
  await until(`!document.querySelector('#ds-browser-check dialog')`);
  assert.equal(await evaluate('document.activeElement.id'), 'ds-opener');
  await evaluate(`window.__dsCheck.root.unmount(); window.__dsCheck.host.remove(); window.__dsCheck.opener.remove(); delete window.__dsCheck;`);
  console.log('PASS native browser Tabs arrows; Modal Tab/Shift+Tab trap, Escape, and focus restoration.');
  assert.deepEqual(errors, [], 'No browser runtime exceptions');
  console.log('PASS Chrome headless: Login, Home, sidebar 244/72, SPI isolation, 403 hot redirect, relogin, HISTORY_ONLY, mobile menu/Esc and overflow.');
  console.log('Screenshots: ui-prototype/test-results/*.png');
  await send('Browser.close');
} finally {
  await cleanupChrome(socket);
}
