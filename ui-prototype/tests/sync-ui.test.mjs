import './helpers/ui-loader.mjs';
import test from 'node:test';
import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';
import { createElement as h, act } from 'react';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
const dom=new JSDOM('<body><div id="root"></div></body>',{url:'http://localhost/quan-tri/dong-bo'});
for(const k of ['window','document','HTMLElement','Event','MouseEvent','Node','AbortController'])globalThis[k]=dom.window[k];
globalThis.IS_REACT_ACT_ENVIRONMENT=true;
dom.window.HTMLDialogElement.prototype.showModal=function(){this.setAttribute('open','');};
dom.window.HTMLDialogElement.prototype.close=function(){this.removeAttribute('open');};
const {createRoot}=await import('react-dom/client');
const {SyncAdminPage}=await import('../src/features/sync-admin/SyncAdminPage.tsx');
const root=createRoot(document.querySelector('#root'));
const wait=async fn=>{for(let i=0;i<80;i++){await act(async()=>{await new Promise(r=>setTimeout(r,5));});if(fn())return;}assert.ok(fn(),'UI ready');};
const click=async text=>{const b=[...(document.querySelector('dialog[open]')??document).querySelectorAll('button')].find(x=>x.textContent.includes(text)||x.getAttribute('aria-label')===text);assert.ok(b,text);await act(async()=>{b.focus();b.click();});};
const fill=async(label,value)=>{const l=[...document.querySelectorAll('label')].find(x=>x.textContent===label);assert.ok(l,label);const el=document.getElementById(l.htmlFor);await act(async()=>{const prototype=el.tagName==='SELECT'?window.HTMLSelectElement.prototype:window.HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(prototype,'value').set.call(el,value);el.dispatchEvent(new Event(el.tagName==='SELECT'?'change':'input',{bubbles:true}));});};
const mount=async(api=new MockApiClient('100'))=>{await act(async()=>root.render(h(SyncAdminPage,{api,contextPath:'/quan-tri/dong-bo'})));await wait(()=>document.querySelectorAll('.sy-resources tbody tr').length>0);};
const unmount=()=>act(async()=>root.render(null));
test.afterEach(unmount);

test('Tab Gói là một bảng thoáng; mở chi tiết mới hiện DAG và chạy lại vẫn đi qua xác nhận',async()=>{
 const client=new MockApiClient('100');let writes=0;const api={request:r=>{if(r.method==='POST'&&r.path.endsWith('/goi'))writes++;return client.request(r);}};
 await mount(api);await click('Gói & Tiến độ');assert.equal(document.querySelectorAll('.sy-groups > .ds-table-scroll tbody tr').length,1);assert.equal(document.querySelectorAll('dialog[open]').length,0);
 await click('Theo dõi gói sync-demo-partial');await wait(()=>document.querySelector('.sy-group-detail'));assert.equal(document.querySelectorAll('.sy-group-steps tbody tr').length,15);assert.match(document.querySelector('.sy-group-detail').textContent,/13 thành công/);assert.match(document.querySelector('.sy-detail-id').textContent,/sync-demo-partial/);
 await click('Chạy lại phần chưa đạt');await wait(()=>document.querySelectorAll('.sy-dag li').length===2);assert.equal(document.querySelectorAll('dialog[open]').length,1,'No stacked progress/confirmation dialogs');assert.equal(writes,0);
});

