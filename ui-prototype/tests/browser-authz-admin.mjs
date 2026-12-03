import { spawn } from 'node:child_process';
import { readFile, mkdir, writeFile, rm } from 'node:fs/promises';
import { resolve, dirname } from 'node:path';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import { createChromeCleanup } from './helpers/chrome-cleanup.mjs';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const output = resolve(root, 'test-results');
const profile = resolve(output, 'chrome-task2-profile');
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
  const click = text => evaluate(`(() => { const b = [...document.querySelectorAll('button')].find(e => e.textContent.includes(${JSON.stringify(text)})); if (!b) throw new Error('Missing button'); b.focus(); b.click(); })()`);
  const screenshot = async name => { const r = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false }); await writeFile(resolve(output, name + '.png'), Buffer.from(r.data, 'base64')); };
  const signIn = async username => { await click('Tài khoản mẫu'); await click(username); await until(`Boolean(document.querySelector('#main-content') && document.querySelector('nav[aria-label="Điều hướng chính"] a'))`); };

  const field=async(label,value)=>evaluate(`(() => {
    const scope=[...document.querySelectorAll('dialog[open]')].at(-1) ?? document.querySelector('#main-content');
    const label=[...scope.querySelectorAll('label')].find(l=>l.textContent===${JSON.stringify(label)});if(!label)throw new Error('Missing field '+${JSON.stringify(label)});
    const el=document.getElementById(label.htmlFor),prototype=el.tagName==='SELECT'?HTMLSelectElement.prototype:el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(prototype,'value').set.call(el,${JSON.stringify(value)});el.dispatchEvent(new Event(el.tagName==='SELECT'?'change':'input',{bubbles:true}));
  })()`);
  const closeDialog=async()=>{const count=await evaluate('document.querySelectorAll("dialog[open]").length');await evaluate(`[...document.querySelectorAll('dialog[open]')].at(-1).querySelector('.ds-modal-header button').click()`);await until(`document.querySelectorAll('dialog[open]').length===${count-1}`);};
  const rowDetail=async(username,module)=>{await evaluate(`(() => { const row=[...document.querySelectorAll('.authz-admin tbody tr')].find(r=>r.textContent.includes(${JSON.stringify(username)})&&r.textContent.includes(${JSON.stringify(module)}));if(!row)throw new Error('Missing grant row');row.querySelector('button').click(); })()`);await until(`Boolean(document.querySelector('dialog .az-grant-identity'))`);};
  const confirm=async(reason)=>{await field('Lý do thay đổi',reason);await click('Xác nhận thay đổi');};
  await send('Page.enable');await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:980,deviceScaleFactor:1,mobile:false});
  await send('Page.navigate',{url:'http://127.0.0.1:5174/quan-tri/phan-quyen'});await until(`Boolean(document.querySelector('#login-heading'))`);await signIn('dev.admin');
  await until(`document.querySelectorAll('.authz-admin [role=tab]').length===4 && document.querySelector('.authz-admin tbody')?.textContent.includes('dev.cba')`);
  await screenshot('task2-grants-desktop');
  await click('Cấp quyền mới');await until(`document.querySelectorAll('dialog .ds-checkbox-row').length>3`);
  assert.equal(await evaluate(`([...document.querySelectorAll('dialog .ds-checkbox-row')].find(r=>r.textContent.includes('drl.signing.reconcile'))).querySelector('input').checked`),false);
  const originalFrom=await evaluate(`document.querySelector('dialog input[name=effectiveFrom]').value`);
  await field('Tài khoản được cấp','103');await field('Lý do thay đổi','Kiểm thử xác thực ngày bắt đầu');await field('Bắt đầu hiệu lực','');
  await click('Xác nhận cấp quyền');assert.equal(await evaluate(`document.querySelector('dialog input[name=effectiveFrom]').getAttribute('aria-invalid')`),'true');
  await field('Bắt đầu hiệu lực',originalFrom);await field('Tài khoản được cấp','110');await click('Xác nhận cấp quyền');
  await until(`document.querySelector('dialog').textContent.includes('định danh cán bộ') && Boolean(document.querySelector('dialog [role=alert]'))`);
  assert.equal(await evaluate(`document.querySelector('dialog textarea').value`),'Kiểm thử xác thực ngày bắt đầu');await screenshot('task2-create-validation');
  const contrasts=await evaluate(`(() => {
    const lum=rgb=>{const c=rgb.map(x=>x/255).map(x=>x<=.04045?x/12.92:((x+.055)/1.055)**2.4);return .2126*c[0]+.7152*c[1]+.0722*c[2];};
    return ['dialog .ds-field > label','dialog .ds-field-hint','dialog .ds-field-error','dialog .ds-banner'].map(selector=>{
      const el=document.querySelector(selector),color=getComputedStyle(el).color.match(/[0-9.]+/g).map(Number).slice(0,3);let parent=el,bg;
      while(parent){const css=getComputedStyle(parent).backgroundColor;if(css!=='rgba(0, 0, 0, 0)'){bg=css.match(/[0-9.]+/g).map(Number).slice(0,3);break;}parent=parent.parentElement;}
      const a=lum(color),b=lum(bg??[255,255,255]);return {selector,ratio:(Math.max(a,b)+.05)/(Math.min(a,b)+.05)};
    });
  })()`);
  for(const sample of contrasts)assert.ok(sample.ratio>=4.5,sample.selector+' contrast='+sample.ratio);
  console.log('Task2 form labels, hints, errors and banner text sampled contrast >=4.5:1.');
  await closeDialog();
  await click('Cấp quyền mới');await until(`document.querySelectorAll('dialog .ds-checkbox-row').length>3`);
  await field('Tài khoản được cấp','103');await field('Lý do thay đổi','Giao chuyên viên theo phạm vi thử nghiệm');await click('Xác nhận cấp quyền');
  await until(`!document.querySelector('dialog[open]')`);await field('Tài khoản','103');await click('Lọc');await until(`document.querySelectorAll('.authz-admin tbody tr').length===2`);
  await rowDetail('dev.cbdv.a','Điểm rèn luyện');
  assert.equal(await evaluate(`document.querySelector('dialog input[name=effectiveFrom]').disabled`),true);
  assert.equal(await evaluate(`document.querySelector('dialog input[name=effectiveTo]').disabled`),true);await screenshot('task2-grant-detail');await closeDialog();
  await rowDetail('dev.cbdv.a','Miễn giảm học phí');assert.equal(await evaluate(`document.querySelector('dialog input[name=effectiveFrom]').disabled`),false);
  await click('Hủy lịch cấp');await confirm('Hủy lịch phân công trong đợt kiểm thử');
  await until(`document.querySelectorAll('dialog[open]').length===1 && document.querySelector('dialog').textContent.includes('Lượt cấp đã kết thúc · Chỉ đọc')`);
  assert.equal(await evaluate(`Boolean([...document.querySelectorAll('dialog button')].find(b=>b.textContent==='Lưu thời hạn'))`),false);await screenshot('task2-ended-detail');await closeDialog();
  await click('Ma trận vai trò');await until(`Boolean(document.querySelector('.az-role-option'))`);await click('Chuyên viên CTSV');
  await until(`Boolean([...document.querySelectorAll('.az-permission-list .ds-checkbox-row')].find(r=>r.textContent.includes('drl.signing.reconcile')))`);
  await evaluate(`([...document.querySelectorAll('.az-permission-list .ds-checkbox-row')].find(r=>r.textContent.includes('drl.signing.reconcile'))).querySelector('input').click()`);
  await click('Lưu ma trận');await confirm('Bỏ đối soát khỏi template thử nghiệm');await until(`!document.querySelector('dialog[open]') && Boolean(document.querySelector('.az-role-option'))`);await screenshot('task2-matrix-desktop');
  await click('Tắt / Bật khẩn cấp');await until(`Boolean(document.querySelector('button[aria-label="Tắt quyền ctsv.sync.manage"]'))`);
  assert.ok(await evaluate(`Boolean(document.querySelector('a[href="/quan-tri/dong-bo"]'))`));
  await evaluate(`document.querySelector('button[aria-label="Tắt quyền ctsv.sync.manage"]').click()`);await confirm('Tạm dừng chức năng đồng bộ để kiểm thử');
  await until(`!document.querySelector('a[href="/quan-tri/dong-bo"]')`);assert.equal(await evaluate('location.pathname'),'/quan-tri/phan-quyen');
  assert.equal(await evaluate(`document.querySelector('h1').textContent`),'Quản trị phân quyền');await screenshot('task2-killswitch-desktop');
  await evaluate(`document.querySelector('button[aria-label="Bật quyền ctsv.sync.manage"]').click()`);await confirm('Khôi phục chức năng đồng bộ sau kiểm thử');await until(`Boolean(document.querySelector('a[href="/quan-tri/dong-bo"]'))`);
  await click('Nhật ký');await until(`document.querySelector('.authz-admin tbody')?.textContent.includes('Khôi phục chức năng')`);await screenshot('task2-audit-desktop');
  await click('Xem chi tiết');assert.ok(await evaluate(`Boolean(document.querySelector('.az-snapshot-comparison'))`));await screenshot('task2-audit-comparison');await closeDialog();
  await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});
  for(const [tabName,name] of [['Cấp quyền cá nhân','grants'],['Ma trận vai trò','matrix'],['Tắt / Bật khẩn cấp','switches'],['Nhật ký','audit']]){
    await click(tabName);await until(`Boolean(document.querySelector('.authz-admin .ds-card'))`);await screenshot('task2-'+name+'-mobile');
    assert.ok(await evaluate('document.documentElement.scrollWidth<=innerWidth'),'Mobile overflow '+tabName);
  }
  await click('Cấp quyền cá nhân');await until(`Boolean([...document.querySelectorAll('button')].find(b=>b.textContent.includes('Cấp quyền mới')))`);await click('Cấp quyền mới');await until(`document.querySelectorAll('dialog .ds-checkbox-row').length>3`);
  assert.ok(await evaluate(`(() => { const d=document.querySelector('dialog'),b=d.querySelector('.ds-modal-body'),f=d.querySelector('footer');return b.scrollHeight>b.clientHeight && f.getBoundingClientRect().bottom<=innerHeight; })()`),'Modal body scroll and footer visibility');
  await screenshot('task2-create-mobile');await send('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await until(`!document.querySelector('dialog[open]')`);
  assert.equal(await evaluate('document.activeElement.textContent'),'Cấp quyền mới');
  await send('Emulation.setDeviceMetricsOverride',{width:720,height:490,deviceScaleFactor:2,mobile:false});await screenshot('task2-reflow-200');assert.ok(await evaluate('document.documentElement.scrollWidth<=innerWidth'),'200%-equivalent reflow');
  assert.deepEqual(errors,[],'No browser exceptions');
  console.log('PASS Task2 Chrome: four tabs, create/default C9, validation retention/focus, ACTIVE/SCHEDULED/ENDED, matrix save, sync hot hide/show, audit compare, mobile and modal scrolling/Esc/focus.');
  await send('Browser.close');
} finally {
  await cleanupChrome(socket);
}
