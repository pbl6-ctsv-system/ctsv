import './helpers/ui-loader.mjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import {JSDOM} from 'jsdom';
import {createElement as h,act} from 'react';
import {MockApiClient} from '../src/mock/MockApiClient.ts';
import {MockAuthzBackend} from '../src/mock/authz/MockAuthzBackend.ts';
import {MockSyncBackend} from '../src/mock/sync/MockSyncBackend.ts';

const dom=new JSDOM('<body><div id="root"></div></body>',{url:'http://localhost/quan-tri/dong-bo'});
for(const key of ['window','document','HTMLElement','Event','MouseEvent','Node','AbortController'])globalThis[key]=dom.window[key];
globalThis.IS_REACT_ACT_ENVIRONMENT=true;
dom.window.HTMLDialogElement.prototype.showModal=function(){this.setAttribute('open','');};
dom.window.HTMLDialogElement.prototype.close=function(){this.removeAttribute('open');};
const {createRoot}=await import('react-dom/client');
const {SyncAdminPage}=await import('../src/features/sync-admin/SyncAdminPage.tsx');
const root=createRoot(document.querySelector('#root'));
const panel=()=>document.querySelector('[aria-label="Tiến trình đồng bộ"]');
const wait=async fn=>{for(let n=0;n<150;n++){await act(async()=>{await new Promise(resolve=>setTimeout(resolve,10));});if(fn())return;}assert.ok(fn(),'UI condition must be reached');};
const click=async label=>{const button=[...(document.querySelector('dialog[open]')??document).querySelectorAll('button')].find(b=>b.textContent===label||b.getAttribute('aria-label')===label);assert.ok(button,label);await act(async()=>{button.focus();button.click();});};
test.afterEach(()=>act(async()=>root.render(null)));

test('Tabs nằm ngay sau header, tiến trình thuộc toolbar và tổng quan thuộc tab Tài nguyên',async()=>{
 const api=new MockApiClient('100');await act(async()=>root.render(h(SyncAdminPage,{api,contextPath:'/quan-tri/dong-bo'})));await wait(()=>document.querySelector('.sy-resources'));
 assert.equal(document.querySelector('.sync-admin > header').nextElementSibling.classList.contains('ds-tabs'),true,'No dashboard cards between header and tabs');
 assert.ok(document.querySelector('.sync-admin > header [aria-label="Tiến trình đồng bộ"]'));
 assert.ok(document.querySelector('.sy-resources .sy-resource-summary'));
});

test('Xác nhận DAG xong hiện tiến trình ngay, giữ tab, khóa chạy lặp và polling đến SUCCESS; không mất lượt vừa nhận khi GET còn cũ',async t=>{
 const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),client=new MockApiClient('100',{},auth,sync);t.after(()=>sync.close());
 let accepted=null,visible=false,successes=8,finished=false,writes=0;
 const api={async request(request){
  const response=await client.request(request);
  if(request.method==='POST'&&request.path.endsWith('/goi')){writes++;accepted=structuredClone(response.data);}
  if(request.path.endsWith('/trang-thai')&&accepted){
   response.data.groups=response.data.groups.filter(g=>g.groupId!==accepted.groupId);
   if(visible){const group=structuredClone(accepted);group.status=finished?'SUCCESS':'RUNNING';group.endedAt=finished?'2026-12-02T03:10:00Z':null;group.items.forEach((item,i)=>{item.status=finished||i<successes?'SUCCESS':i===successes?'RUNNING':'WAITING';});response.data.groups.unshift(group);if(finished)response.data.allowedActions=['runAll','runDrl','simulate'];}
  }
  return response;
 }};
 await act(async()=>root.render(h(SyncAdminPage,{api,contextPath:'/quan-tri/dong-bo'})));await wait(()=>document.querySelector('.sy-resource-summary'));
 await act(async()=>document.querySelector('.sy-header-actions .ds-button--primary').click());await click('Xem kế hoạch');await wait(()=>document.querySelectorAll('.sy-dag li').length===26);
 assert.equal(writes,0);for(const module of ['MGHP','HOC_BONG','SHCN','DRL'])assert.ok(document.querySelector('dialog').textContent.includes(module));
 await click('Xác nhận chạy');await wait(()=>!document.querySelector('dialog[open]'));
 assert.ok(panel(),'Accepted run must be visible below the launch control immediately');
 assert.equal(document.querySelector('[role=tab][aria-selected=true]').textContent,'Tài nguyên (26)');
 const runningButton=[...document.querySelectorAll('.sy-header-actions button')].find(b=>b.textContent==='Đang đồng bộ…');assert.ok(runningButton);assert.equal(runningButton.disabled,true);assert.equal(runningButton.getAttribute('aria-busy'),'true');
 await act(async()=>runningButton.click());assert.equal(writes,1);assert.match(panel().textContent,/Đang đồng bộ/);
 visible=true;await wait(()=>panel()?.querySelector('progress')?.value===8);assert.match(panel().textContent,/8\/26 tài nguyên thành công/);
 const current=accepted.items[8].resourceCode;assert.ok(panel().textContent.includes(current),'Names the resource currently running');
 finished=true;await wait(()=>panel()?.dataset.state==='SUCCESS');assert.match(panel().textContent,/Đồng bộ thành công/);assert.match(panel().textContent,/26\/26 tài nguyên thành công/);assert.match(panel().textContent,/Hoàn thành/);
 assert.equal(Boolean(panel().querySelector('progress')),false,'Completed run collapses to a result row instead of retaining a large progress panel');
 assert.equal([...document.querySelectorAll('.sy-header-actions button')].find(b=>b.textContent==='Chạy đồng bộ').disabled,false);assert.equal(writes,1,'Polling never dispatches a second run');
 await click('Xem chi tiết lần chạy');assert.equal(document.querySelector('[role=tab][aria-selected=true]').textContent,'Gói & Tiến độ');assert.equal(document.querySelector('.sy-detail-id').textContent,accepted.groupId);
});

