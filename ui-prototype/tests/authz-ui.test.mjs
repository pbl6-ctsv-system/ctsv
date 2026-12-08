import './helpers/ui-loader.mjs';
import test from 'node:test';import assert from 'node:assert/strict';import { JSDOM } from 'jsdom';
import { createElement as h,act } from 'react';
import { MockApiClient } from '../src/mock/MockApiClient.ts';
const dom=new JSDOM('<body><div id="root"></div></body>',{url:'http://localhost/quan-tri/phan-quyen'});
for(const k of ['window','document','HTMLElement','Event','MouseEvent','Node','AbortController'])globalThis[k]=dom.window[k];
globalThis.IS_REACT_ACT_ENVIRONMENT=true;
dom.window.HTMLDialogElement.prototype.showModal=function(){this.setAttribute('open','');};dom.window.HTMLDialogElement.prototype.close=function(){this.removeAttribute('open');};
const {createRoot}=await import('react-dom/client');
const {AuthzAdminPage}=await import('../src/features/authz-admin/AuthzAdminPage.tsx');const root=createRoot(document.querySelector('#root'));
const wait=async fn=>{for(let i=0;i<40;i++){await act(async()=>{await new Promise(r=>setTimeout(r,5));});if(fn())return;}assert.ok(fn(),'UI became ready');};
const click=async text=>{const el=[...document.querySelectorAll('button')].find(b=>b.textContent.includes(text));assert.ok(el,text);await act(async()=>el.click());};
test('Trang quản trị có 4 tab, bảng grant và form Cấp mới mặc định chặn C9',async()=>{
 await act(async()=>root.render(h(AuthzAdminPage,{api:new MockApiClient('100'),contextPath:'/quan-tri/phan-quyen'})));
 await wait(()=>document.querySelectorAll('[role=tab]').length===4);
 await wait(()=>document.querySelector('tbody')?.textContent.includes('dev.cba'));
 await click('Cấp quyền mới');await wait(()=>document.querySelectorAll('.ds-checkbox-row').length>0);
 const row=[...document.querySelectorAll('.ds-checkbox-row')].find(e=>e.textContent.includes('drl.signing.reconcile'));
 assert.ok(row);assert.equal(row.querySelector('input').checked,false);
 assert.ok(document.querySelector('textarea[required]'));
 await act(async()=>root.render(null));
});
test('Ma trận khóa mandatory, kill-switch bảo vệ admin/roles.manage, nhật ký có đối chiếu',async()=>{
 await act(async()=>root.render(h(AuthzAdminPage,{api:new MockApiClient('100'),contextPath:'/quan-tri/phan-quyen'})));
 await click('Ma trận vai trò');await wait(()=>[...document.querySelectorAll('.ds-checkbox-row')].some(e=>e.textContent.includes('ctsv.roles.manage')));
 const mandatory=[...document.querySelectorAll('.ds-checkbox-row')].find(e=>e.textContent.includes('ctsv.roles.manage'));
 assert.equal(mandatory.querySelector('input').disabled,true);
 await click('Tắt / Bật khẩn cấp');await wait(()=>document.querySelector('tbody')?.textContent.includes('Quản trị CTSV'));
 assert.ok([...document.querySelectorAll('tr')].some(row=>row.textContent.includes('ctsv.roles.manage') && row.querySelector('button:disabled')));
 await click('Nhật ký');await wait(()=>document.querySelector('tbody')?.textContent.includes('Phân công chuyên viên'));
 await click('Xem chi tiết');assert.ok(document.querySelector('.az-snapshot-comparison'));
 await act(async()=>root.render(null));
});

