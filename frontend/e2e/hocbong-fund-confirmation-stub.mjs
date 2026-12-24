// Real GroupFunds/validators/AUTHZ transport; synthetic API, no database or screenshots.
import {chromium} from 'playwright-core';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
import {GroupFunds} from '/src/features/hocbong/components/GroupFunds.tsx';
import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';
import {createHocBongClient} from '/src/features/hocbong/api/authz-client.mjs';import {apiJson,downloadBlob} from '/src/shared/api/http.ts';
import {round,group} from '/tests/fixtures/hocbong-grouped.mjs';import {fund,version,preview,roundTag,fundTag} from '/tests/fixtures/hocbong-funds.mjs';
const mode=new URL(location.href).searchParams.get('mode'),actions=mode==='denied'?['fund.preview']:['fund.preview','fund.confirm'];
const state=window.__confirmFund={current:mode==='fresh'?null:structuredClone(version),changed:mode==='changed',tag:fundTag,calls:[],versions:mode==='fresh'?[]:[structuredClone(version)]};
const raw={accountId:()=> 'a1290000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path,options={})=>{
 const method=options.method??'GET';state.calls.push({path,method});let value;
 if(path.endsWith('/xem-truoc')){value={...preview,currentVersionId:state.current?.id??null,fundEtag:state.tag,allowedActions:actions,confirmationRequired:!state.current||state.changed};if(mode==='legacy')delete value.confirmationRequired;if(mode==='malformed')value.confirmationRequired='false';}
 else if(method==='PUT'){
  const before=state.current,changed=!before||state.changed;
  if(changed){state.current=structuredClone(version);if(before){state.current.id=String(BigInt(before.id)+1n);state.current.previousVersionId=before.id;state.current.version=before.version+1;}state.tag='"fund-v'+(state.current.version+1)+'"';state.versions.unshift(state.current);}
  state.changed=false;value={fund:{...fund,current:state.current,needsConfirmation:false},fundEtag:state.tag,changed};
 }else if(path.includes('/phien?'))value={items:state.versions,page:0,size:20,totalElements:state.versions.length};
 else value={roundEtag:roundTag,semesterId:round.semester.id,allowedActions:actions,groups:[{group,fund:{...fund,current:state.current},fundEtag:state.tag}]};
 return Response.json(value,{headers:{ETag:state.tag}});
}};
const client=createHocBongClient(raw,{apiJson,downloadBlob});
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(HocBongPermissions.Provider,{value:['hocbong.kkht.round.manage']},React.createElement(GroupFunds,{client,round,etag:roundTag,onReload:()=>{},onForbidden:()=>{},onBusy:()=>{}})));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let context,pageErrors=[],passed=0;
async function open(mode){context=await browser.newContext();const p=await context.newPage();p.setDefaultTimeout(7000);pageErrors=[];p.on('pageerror',e=>pageErrors.push(e.message));await p.route(u=>u.pathname.startsWith('/api/'),r=>r.abort());await p.route('**/e2e/fund-confirmation-fixture**',r=>r.fulfill({contentType:'text/html',body:html}));await p.goto(origin+'/e2e/fund-confirmation-fixture?mode='+mode);await p.getByRole('button',{name:/^Xem trước quỹ /}).waitFor();return p;}
async function quote(p){await p.getByRole('button',{name:/^Xem trước quỹ /}).click();const d=p.getByRole('dialog',{name:'Xem trước quỹ nhóm',exact:true});await d.getByRole('heading',{name:/K97/}).waitFor();return d;}
const confirm=d=>d.getByRole('button',{name:/^(Đã xác nhận quỹ|Xác nhận quỹ)$/});
async function run(name,work){try{await work();assert.deepEqual(pageErrors,[]);passed++;console.log(name+' PASS');}finally{await context?.close();}}
try{
 await run('FCP01-unchanged-preview-disables-confirmation-on-every-open',async()=>{const p=await open('unchanged');for(let n=0;n<3;n++){const d=await quote(p);assert.equal(await confirm(d).isDisabled(),true);assert.equal(await confirm(d).textContent(),'Đã xác nhận quỹ');await d.getByText(/Quỹ và căn cứ tính không thay đổi/).waitFor();await d.getByRole('button',{name:'Đóng',exact:true}).click();}assert.equal(await p.evaluate(()=>window.__confirmFund.calls.filter(c=>c.method==='PUT').length),0);});
 await run('FCP02-first-confirmation-only-writes-once-then-disables',async()=>{const p=await open('fresh');const d=await quote(p);assert.equal(await confirm(d).isEnabled(),true);await confirm(d).click();const history=p.getByRole('dialog',{name:'Lịch sử quỹ nhóm',exact:true});await history.waitFor();await history.getByRole('button',{name:'Đóng',exact:true}).click();const again=await quote(p);assert.equal(await confirm(again).isDisabled(),true);assert.equal(await p.evaluate(()=>window.__confirmFund.calls.filter(c=>c.method==='PUT').length),1);});
 await run('FCP03-same-amount-with-changed-basis-still-allows-confirmation',async()=>{const p=await open('changed');const d=await quote(p);assert.equal(await confirm(d).isEnabled(),true);await confirm(d).click();await p.getByRole('dialog',{name:'Lịch sử quỹ nhóm',exact:true}).waitFor();assert.equal(await p.evaluate(()=>window.__confirmFund.current.version),2);assert.equal(await p.evaluate(()=>window.__confirmFund.calls.filter(c=>c.method==='PUT').length),1);});
 await run('FCP04-older-server-without-hint-retains-safe-confirmation-flow',async()=>{const p=await open('legacy');assert.equal(await confirm(await quote(p)).isEnabled(),true);});
 await run('FCP05-malformed-hint-does-not-enable-a-command',async()=>{const p=await open('malformed');await p.getByRole('button',{name:/^Xem trước quỹ /}).click();await p.getByRole('alert').waitFor();assert.equal(await p.getByRole('button',{name:/^(Đã xác nhận quỹ|Xác nhận quỹ)$/}).count(),0);assert.equal(await p.evaluate(()=>window.__confirmFund.calls.filter(c=>c.method==='PUT').length),0);});
 await run('FCP06-confirmation-hint-never-grants-an-absent-action',async()=>{const p=await open('denied');const d=await quote(p);assert.equal(await confirm(d).count(),0);});
 console.log(passed+' fund-confirmation browser cases PASS; synthetic API only.');
}finally{await browser.close();}