test('Lịch sử mở chi tiết bản ghi đầy đủ, giữ mã lượt/gói và lỗi an toàn; đóng trả focus, không gửi lệnh chạy',async()=>{
 const client=new MockApiClient('100');let writes=0;const api={request:r=>{if(r.method==='POST')writes++;return client.request(r);}};
 await mount(api);await click('Lịch sử lượt');await wait(()=>document.querySelector('.sy-history tbody'));
 await fill('Tài nguyên lịch sử','staff');await fill('Gói lịch sử','sync-demo-partial');await fill('Trạng thái lượt','FAILED');await click('Lọc lịch sử');await wait(()=>document.querySelectorAll('.sy-history tbody tr').length===1);
 const button=document.querySelector('.sy-history tbody button[aria-label^="Xem chi tiết lượt"]');assert.ok(button,'Each history record has a details action');await act(async()=>{button.focus();button.click();});await wait(()=>document.querySelector('.sy-history-detail'));
 const detail=document.querySelector('.sy-history-detail').textContent;for(const value of ['sync-demo-partial','seed-staff','SOURCE_UNAVAILABLE','40','incremental'])assert.ok(detail.includes(value),value);
 await click('Đóng hộp thoại');assert.equal(document.activeElement,button);assert.equal(writes,0);
});
test('Ba góc nhìn, tổng quan toàn26 và một bảng tài nguyên phân trang, nhóm/cha và quyền chạy lẻ rõ ràng',async()=>{
 await mount();assert.deepEqual([...document.querySelectorAll('[role=tab]')].map(x=>x.textContent),['Tài nguyên (26)','Gói & Tiến độ','Lịch sử lượt']);
 assert.match(document.querySelector('.sy-resource-summary').textContent,/Sẵn sàng13/);assert.match(document.querySelector('.sy-resource-summary').textContent,/Đang lỗi2/);assert.match(document.querySelector('.sy-resource-summary').textContent,/Chưa khởi tạo11/);assert.match(document.querySelector('.sy-coverage').textContent,/13\/15/);
 assert.equal(document.querySelectorAll('.sy-resources table').length,1);assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,10);
 await fill('Nhóm tài nguyên','DRL_CORE');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,10);
 const advisors=[...document.querySelectorAll('.sy-resources tbody tr')].find(r=>r.textContent.includes('class-advisors'));assert.ok(advisors);assert.equal(advisors.querySelector('button[aria-label^="Chạy lẻ"]').disabled,true);
 await fill('Nhóm tài nguyên','DRL_PARENT');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,5);await fill('Nhóm tài nguyên','OTHER');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,10);
 await click('Trang sau tài nguyên');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,1);await fill('Tìm tài nguyên','phong');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,4);
 await fill('Nhóm tài nguyên','');await fill('Tìm tài nguyên','can bo');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,1);assert.match(document.querySelector('.sy-resources tbody').textContent,/staff/);
 await click('Gói & Tiến độ');await click('Tài nguyên (26)');assert.match(document.querySelector('.sy-resources tbody').textContent,/staff/);await unmount();
});

test('Kích hoạt chọn phạm vi trước DAG15/26; giữ Idempotency-Key và không tự gửi lại khi mất phản hồi',async()=>{
 const client=new MockApiClient('100');let writes=0,last;const api={request:r=>{if(r.method==='POST'&&r.path.endsWith('/goi')){writes++;last=r;return Promise.reject(new Error('Mất phản hồi sau khi gửi.'));}return client.request(r);}};
 await mount(api);await click('Chạy đồng bộ');await wait(()=>document.querySelector('dialog input[value="ALL"]'));assert.equal(document.querySelector('dialog input[value="ALL"]').checked,true);
 await act(async()=>document.querySelector('dialog input[value="DRL"]').click());await click('Xem kế hoạch');await wait(()=>document.querySelectorAll('.sy-dag li').length===15);assert.equal(writes,0);
 for(const code of ['MGHP','HOC_BONG','SHCN','DRL'])assert.ok(document.querySelector('dialog').textContent.includes(code));assert.match(document.querySelector('.sy-dag').textContent,/incremental/);
 await click('Xác nhận chạy');await wait(()=>document.querySelector('dialog [role=alert]'));assert.equal(writes,1);assert.equal(last.body.mode,'auto');assert.ok(last.headers['Idempotency-Key']);assert.equal(last.contextPath,'/quan-tri/dong-bo');
 const key=last.headers['Idempotency-Key'];await act(async()=>{await new Promise(r=>setTimeout(r,30));});assert.equal(writes,1);await click('Thử lại cùng yêu cầu');assert.equal(writes,2);assert.equal(last.headers['Idempotency-Key'],key);
});
test('Tab gói dùng kết quả lưu theo groupId, đủ15 bước và retry2 tài nguyên; kịch bản nằm trong modal phụ',async()=>{
 await mount();await click('Gói & Tiến độ');assert.ok(document.querySelector('button[aria-label="Theo dõi gói sync-demo-partial"]'));
 await click('Theo dõi gói sync-demo-partial');assert.match(document.querySelector('.sy-group-detail').textContent,/13 thành công/);assert.equal(document.querySelectorAll('.sy-group-steps tbody tr').length,15);
 await click('Chạy lại phần chưa đạt');await wait(()=>document.querySelectorAll('.sy-dag li').length===2);assert.deepEqual([...document.querySelectorAll('.sy-dag code')].map(x=>x.textContent),['staff','class-advisors']);await click('Đóng hộp thoại');
 await click('Kịch bản giả lập');await wait(()=>document.querySelector('dialog select'));await fill('Kịch bản nguồn','EPOCH_CHANGED');await click('Áp dụng kịch bản');await wait(()=>!document.querySelector('dialog[open]'));
 await click('Kịch bản giả lập');assert.equal(document.querySelector('dialog select').value,'EPOCH_CHANGED');
});
test('Lịch sử giữ lọc kết hợp, phân trang và lỗi trống; không tải tab lịch sử khi chưa mở',async()=>{
 const c=new MockApiClient('100');let reads=0;const api={request:r=>{if(r.path.includes('/lich-su'))reads++;return c.request(r);}};
 await mount(api);assert.equal(reads,0);await click('Lịch sử lượt');await wait(()=>document.querySelectorAll('.sy-history tbody tr').length===10);await click('Trang sau lịch sử');await wait(()=>document.querySelectorAll('.sy-history tbody tr').length===5);
 await fill('Tài nguyên lịch sử','staff');await fill('Gói lịch sử','sync-demo-partial');await fill('Trạng thái lượt','FAILED');await click('Lọc lịch sử');await wait(()=>document.querySelectorAll('.sy-history tbody tr').length===1);assert.match(document.querySelector('.sy-history tbody').textContent,/SOURCE_UNAVAILABLE/);
 await click('SOURCE_UNAVAILABLE');assert.match(document.querySelector('dialog').textContent,/Trong lượt export/);await click('Đóng hộp thoại');
 await fill('Trạng thái lượt','RUNNING');await click('Lọc lịch sử');await wait(()=>document.querySelector('.sy-history .ds-state--empty'));
});
test('Phiên chưa có gói vẫn kích hoạt được, trạng thái gói/lịch sử trống rõ ràng',async()=>{
 const client=new MockApiClient('100'),api={async request(r){const response=await client.request(r);if(r.path.includes('/trang-thai'))response.data.groups=[];if(r.path.includes('/lich-su')){response.data.items=[];response.data.page.totalElements=0;response.data.page.totalPages=0;}return response;}};
 await mount(api);await click('Gói & Tiến độ');assert.match(document.querySelector('[role=tabpanel]:not([hidden])').textContent,/Chưa có gói đồng bộ/);await click('Lịch sử lượt');await wait(()=>document.querySelector('.sy-history .ds-state--empty'));
 await click('Chạy đồng bộ');await click('Xem kế hoạch');await wait(()=>document.querySelectorAll('.sy-dag li').length===26);
});