const control=label=>{const l=[...document.querySelectorAll('dialog label')].find(e=>e.textContent===label);assert.ok(l,label);return document.getElementById(l.htmlFor);};
const fill=async(label,value)=>act(async()=>{const el=control(label);const prototype=el.tagName==='SELECT'?window.HTMLSelectElement.prototype:el.tagName==='TEXTAREA'?window.HTMLTextAreaElement.prototype:window.HTMLInputElement.prototype;Object.getOwnPropertyDescriptor(prototype,'value').set.call(el,value);el.dispatchEvent(new Event(el.tagName==='SELECT'?'change':'input',{bubbles:true}));});
test('Lỗi ngày bắt đầu gắn đúng ô và focus, kể cả khi không giới hạn thời gian',async()=>{
 await act(async()=>root.render(h(AuthzAdminPage,{api:new MockApiClient('100'),contextPath:'/quan-tri/phan-quyen'})));
 await wait(()=>document.querySelector('tbody')?.textContent.includes('dev.cba'));await click('Cấp quyền mới');await wait(()=>document.querySelectorAll('.ds-checkbox-row').length>3);
 await fill('Tài khoản được cấp','103');await fill('Lý do thay đổi','Giao công việc thử nghiệm');await fill('Bắt đầu hiệu lực','');
 await act(async()=>document.querySelector('#create-grant').dispatchEvent(new Event('submit',{bubbles:true,cancelable:true})));
 const from=control('Bắt đầu hiệu lực');assert.equal(from.getAttribute('aria-invalid'),'true');assert.ok(document.activeElement===from);
 assert.match(document.getElementById(from.getAttribute('aria-describedby')).textContent,/bắt đầu/);
 await act(async()=>root.render(null));
});

test('Xung đột412 giữ reason, không tự gửi lại lệnh; Tải lại bản mới nhất chỉ đọc lại grant',async()=>{
 const client=new MockApiClient('100'),base='/api/ctsv/nen-tang/quan-tri/phan-quyen';let writes=0;
 const api={async request(r){
  if(r.method==='PUT' && r.path.includes('/cap-quyen/412/ngoai-le-chan')){
   writes++;
   if(writes===1){const current=await client.request({method:'GET',path:base+'/cap-quyen/412'});await client.request({method:'PUT',path:base+'/cap-quyen/412/ngoai-le-chan',headers:{'If-Match':current.headers.etag},body:{deniedPermissionCodes:[],reason:'Thay đổi từ phiên quản trị khác'}});}
  }
  return client.request(r);
 }};
 await act(async()=>root.render(h(AuthzAdminPage,{api,contextPath:'/quan-tri/phan-quyen'})));
 await wait(()=>document.querySelector('tbody')?.textContent.includes('dev.cba'));
 const row=[...document.querySelectorAll('tbody tr')].find(r=>r.textContent.includes('dev.cba')&&r.textContent.includes('Điểm rèn luyện'));await act(async()=>row.querySelector('button').click());
 await wait(()=>document.querySelector('dialog .az-permission-list'));
 await click('Lưu bỏ tích');await fill('Lý do thay đổi','Giữ phạm vi bỏ tích đã chọn');await click('Xác nhận thay đổi');
 await wait(()=>[...document.querySelectorAll('button')].some(b=>b.textContent==='Tải lại bản mới nhất'));
 assert.equal(control('Lý do thay đổi').value,'Giữ phạm vi bỏ tích đã chọn');assert.equal(writes,1);
 await click('Tải lại bản mới nhất');await wait(()=>document.querySelectorAll('dialog[open]').length===1&&document.querySelector('dialog .az-permission-list'));
 assert.equal(writes,1);assert.match(document.querySelector('dialog').textContent,/Chi tiết lượt cấp quyền/);
 await act(async()=>root.render(null));
});
test('Nhật ký chặn khoảng ngày sai ở UI trước khi gửi request',async()=>{
 const client=new MockApiClient('100');let reads=0;const api={request:r=>{if(r.path.includes('/nhat-ky'))reads++;return client.request(r);}};
 await act(async()=>root.render(h(AuthzAdminPage,{api,contextPath:'/quan-tri/phan-quyen'})));await click('Nhật ký');await wait(()=>document.querySelector('tbody'));
 const fromLabel=[...document.querySelectorAll('label')].find(l=>l.textContent==='Từ thời điểm');const input=document.getElementById(fromLabel.htmlFor);
 await act(async()=>{Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value').set.call(input,'2030-01-01T00:00');input.dispatchEvent(new Event('input',{bubbles:true}));});
 const before=reads;await click('Tra cứu');assert.equal(reads,before);assert.match(document.querySelector('.ds-field-error').textContent,/90 ngày/);
 await act(async()=>root.render(null));
});
