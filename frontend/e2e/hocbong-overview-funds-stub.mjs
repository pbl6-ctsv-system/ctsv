// Real RoundPreparation/GroupFunds, validators and AUTHZ transport; synthetic API only.
import {chromium} from 'playwright-core';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';
import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
const {useState}=React;
import '/src/shared/styles/tokens.css';
import {RoundPreparation} from '/src/features/hocbong/components/RoundPreparation.tsx';
import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';
import {createHocBongClient} from '/src/features/hocbong/api/authz-client.mjs';
import {apiJson,downloadBlob} from '/src/shared/api/http.ts';
import {ApiError} from '/src/shared/auth/auth-client.mjs';
import {round as fixture,group} from '/tests/fixtures/hocbong-grouped.mjs';
import {list,version,roundTag,rev} from '/tests/fixtures/hocbong-funds.mjs';
const scenario=new URL(location.href).searchParams.get('scenario');
const round={...fixture,status:'confirmed'},memory={unknownGroupKey:scenario==='unknown'?group.groupId:null};
const state=window.__overview={calls:[],stored:true,missing:false,delay:scenario==='delay',down:false,stale:false,httpStatus:0,forbidden:0,releases:[]};
const raw={accountId:()=> 'a1290000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path,options={})=>{
 state.calls.push({path,method:options.method??'GET'});
 if((options.method??'GET')!=='GET')throw Error('Overview must never mutate funds');
 if(path==='/api/xac-thuc/toi')return Response.json({accountId:raw.accountId()});
 if(path.endsWith('/ngu-canh-chay-xet'))return Response.json({roundEtag:roundTag,contextRevision:rev,fundRevision:rev,canStart:false,blockingReasons:['ROUND_NOT_EDITABLE'],activeRunId:null,latestRunId:null});
 if(path.includes('/lan-xet?'))return Response.json({items:[],page:0,size:20,totalElements:0});
 if(path.endsWith('/quy')){
  const value=structuredClone(list);value.roundEtag=state.stale?'"other-round-version"':roundTag;
  value.groups[0].fund.current=state.stored?structuredClone(version):null;
  if(state.missing)value.groups[0].fund.sourceOpeningBalance=null;
  const status=state.httpStatus,down=state.down;
  // Intentionally ignore abort in this double, to exercise the component's stale-response guard.
  if(state.delay){state.delay=false;await new Promise(resolve=>state.releases.push(resolve));}
  if(status)throw new ApiError(status,status===403?'FORBIDDEN':'VERSION_CONFLICT');
  if(down)throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');
  return Response.json(value);
 }
 throw Error('Unexpected overview fixture path '+path);
}};
const client=createHocBongClient(raw,{apiJson,downloadBlob});
function App(){
 const [opened,setOpened]=useState(true),[screen,setScreen]=useState('overview'),[epoch,setEpoch]=useState(0);
 return React.createElement(HocBongPermissions.Provider,{value:['hocbong.kkht.round.manage']},
  React.createElement('button',{onClick:()=>setOpened(false)},'Quay lại danh sách'),
  React.createElement('button',{onClick:()=>{setScreen('overview');setOpened(true);}},'Mở lại đợt xét'),
  React.createElement('button',{onClick:()=>setScreen('overview')},'Về Tổng quan'),
  React.createElement('button',{onClick:()=>setEpoch(n=>n+1)},'Tải lại đợt'),
  opened?React.createElement(RoundPreparation,{key:epoch,client,round,etag:roundTag,screen,onNavigate:setScreen,fundMemory:memory,councilMemory:()=>({}),onReload:()=>{},onForbidden:()=>{state.forbidden++;},onBusy:()=>{},onRunLocked:()=>{}}):React.createElement('h1',null,'Danh sách đợt'));
}
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(App));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let context,passed=0,pageErrors=[];
async function open(scenario='stored'){
 context=await browser.newContext();const page=await context.newPage();page.setDefaultTimeout(7000);
 pageErrors=[];page.on('pageerror',error=>pageErrors.push(error.message));
 await page.route(url=>url.pathname.startsWith('/api/'),r=>r.abort());
 await page.route('**/e2e/overview-funds-fixture**',r=>r.fulfill({contentType:'text/html',body:html}));
 await page.goto(origin+'/e2e/overview-funds-fixture?scenario='+scenario);
 await page.getByRole('region',{name:'Tổng quan chuẩn bị',exact:true}).waitFor();return page;
}
const stored='Đã có phiên quỹ được lưu',unconfirmed='Có nhóm chưa xác nhận quỹ';
async function text(page,value){await page.getByText(value,{exact:true}).waitFor({state:'visible'});}
async function readonly(page){const calls=await page.evaluate(()=>window.__overview.calls);assert(calls.every(c=>c.method==='GET'));assert(!calls.some(c=>/xem-truoc|kiem-tra-du-lieu|\/phien/.test(c.path)));}
async function run(name,work){try{await work();assert.deepEqual(pageErrors,[]);passed++;console.log(name+' PASS');}finally{await context?.close();}}
try{
 await run('OVF01-confirmed-round-overview-reads-saved-fund-without-opening-tab',async()=>{const p=await open();await text(p,stored);await text(p,'Phiên quỹ đã lưu: 1/1 nhóm.');assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),1);await readonly(p);});
 await run('OVF02-reopen-and-browser-reload-read-server-again',async()=>{const p=await open();await text(p,stored);await p.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await p.evaluate(()=>{window.__overview.stored=false;});await p.getByRole('button',{name:'Mở lại đợt xét',exact:true}).click();await text(p,unconfirmed);assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),2);await p.reload();await text(p,stored);await readonly(p);});
 await run('OVF03-return-from-funds-tab-reloads-metadata',async()=>{const p=await open();await text(p,stored);await p.getByRole('button',{name:'Đến quỹ nhóm',exact:true}).click();await p.getByRole('region',{name:'Quỹ của các nhóm',exact:true}).getByText('3.400.000,133333332132 VND',{exact:true}).waitFor();await p.evaluate(()=>{window.__overview.stored=false;});await p.getByRole('button',{name:'Về Tổng quan',exact:true}).click();await text(p,unconfirmed);await readonly(p);});
 await run('OVF04-loading-never-claims-saved-until-read-completes',async()=>{const p=await open('delay');await text(p,'Đang đọc hoặc xử lý quỹ');assert.equal(await p.getByText(stored,{exact:true}).count(),0);await p.evaluate(()=>{window.__overview.releases.splice(0).forEach(resolve=>resolve());});await text(p,stored);await readonly(p);});
 await run('OVF05-read-error-and-explicit-reload',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.down=true;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Chưa đọc được quỹ');assert.equal(await p.getByText(stored,{exact:true}).count(),0);await p.evaluate(()=>{window.__overview.down=false;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,stored);await readonly(p);});
 for(const mode of ['stale','httpStatus'])await run('OVF06-'+mode+'-requires-current-round-context',async()=>{const p=await open();await text(p,stored);await p.evaluate(mode=>{window.__overview[mode]=mode==='stale'?true:412;},mode);await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Cần tải lại ngữ cảnh đợt');await readonly(p);});
 await run('OVF07-late-unmounted-read-cannot-replace-current-observation',async()=>{const p=await open('delay');await text(p,'Đang đọc hoặc xử lý quỹ');await p.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await p.evaluate(()=>{window.__overview.stored=false;});await p.getByRole('button',{name:'Mở lại đợt xét',exact:true}).click();await text(p,unconfirmed);await p.evaluate(()=>{window.__overview.releases.splice(0).forEach(resolve=>resolve());});await text(p,unconfirmed);assert.equal(await p.getByText(stored,{exact:true}).count(),0);await readonly(p);});
 await run('OVF08-ambiguous-write-still-needs-explicit-reconciliation',async()=>{const p=await open('unknown');await text(p,'Chưa xác định được kết quả lưu quỹ');assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),0);await readonly(p);});
 await run('OVF09-missing-balance-keeps-warning-from-server',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.missing=true;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Có nhóm thiếu số dư nguồn');await readonly(p);});
 await run('OVF10-forbidden-is-reported-to-parent-without-success',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.httpStatus=403;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Chưa đọc được quỹ');assert.equal(await p.evaluate(()=>window.__overview.forbidden),1);await readonly(p);});
 await run('OVF11-blocked-context-needs-root-reload-even-after-tab-switch',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.stale=true;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Cần tải lại ngữ cảnh đợt');const before=await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length);await p.evaluate(()=>{window.__overview.stale=false;});await p.getByRole('button',{name:'Đến quỹ nhóm',exact:true}).click();await p.getByRole('region',{name:'Quỹ của các nhóm',exact:true}).waitFor();await p.getByRole('button',{name:'Về Tổng quan',exact:true}).click();await text(p,'Cần tải lại ngữ cảnh đợt');assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),before);await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,stored);await readonly(p);});
 console.log(passed+' overview-fund browser cases PASS; synthetic API, no DB.');
}finally{await browser.close();}