test('Tổng quan lọc nhanh đúng lỗi chưa giải quyết và tài nguyên chưa có baseline, không che lỗi bằng checkpoint cũ',async()=>{
 await mount();await click('Đang lỗi');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,2);assert.match(document.querySelector('.sy-resources tbody').textContent,/SOURCE_UNAVAILABLE/);assert.match(document.querySelector('.sy-resources tbody').textContent,/PARENT_NOT_READY/);
 const staff=[...document.querySelectorAll('.sy-resources tbody tr')].find(r=>r.textContent.includes('staff'));assert.match(staff.textContent,/incremental/);await click('Xem lỗi staff');assert.match(document.querySelector('dialog').textContent,/Khắc phục/);await click('Đóng hộp thoại');
 await click('Chưa khởi tạo');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,10);await click('Trang sau tài nguyên');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,1);
 await click('Sẵn sàng');assert.equal(document.querySelectorAll('.sy-resources tbody tr').length,10);assert.match(document.querySelector('.sy-resources .sy-range').textContent,/13/);
});
import { MockAuthzBackend } from '../src/mock/authz/MockAuthzBackend.ts';
import { MockSyncBackend } from '../src/mock/sync/MockSyncBackend.ts';
test('GET lịch sử chậm vẫn hoàn tất khi overview polling750ms, không bị hủy đói dữ liệu',async t=>{
 const auth=new MockAuthzBackend(),sync=new MockSyncBackend(auth),client=new MockApiClient('100',{},auth,sync);t.after(()=>sync.close());
 await client.request({method:'POST',path:'/api/ctsv/nen-tang/quan-tri/dong-bo/goi',headers:{'Idempotency-Key':crypto.randomUUID()},body:{scope:'ALL',mode:'auto'}});
 const api={async request(r){if(r.path.includes('/lich-su'))await new Promise((resolve,reject)=>{const abort=()=>{clearTimeout(timer);reject(new Error('Request aborted'));};const timer=setTimeout(()=>{r.signal?.removeEventListener('abort',abort);resolve();},1200);r.signal?.addEventListener('abort',abort,{once:true});});return client.request(r);}};
 await mount(api);await click('Lịch sử lượt');for(let i=0;i<17;i++)await act(async()=>{await new Promise(r=>setTimeout(r,100));});assert.ok(document.querySelectorAll('.sy-history tbody tr').length>0,'Lịch sử phải hiện dù overview liên tục cập nhật');
});

