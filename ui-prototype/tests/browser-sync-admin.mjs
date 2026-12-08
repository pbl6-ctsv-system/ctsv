import { spawn } from 'node:child_process';
import { readFile, mkdir, writeFile, rm } from 'node:fs/promises';
import { resolve, dirname } from 'node:path';
import assert from 'node:assert/strict';
import { fileURLToPath } from 'node:url';
import { createChromeCleanup } from './helpers/chrome-cleanup.mjs';
const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
const output = resolve(root, 'test-results');
const profile = resolve(output, 'chrome-sync-tabs-redesign-profile');
assert.equal(dirname(profile), output);
await mkdir(output, { recursive: true });
await rm(profile, { recursive: true, force: true });
const chrome = spawn('C:/Program Files/Google/Chrome/Application/chrome.exe', ['--headless=new', '--disable-gpu', '--no-first-run', '--no-default-browser-check', '--disable-extensions', '--disable-background-networking', '--disable-component-update', '--disable-sync', '--disable-default-apps', '--remote-debugging-port=0', `--user-data-dir=${profile}`, 'about:blank'], { windowsHide: true, stdio: 'ignore' });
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
  const until = async expression => { for (let i = 0; i < 600; i++) { if (await evaluate(expression)) return; await delay(50); } throw new Error(`UI condition failed: ${expression}`); };
  const click = text => evaluate(`(() => { const b = [...document.querySelectorAll('button')].find(e => e.getClientRects().length && (e.textContent.includes(${JSON.stringify(text)}) || e.getAttribute("aria-label")===${JSON.stringify(text)})); if (!b) throw new Error('Missing button'); b.focus(); b.click(); })()`);
  const screenshot = async name => { const r = await send('Page.captureScreenshot', { format: 'png', captureBeyondViewport: false }); await writeFile(resolve(output, 'tabs-redesign-' + name + '.png'), Buffer.from(r.data, 'base64')); };
  const signIn = async username => { await click('Tài khoản mẫu'); await click(username); await until(`Boolean(document.querySelector('#main-content') && document.querySelector('nav[aria-label="Điều hướng chính"] a'))`); };

  const field=async(label,value)=>evaluate(`(() => {
    const scope=[...document.querySelectorAll('dialog[open]')].at(-1) ?? document.querySelector('#main-content');
    const label=[...scope.querySelectorAll('label')].find(l=>l.textContent===${JSON.stringify(label)});if(!label)throw new Error('Missing field '+${JSON.stringify(label)});
    const el=document.getElementById(label.htmlFor),prototype=el.tagName==='SELECT'?HTMLSelectElement.prototype:el.tagName==='TEXTAREA'?HTMLTextAreaElement.prototype:HTMLInputElement.prototype;
    Object.getOwnPropertyDescriptor(prototype,'value').set.call(el,${JSON.stringify(value)});el.dispatchEvent(new Event(el.tagName==='SELECT'?'change':'input',{bubbles:true}));
  })()`);
  const closeDialog=async()=>{const count=await evaluate('document.querySelectorAll("dialog[open]").length');await evaluate(`[...document.querySelectorAll('dialog[open]')].at(-1).querySelector('.ds-modal-header button').click()`);await until(`document.querySelectorAll('dialog[open]').length===${count-1}`);};


  const route=async path=>{await evaluate(`document.querySelector('a[href="${path}"]').click()`);};
  const tab=async name=>{await click(name);await until(`document.querySelector('.sync-admin [role=tab][aria-selected=true]').textContent===${JSON.stringify(name)}`);};
  const groupStatus=async text=>{const state={'Chưa hoàn tất':'PARTIAL','Gián đoạn':'INTERRUPTED','Thành công':'SUCCESS'}[text];await until(`document.querySelector('.sy-run-indicator')?.dataset.state===${JSON.stringify(state)}`);};
  const ready=async count=>until(`document.querySelector('.sy-coverage')?.textContent.includes(${JSON.stringify('ĐRL '+count+'/15')})`);
  const selectedId=()=>evaluate(`document.querySelector('.sy-run-indicator')?.dataset.groupId`);
  const scenario=async code=>{await click('Kịch bản giả lập');await until(`Boolean(document.querySelector('dialog select'))`);await field('Kịch bản nguồn',code);await click('Áp dụng kịch bản');await until(`!document.querySelector('dialog[open]')`);};
  const plan=async(scope,count)=>{await click('Chạy đồng bộ');await until(`Boolean(document.querySelector('dialog input[value="${scope}"]'))`);await evaluate(`document.querySelector('dialog input[value="${scope}"]').click()`);await click('Xem kế hoạch');await until(count===null?`document.querySelectorAll('.sy-dag li').length>0`:`document.querySelectorAll('.sy-dag li').length===${count}`);};
  const confirm=async()=>{
    const selectedTab=await evaluate(`document.querySelector('.sync-admin [role=tab][aria-selected=true]').textContent`);
    await click('Xác nhận chạy');await until(`!document.querySelector('dialog[open]') && document.querySelector('.sy-run-indicator')?.dataset.state==='RUNNING'`);
    assert.equal(await evaluate(`document.querySelector('.sync-admin [role=tab][aria-selected=true]').textContent`),selectedTab,'Keep current tab after confirmation');
    assert.ok(await evaluate(`document.querySelector('.sy-header-actions .ds-button--primary').disabled && document.querySelector('.sy-header-actions .ds-button--primary').getAttribute('aria-busy')==='true'`));
    assert.ok(await evaluate(`document.querySelector('.sy-run-indicator progress').max>0`));
  };
  await send('Page.enable');await send('Runtime.enable');
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:980,deviceScaleFactor:1,mobile:false});
  await send('Page.navigate',{url:'http://127.0.0.1:5174/quan-tri/dong-bo'});await until(`Boolean(document.querySelector('#login-heading'))`);await signIn('dev.admin');
  await until(`document.querySelectorAll('.sy-resources tbody tr').length===10`);
  await send('Emulation.setDeviceMetricsOverride',{width:1366,height:768,deviceScaleFactor:1,mobile:false});
  assert.ok(await evaluate(`document.querySelector('.sync-admin [role=tablist]').getBoundingClientRect().bottom<270`),'Tabs must be visible in the upper half of a laptop viewport');
  assert.ok(await evaluate(`document.querySelector('.sy-resources tbody tr').getBoundingClientRect().bottom<innerHeight-30`),'First resource row must be visible without scrolling');
  const laptopLayout=await evaluate(`({tabsBottom:Math.round(document.querySelector('.sync-admin [role=tablist]').getBoundingClientRect().bottom),firstRowBottom:Math.round(document.querySelector('.sy-resources tbody tr').getBoundingClientRect().bottom),height:innerHeight})`);
  console.log('Laptop 1366x768 layout:',JSON.stringify(laptopLayout));
  const scrollMain=async value=>evaluate(`(()=>{let node=document.querySelector('.sync-admin');while(node&&!(['auto','scroll'].includes(getComputedStyle(node).overflowY)&&node.scrollHeight>node.clientHeight))node=node.parentElement;if(!node)throw new Error('Missing scroll pane');node.scrollTop=${value};return node.getBoundingClientRect().top+parseFloat(getComputedStyle(node).paddingTop);})()`);
  await screenshot('laptop-first-screen');
  const paneTop=await scrollMain(400);await until(`document.querySelector('.sync-admin [role=tablist]').getBoundingClientRect().top<${paneTop+2}`);
  assert.ok(await evaluate(`document.querySelector('.sync-admin [role=tablist]').getBoundingClientRect().top>=${paneTop-1}`),'Tabs remain pinned inside the content scroll pane');
  await screenshot('laptop-sticky-tabs');await scrollMain(0);
  await screenshot('laptop-first-screen');
  assert.equal(await evaluate(`document.querySelectorAll('.sy-resources table').length`),1);assert.equal(await evaluate(`document.querySelectorAll('.sync-admin [role=tab]').length`),3);
  await screenshot('sync-redesign-resources-desktop');
  await click('Trang sau tài nguyên');await click('Trang sau tài nguyên');assert.equal(await evaluate(`document.querySelectorAll('.sy-resources tbody tr').length`),6);
  await field('Nhóm tài nguyên','DRL_PARENT');assert.equal(await evaluate(`document.querySelectorAll('.sy-resources tbody tr').length`),5);
  await field('Nhóm tài nguyên','DRL_CORE');assert.ok(await evaluate(`(()=>{const r=[...document.querySelectorAll('.sy-resources tbody tr')].find(r=>r.textContent.includes('class-advisors'));return r.querySelector('button[aria-label^="Chạy lẻ"]').disabled;})()`));
  await field('Nhóm tài nguyên','OTHER');await field('Tìm tài nguyên','phong');assert.equal(await evaluate(`document.querySelectorAll('.sy-resources tbody tr').length`),4);await screenshot('sync-redesign-search-desktop');
  await click('Đang lỗi');assert.equal(await evaluate(`document.querySelectorAll('.sy-resources tbody tr').length`),2);await evaluate(`document.querySelector('button[aria-label="Xem lỗi staff"]').click()`);await until(`Boolean(document.querySelector('dialog .sy-error-detail'))`);await screenshot('sync-redesign-error-desktop');await closeDialog();
  await plan('ALL',26);for(const code of ['MGHP','HOC_BONG','SHCN','DRL'])assert.ok((await evaluate(`document.querySelector('dialog').textContent`)).includes(code));await screenshot('sync-redesign-confirm26-desktop');await closeDialog();
  await tab('Gói & Tiến độ');assert.equal(await evaluate(`document.querySelectorAll('.sy-groups > .ds-table-scroll tbody tr').length`),1);assert.ok(await evaluate(`(()=>{const scroll=document.querySelector('.sy-groups > .ds-table-scroll');return scroll.scrollWidth<=scroll.clientWidth+1;})()`),'Group list actions must fit in the laptop table');await screenshot('groups-list-desktop');await click('Theo dõi gói sync-demo-partial');await until(`document.querySelectorAll('.sy-group-steps tbody tr').length===15`);await screenshot('groups-detail-desktop');await closeDialog();
  await click('Chạy lại sync-demo-partial');await until(`document.querySelectorAll('.sy-dag li').length===2`);await confirm();const recoveryId=await selectedId();await screenshot('running-desktop');
  await route('/quan-tri/phan-quyen');await until(`Boolean(document.querySelector('.authz-admin'))`);await route('/quan-tri/dong-bo');await ready(15);await until(`document.querySelector('.sy-run-indicator')?.dataset.state==='SUCCESS'`);assert.ok(await evaluate(`document.querySelector('.sy-run-indicator').textContent.includes('2/2 tài nguyên thành công')`));await screenshot('success-desktop');await tab('Gói & Tiến độ');assert.equal(await selectedId(),recoveryId);await screenshot('sync-redesign-ready-desktop');
  await scenario('EPOCH_CHANGED');await plan('DRL',15);await confirm();await groupStatus('Chưa hoàn tất');const epochId=await selectedId();await screenshot('sync-redesign-epoch-groups');
  await tab('Tài nguyên (26)');await field('Tìm tài nguyên','programs');await until(`document.querySelectorAll('.sy-resources tbody tr').length===1`);const program=await evaluate(`document.querySelector('.sy-resources tbody').textContent`);assert.ok(program.includes('SOURCE_EPOCH_CHANGED'));assert.ok(program.includes('incremental'));assert.ok(!program.includes('Chưa có'));await screenshot('sync-redesign-epoch-resource');
  await tab('Lịch sử lượt');await until(`Boolean(document.querySelector('.sy-history tbody'))`);await field('Tài nguyên lịch sử','programs');await field('Gói lịch sử',epochId);await field('Trạng thái lượt','FAILED');await click('Lọc lịch sử');await until(`document.querySelectorAll('.sy-history tbody tr').length===1`);
  const history=await evaluate(`document.querySelector('.sy-history tbody').textContent`);assert.ok(history.includes('Chặn trước lượt'));assert.ok(history.includes('Không tạo lượt export'));await screenshot('history-list-desktop');await evaluate(`document.querySelector('.sy-history tbody button[aria-label^="Xem chi tiết lượt"]').click()`);await until(`Boolean(document.querySelector('.sy-history-detail'))`);assert.ok((await evaluate(`document.querySelector('.sy-history-detail').textContent`)).includes(epochId));await screenshot('history-detail-desktop');await closeDialog();
  await scenario('RECOVERY');await plan('RETRY',6);await confirm();await ready(15);
  await scenario('INTERRUPTED');await plan('DRL',15);await confirm();await groupStatus('Gián đoạn');await screenshot('sync-redesign-interrupted');
  await scenario('RECOVERY');await plan('RETRY',null);await confirm();const restartedId=await selectedId();await send('Page.reload');await until(`Boolean(document.querySelector('#login-heading'))`);await signIn('dev.admin');await until(`Boolean(document.querySelector('.sync-admin [role=tab]'))`);await tab('Gói & Tiến độ');await groupStatus('Gián đoạn');assert.equal(await selectedId(),restartedId);await screenshot('sync-redesign-restart');
  await click('Chạy lại '+restartedId);await until(`document.querySelectorAll('.sy-dag li').length>0`);await confirm();await ready(15);await plan('ALL',26);await confirm();await groupStatus('Thành công');assert.ok(await evaluate(`document.querySelector('.sy-resource-metric').textContent.includes('26')`));await screenshot('sync-redesign-all26-ready');
  await send('Emulation.setDeviceMetricsOverride',{width:1366,height:900,deviceScaleFactor:1,mobile:false});await tab('Tài nguyên (26)');await click('Bỏ lọc');await evaluate(`document.querySelector('.sy-resource-summary').scrollIntoView({block:'start'})`);await screenshot('sync-redesign-laptop');
  await send('Emulation.setDeviceMetricsOverride',{width:390,height:844,deviceScaleFactor:1,mobile:true});await evaluate('scrollTo(0,0)');
  for(const [name,file] of [['Tài nguyên (26)','resources'],['Gói & Tiến độ','groups'],['Lịch sử lượt','history']]){await tab(name);assert.ok(await evaluate('document.documentElement.scrollWidth<=innerWidth'),'Mobile no page overflow '+name);await screenshot('sync-redesign-'+file+'-mobile');}
  await evaluate(`document.querySelector('.sy-history tbody button[aria-label^="Xem chi tiết lượt"]').click()`);await until(`Boolean(document.querySelector('.sy-history-detail'))`);assert.ok(await evaluate('document.documentElement.scrollWidth<=innerWidth'));await screenshot('history-detail-mobile');await closeDialog();
  await plan('ALL',26);assert.ok(await evaluate(`(()=>{const d=document.querySelector('dialog'),b=d.querySelector('.ds-modal-body'),f=d.querySelector('footer');return b.scrollHeight>b.clientHeight&&f.getBoundingClientRect().bottom<=innerHeight;})()`));await screenshot('sync-redesign-confirm-mobile');
  await evaluate(`document.querySelector('dialog footer button:last-child').focus()`);await send('Input.dispatchKeyEvent',{type:'keyDown',key:'Tab',code:'Tab',windowsVirtualKeyCode:9});assert.equal(await evaluate('document.activeElement.getAttribute("aria-label")'),'Đóng hộp thoại');
  await send('Input.dispatchKeyEvent',{type:'keyDown',key:'Escape',code:'Escape',windowsVirtualKeyCode:27});await until(`!document.querySelector('dialog[open]')`);assert.ok((await evaluate('document.activeElement.textContent')).includes('Chạy đồng bộ'));
  await plan('DRL',15);await confirm();assert.ok(await evaluate('document.documentElement.scrollWidth<=innerWidth'),'Mobile progress no overflow');await evaluate('scrollTo(0,0)');await screenshot('running-mobile');await ready(15);await until(`document.querySelector('.sy-run-indicator')?.dataset.state==='SUCCESS'`);await screenshot('success-mobile');
  await tab('Tài nguyên (26)');await evaluate(`document.querySelector('.sync-admin [role=tab]').focus()`);await send('Input.dispatchKeyEvent',{type:'keyDown',key:'ArrowRight',code:'ArrowRight',windowsVirtualKeyCode:39});assert.equal(await evaluate(`document.querySelector('.sync-admin [role=tab][aria-selected=true]').textContent`),'Gói & Tiến độ');
  await send('Emulation.setDeviceMetricsOverride',{width:720,height:490,deviceScaleFactor:2,mobile:false});assert.ok(await evaluate('document.documentElement.scrollWidth<=innerWidth'),'200% reflow');await screenshot('sync-redesign-reflow');
  await send('Emulation.setDeviceMetricsOverride',{width:1440,height:980,deviceScaleFactor:1,mobile:false});await route('/quan-tri/phan-quyen');await until(`Boolean(document.querySelector('.authz-admin'))`);await click('Tắt / Bật khẩn cấp');await until(`Boolean(document.querySelector('button[aria-label="Tắt quyền ctsv.sync.manage"]'))`);await evaluate(`document.querySelector('button[aria-label="Tắt quyền ctsv.sync.manage"]').click()`);await field('Lý do thay đổi','Tạm dừng Đồng bộ trong lượt kiểm giao diện');await click('Xác nhận thay đổi');await until(`!document.querySelector('a[href="/quan-tri/dong-bo"]')`);
  await evaluate(`history.pushState({},'', '/quan-tri/dong-bo');dispatchEvent(new PopStateEvent('popstate'));`);await until(`document.querySelector('.ds-state--forbidden')?.textContent.includes('403')`);assert.equal(await evaluate(`Boolean(document.querySelector('.sync-admin'))`),false);await screenshot('sync-redesign-killswitch403');
  await click('Đăng xuất');await until(`Boolean(document.querySelector('#login-heading'))`);await signIn('dev.admin2');assert.equal(await evaluate(`Boolean(document.querySelector('a[href="/quan-tri/dong-bo"]'))`),false);await evaluate(`history.pushState({},'', '/quan-tri/dong-bo');dispatchEvent(new PopStateEvent('popstate'));`);await until(`Boolean(document.querySelector('.ds-state--forbidden'))`);
  assert.deepEqual(errors,[],'No browser runtime exceptions');
  console.log('PASS redesigned Sync Admin Chrome: three tabs; unified resource search/group/status/paging; DAG15/26+warnings; groupId/reentry; recovery15/15; epoch pre-run/no fake export; history; interrupted/reload; all26 success; laptop/mobile/reflow; keyboard modal/tabs; kill-switch/admin2 direct403.');
  await send('Browser.close');
} finally {
  await cleanupChrome(socket);
}
