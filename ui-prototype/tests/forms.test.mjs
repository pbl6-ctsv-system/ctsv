import './helpers/ui-loader.mjs';
import test from 'node:test';import assert from 'node:assert/strict';
import { JSDOM } from 'jsdom';import { createElement as h,act } from 'react';import { createRoot } from 'react-dom/client';
const dom=new JSDOM('<body><div id="root"></div></body>',{url:'http://localhost/'});
for(const k of ['window','document','HTMLElement','Event','Node'])globalThis[k]=dom.window[k];
globalThis.IS_REACT_ACT_ENVIRONMENT=true;
dom.window.HTMLDialogElement.prototype.showModal=function(){this.setAttribute('open','');};dom.window.HTMLDialogElement.prototype.close=function(){this.removeAttribute('open');};
const ui=await import('../src/shared/ui/index.tsx');const root=createRoot(document.querySelector('#root'));
test('Form controls gắn label/hint/lỗi đúng input, checkbox thao tác được, Modal hỗ trợ lg',async()=>{
 assert.equal(typeof ui.Input,'function');let checked=false;
 await act(async()=>root.render(h('div',{},h(ui.Input,{label:'Tài khoản',value:'103',onChange:()=>{},error:'Thiếu staffId'}),h(ui.CheckboxRow,{label:'Không giới hạn thời gian',checked,onChange:v=>{checked=v;}}))));
 const input=document.querySelector('input:not([type=checkbox])');assert.equal(document.querySelector(`label[for="${input.id}"]`).textContent,'Tài khoản');assert.equal(input.getAttribute('aria-invalid'),'true');assert.match(document.getElementById(input.getAttribute('aria-describedby').split(' ').at(-1)).textContent,/Thiếu staffId/);
 await act(async()=>document.querySelector('input[type=checkbox]').click());assert.equal(checked,true);
 await act(async()=>root.render(h(ui.Modal,{open:true,size:'lg',title:'Chi tiết',onClose:()=>{},footer:'Nút lưu'},'Nội dung')));
 assert.ok(document.querySelector('dialog.ds-modal--lg'));assert.ok(document.querySelector('.ds-modal-body'));assert.ok(document.querySelector('.ds-modal-footer'));
 await act(async()=>root.render(null));
});