test('PARTIAL/FAILED/INTERRUPTED dừng loading, nêu kết quả chưa đạt và chỉ phục hồi khi allowedActions cho phép',async t=>{
 const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),client=new MockApiClient('100',{},auth,sync);t.after(()=>sync.close());let writes=0;
 for(const [status,title] of [['PARTIAL','Đồng bộ chưa hoàn tất'],['FAILED','Đồng bộ thất bại'],['INTERRUPTED','Đồng bộ bị gián đoạn']]){
  const api={async request(request){if(request.method==='POST'&&request.path.endsWith('/goi'))writes++;const response=await client.request(request);if(request.path.endsWith('/trang-thai')){const group=response.data.groups[0];group.status=status;if(status==='FAILED')group.items.forEach((item,i)=>{item.status=i===0?'FAILED':'SKIPPED';});if(status==='INTERRUPTED')group.items.filter(item=>item.status!=='SUCCESS').forEach(item=>{item.status='INTERRUPTED';});}return response;}};
  await act(async()=>root.render(h(SyncAdminPage,{api,contextPath:'/quan-tri/dong-bo'})));await wait(()=>panel()?.dataset.state===status);
  assert.equal(panel().querySelector('h2').textContent,title);assert.ok(!panel().textContent.includes('Đồng bộ thành công'));
  assert.equal(document.querySelector('.sy-header-actions .ds-button--primary').getAttribute('aria-busy'),null);
  await click('Xem chi tiết lần chạy');const retry=[...document.querySelectorAll('dialog footer button')].find(button=>button.textContent==='Chạy lại phần chưa đạt');assert.ok(retry);assert.equal(retry.disabled,false);
  if(status==='PARTIAL'){await act(async()=>retry.click());await wait(()=>document.querySelectorAll('.sy-dag li').length===2);assert.equal(writes,0,'Retry still requires DAG confirmation');await click('Đóng hộp thoại');}else await click('Đóng hộp thoại');
 }
 const withoutRetry={async request(request){const response=await client.request(request);if(request.path.endsWith('/trang-thai'))response.data.groups[0].allowedActions=[];return response;}};
 await act(async()=>root.render(h(SyncAdminPage,{api:withoutRetry,contextPath:'/quan-tri/dong-bo'})));await wait(()=>panel()?.dataset.state==='PARTIAL');
 await click('Xem chi tiết lần chạy');assert.equal([...document.querySelectorAll('dialog footer button')].find(button=>button.textContent==='Chạy lại phần chưa đạt').disabled,true);assert.equal(writes,0);
});

test('Quay lại trang nối tiếp RUNNING; lỗi polling giữ kết quả cũ có cảnh báo, đọc lại chỉ GET rồi mới xác nhận SUCCESS',async t=>{
 const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),client=new MockApiClient('100',{},auth,sync);t.after(()=>sync.close());let reads=0,writes=0;
 const api={async request(request){
  if(request.method==='POST')writes++;
  if(request.path.endsWith('/trang-thai')&&++reads===2)throw new Error('Mất kết nối khi đọc tiến độ');
  const response=await client.request(request);
  if(request.path.endsWith('/trang-thai')){const group=response.data.groups[0];group.status=reads>=3?'SUCCESS':'RUNNING';group.allowedActions=[];group.items.forEach((item,i)=>{item.status=reads>=3||i<8?'SUCCESS':i===8?'RUNNING':'WAITING';});response.data.allowedActions=reads>=3?['runAll','runDrl','simulate']:[];}
  return response;
 }};
 await act(async()=>root.render(h(SyncAdminPage,{api,contextPath:'/quan-tri/dong-bo'})));await wait(()=>panel()?.dataset.state==='RUNNING');assert.match(panel().textContent,/8\/15 tài nguyên thành công/);
 await wait(()=>document.querySelector('.sync-admin > [role=alert]'));assert.equal(panel().dataset.stale,'true');assert.match(panel().textContent,/Chưa cập nhật được tiến độ/);assert.ok(!panel().textContent.includes('Đồng bộ thành công'));
 await click('Đọc lại trạng thái');await wait(()=>panel()?.dataset.state==='SUCCESS');assert.equal(panel().dataset.stale,'false');assert.match(panel().textContent,/15\/15 tài nguyên thành công/);assert.equal(writes,0);
});
