// Real GroupFunds React UI + API-client STUB. No app login, DB, credentials or screenshots.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';
import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
import {GroupFunds} from '/src/features/hocbong/components/GroupFunds.tsx';
import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';
import {round,group} from '/tests/fixtures/hocbong-grouped.mjs';
import {fund,version,preview,roundTag,fundTag} from '/tests/fixtures/hocbong-funds.mjs';
const mode=new URL(location.href).searchParams.get('mode'),readonly=mode==='readonly';
const items=Array.from({length:21},(_,i)=>({studentId:String(1001+i),mssv:'SYN-'+(i+1),reasons:i===0?['MISSING_TUITION']:i===1?['AMBIGUOUS_ACADEMIC','AMBIGUOUS_TUITION']:['SOURCE_NOT_PRESENT']}));
const policy={financialPolicy:'VALID_STUDENTS_ONLY_V1',excludedStudents:items};
const historical={...version,basis:{...version.basis,formatVersion:2,...policy}};
const actions=readonly?[]:['fund.preview','fund.confirm'];
const state=window.__fund={calls:[],saved:false,items};
const client={request:async(path,options={})=>{
 state.calls.push({path,method:options.method??'GET',body:options.body?JSON.parse(options.body):null});
 let body,etag=state.saved?'"saved"':fundTag;
 if(path.endsWith('/xem-truoc'))body={...preview,excludedStudents:state.items,allowedActions:actions};
 else if(path.endsWith('/phien/'+version.id)){body=historical;etag='"history"';}
 else if(path.includes('/phien?'))body={items:[historical],page:0,size:20,totalElements:1};
 else if(options.method==='PUT'){state.saved=true;etag='"saved"';body={fund:{...fund,current:historical},fundEtag:etag,changed:true};}
 else body={roundEtag:roundTag,semesterId:round.semester.id,allowedActions:actions,groups:[{group,fund:{...fund,current:state.saved?historical:null},fundEtag:etag}]};
 return Response.json(body,{headers:{ETag:etag}});
}};
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(HocBongPermissions.Provider,{value:readonly?['hocbong.kkht.round.read']:['hocbong.kkht.round.manage']},React.createElement(GroupFunds,{client,round,etag:roundTag,onReload:()=>{},onForbidden:()=>{},onBusy:()=>{}})));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
try{for(const width of [1440,390]){
 const context=await browser.newContext({viewport:{width,height:950}}),page=await context.newPage(),errors=[];page.setDefaultTimeout(10000);page.on('pageerror',e=>errors.push(e.message));
 await page.route('**/__fund-exclusions-harness*',route=>route.fulfill({contentType:'text/html',body:html}));
 try{
  await page.goto(origin+'/__fund-exclusions-harness');
  await page.getByRole('button',{name:'Xem trước quỹ',exact:false}).first().click();
  const d=page.getByRole('dialog',{name:'Xem trước quỹ nhóm',exact:true});await expect(d).toContainText('Bỏ qua 21 sinh viên');
  await d.getByText('Sinh viên bị bỏ qua (21)',{exact:true}).click();await expect(d).toContainText('SYN-1');await expect(d).toContainText('Thiếu học phí trong kỳ');await expect(d).toContainText('Trùng học vụ trong kỳ');
  await d.getByRole('button',{name:'Trang sau',exact:true}).click();await expect(d).toContainText('SYN-21');await expect(d.getByText('SYN-1',{exact:true})).toHaveCount(0);
  await d.getByRole('button',{name:'Xác nhận quỹ',exact:true}).click();await expect(page.getByRole('dialog',{name:'Lịch sử quỹ nhóm',exact:true})).toBeVisible();
  // Source now differs. History must still display the saved exclusions.
  await page.evaluate(()=>{window.__fund.items=[];});await page.getByRole('button',{name:'Xem phiên 1',exact:true}).click();
  const h=page.getByRole('dialog',{name:'Chi tiết phiên quỹ 1',exact:true});await expect(h).toContainText('Bỏ qua 21 sinh viên');await h.getByText('Sinh viên bị bỏ qua (21)',{exact:true}).click();await expect(h).toContainText('SYN-1');
  const calls=await page.evaluate(()=>window.__fund.calls);assert.equal(calls.filter(c=>c.method==='PUT').length,1);assert.deepEqual(Object.keys(calls.find(c=>c.method==='PUT').body).sort(),['previewRevision','roundEtag']);assert.deepEqual(errors,[]);
  passed++;console.log('FUND EXCLUSIONS COMPONENT STUB PASS preview/save/history/paging '+width);
 }catch(error){console.error(JSON.stringify({errors,body:(await page.locator('body').innerText()).slice(0,3500)}));throw error;}finally{await context.close();}
}
console.log(JSON.stringify({passed,database:'NONE',boundary:'GroupFunds React + API-client STUB'}));
}finally{await browser.close();}
