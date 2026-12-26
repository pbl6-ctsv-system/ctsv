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
import {run as completedRun} from '/tests/fixtures/hocbong-runs.mjs';
const scenario=new URL(location.href).searchParams.get('scenario');
const flow=scenario?.startsWith('flow-'),hasRun=flow&&!['flow-unconfirmed','flow-ready','flow-loading','flow-error','flow-stale'].includes(scenario);
const round={...fixture,status:flow?(scenario==='flow-confirmed'?'confirmed':'draft'):'confirmed'},memory={unknownGroupKey:scenario==='unknown'?group.groupId:null};
const state=window.__overview={calls:[],navigations:[],stored:scenario!=='flow-unconfirmed',missing:false,delay:scenario==='delay',down:scenario==='flow-confirmed',stale:false,httpStatus:0,forbidden:0,releases:[]};
const raw={accountId:()=> 'a1290000-1213-4000-8000-000000000001',sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path,options={})=>{
 state.calls.push({path,method:options.method??'GET'});
 if((options.method??'GET')!=='GET')throw Error('Overview must never mutate funds');
 if(path==='/api/xac-thuc/toi')return Response.json({accountId:raw.accountId()});
 if(path.endsWith('/ngu-canh-chay-xet')){
  if(scenario==='flow-loading')await new Promise(resolve=>state.releases.push(resolve));
  if(scenario==='flow-error')throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');
  const canStart=['flow-ready','flow-loading','flow-stale'].includes(scenario);
  return Response.json({roundEtag:scenario==='flow-stale'?'"stale-context"':roundTag,contextRevision:rev,fundRevision:rev,canStart,blockingReasons:canStart?[]:[flow?'FUND_DATA_NOT_READY':'ROUND_NOT_EDITABLE'],activeRunId:scenario==='flow-running'?completedRun.id:null,latestRunId:hasRun?completedRun.id:null});
 }
 if(path.includes('/lan-xet?'))return Response.json({items:[],page:0,size:20,totalElements:0});
 if(path.endsWith('/lan-xet/'+completedRun.id)){
  if(scenario==='flow-run-error')throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');
  const incomplete=['flow-running','flow-failed'].includes(scenario);
  return Response.json(incomplete?{...completedRun,status:scenario==='flow-running'?'running':'failed',phase:'validating',completedAt:null,resultAvailable:false,progress:{processed:0,total:2},nextPollAfterSeconds:scenario==='flow-running'?2:0}:completedRun);
 }
 if(path.includes('/ban-xuat?')){const items=scenario==='flow-saved'?[{id:'61',runId:completedRun.id,selectionId:'51',templateVersion:'KKHT-PRE-COUNCIL-1',createdBy:'9',createdAt:'2026-12-18T00:00:00Z'}]:[];return Response.json({items,page:0,size:20,totalElements:items.length});}
 if(path.endsWith('/hoi-dong')){const current=scenario==='flow-saved'?{id:'501',runId:completedRun.id,number:1,parentRevisionId:null,resultHash:rev,sourceExportId:null,datasetHash:'b'.repeat(64),state:'draft',createdBy:'9',createdAt:'2026-12-18T00:00:00Z',eligibleCount:0,grantedCount:0,totalAmount:'0',groups:[]}:null;const councilEtag='"hb-council-'+completedRun.id+'-'+(current?current.id:'0')+'-'+(current?current.datasetHash:rev)+'"';return Response.json({runId:completedRun.id,resultHash:rev,current,councilEtag,canSave:true,blockingReasons:[]},{headers:{ETag:councilEtag}});}
 if(path.endsWith('/hoi-dong/kiem-tra')){
  if(scenario==='flow-review-error')throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');
  const current=['flow-returned','flow-confirmed'].includes(scenario)?{id:'901',roundId:round.id,runId:completedRun.id,revisionId:'501',documentId:'701',documentVersionId:'801',state:scenario==='flow-returned'?'changes_requested':'confirmed',submittedBy:'81',submittedAt:'2026-12-18T00:00:00Z',reviewedBy:'82',reviewedAt:'2026-12-18T01:00:00Z',reason:scenario==='flow-returned'?'Cần sửa biên bản':null}:null;
  const workflowEtag='"hb-review-context-'+rev+'"';
  return Response.json({roundId:round.id,runId:completedRun.id,revisionId:null,current,workflowEtag,canSubmit:false,blockingReasons:['COUNCIL_NOT_READY']},{headers:{ETag:workflowEtag}});
 }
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
 return React.createElement(HocBongPermissions.Provider,{value:['hocbong.kkht.round.manage',...(flow?['hocbong.kkht.decision.manage']:[])]},
  React.createElement('button',{onClick:()=>setOpened(false)},'Quay lại danh sách'),
  React.createElement('button',{onClick:()=>{setScreen('overview');setOpened(true);}},'Mở lại đợt xét'),
  React.createElement('button',{onClick:()=>setScreen('overview')},'Về Tổng quan'),
  React.createElement('button',{onClick:()=>setEpoch(n=>n+1)},'Tải lại đợt'),
  opened?React.createElement(RoundPreparation,{key:epoch,client,round,etag:roundTag,screen,onNavigate:(next,runId)=>{state.navigations.push({screen:next,runId});if(!flow)setScreen(next);},fundMemory:memory,councilMemory:()=>({}),onReload:()=>{},onForbidden:()=>{state.forbidden++;},onBusy:()=>{},onRunLocked:()=>{}}):React.createElement('h1',null,'Danh sách đợt'));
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
const stored='Đã lưu quỹ',unconfirmed='Có nhóm chưa xác nhận quỹ';
async function text(page,value){await page.getByText(value,{exact:true}).filter({visible:true}).waitFor({state:'visible'});}
async function readonly(page){const calls=await page.evaluate(()=>window.__overview.calls);assert(calls.every(c=>c.method==='GET'));assert(!calls.some(c=>/xem-truoc|kiem-tra-du-lieu|\/phien/.test(c.path)));}
async function run(name,work){try{await work();assert.deepEqual(pageErrors,[]);passed++;console.log(name+' PASS');}finally{await context?.close();}}
try{
 await run('OVF01-confirmed-round-overview-reads-saved-fund-without-opening-tab',async()=>{const p=await open();await text(p,stored);await text(p,'Phiên quỹ đã lưu: 1/1 nhóm.');assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),1);await readonly(p);});
 await run('OVF02-reopen-and-browser-reload-read-server-again',async()=>{const p=await open();await text(p,stored);await p.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await p.evaluate(()=>{window.__overview.stored=false;});await p.getByRole('button',{name:'Mở lại đợt xét',exact:true}).click();await text(p,unconfirmed);assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),2);await p.reload();await text(p,stored);await readonly(p);});
 await run('OVF03-return-from-funds-tab-reloads-metadata',async()=>{const p=await open();await text(p,stored);await p.getByRole('button',{name:'Đến quỹ nhóm',exact:true}).click();await p.getByRole('region',{name:'Quỹ của các nhóm',exact:true}).getByText('3.400.000,133333332132 VND',{exact:true}).waitFor();await p.evaluate(()=>{window.__overview.stored=false;});await p.getByRole('button',{name:'Về Tổng quan',exact:true}).click();await text(p,unconfirmed);await readonly(p);});
 await run('OVF04-loading-never-claims-saved-until-read-completes',async()=>{const p=await open('delay');await text(p,'Đang đọc hoặc xử lý quỹ');assert.equal(await p.getByText(stored,{exact:true}).count(),0);await p.evaluate(()=>{window.__overview.releases.splice(0).forEach(resolve=>resolve());});await text(p,stored);await readonly(p);});
 await run('OVF05-read-error-and-explicit-reload',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.down=true;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Chưa đọc được quỹ');assert.equal(await p.getByText(stored,{exact:true}).count(),0);await p.evaluate(()=>{window.__overview.down=false;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,stored);await readonly(p);});
 for(const mode of ['stale','httpStatus'])await run('OVF06-'+mode+'-requires-current-round-context',async()=>{const p=await open();await text(p,stored);await p.evaluate(mode=>{window.__overview[mode]=mode==='stale'?true:412;},mode);await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Cần tải lại đợt xét');await readonly(p);});
 await run('OVF07-late-unmounted-read-cannot-replace-current-observation',async()=>{const p=await open('delay');await text(p,'Đang đọc hoặc xử lý quỹ');await p.getByRole('button',{name:'Quay lại danh sách',exact:true}).click();await p.evaluate(()=>{window.__overview.stored=false;});await p.getByRole('button',{name:'Mở lại đợt xét',exact:true}).click();await text(p,unconfirmed);await p.evaluate(()=>{window.__overview.releases.splice(0).forEach(resolve=>resolve());});await text(p,unconfirmed);assert.equal(await p.getByText(stored,{exact:true}).count(),0);await readonly(p);});
 await run('OVF08-ambiguous-write-still-needs-explicit-reconciliation',async()=>{const p=await open('unknown');await text(p,'Chưa xác định được kết quả lưu quỹ');assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),0);await readonly(p);});
 await run('OVF09-missing-balance-keeps-warning-from-server',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.missing=true;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Có nhóm thiếu số dư đầu kỳ');await readonly(p);});
 await run('OVF10-forbidden-is-reported-to-parent-without-success',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.httpStatus=403;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Chưa đọc được quỹ');assert.equal(await p.evaluate(()=>window.__overview.forbidden),1);await readonly(p);});
 await run('OVF11-blocked-context-needs-root-reload-even-after-tab-switch',async()=>{const p=await open();await text(p,stored);await p.evaluate(()=>{window.__overview.stale=true;});await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,'Cần tải lại đợt xét');const before=await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length);await p.evaluate(()=>{window.__overview.stale=false;});await p.getByRole('button',{name:'Đến quỹ nhóm',exact:true}).click();await p.getByRole('region',{name:'Quỹ của các nhóm',exact:true}).waitFor();await p.getByRole('button',{name:'Về Tổng quan',exact:true}).click();await text(p,'Cần tải lại đợt xét');assert.equal(await p.evaluate(()=>window.__overview.calls.filter(c=>c.path.endsWith('/quy')).length),before);await p.getByRole('button',{name:'Tải lại đợt',exact:true}).click();await text(p,stored);await readonly(p);});
 const runLabel='Đến chạy xét và lịch sử',exportLabel='Xem danh sách xuất',councilLabel='Xem kết quả Hội đồng',reviewLabel='Theo dõi hồ sơ đã gửi';
 const button=(p,name)=>p.getByRole('button',{name,exact:true});
 async function disabled(p,names){for(const name of names){const b=button(p,name);assert(await b.isDisabled(),name+' must be disabled');assert(await b.getAttribute('aria-describedby'),name+' needs an explanation');await b.evaluate(el=>el.click());}assert.deepEqual(await p.evaluate(()=>window.__overview.navigations),[]);}
 await run('OVG01-unconfirmed-funds-lock-next-steps-but-keep-inputs-accessible',async()=>{const p=await open('flow-unconfirmed');await text(p,unconfirmed);await text(p,'Xác nhận quỹ của tất cả nhóm trước khi chạy xét.');await disabled(p,[runLabel,exportLabel,councilLabel,reviewLabel]);assert(await button(p,'Xem phạm vi và cấu hình').isEnabled());assert(await button(p,'Đến quỹ nhóm').isEnabled());assert.equal(await p.getByRole('link',{name:reviewLabel,exact:true}).count(),0);await readonly(p);});
 await run('OVG02-ready-context-unlocks-run-only',async()=>{const p=await open('flow-ready');await text(p,'Đã đủ điều kiện chạy xét');await disabled(p,[exportLabel,councilLabel,reviewLabel]);await button(p,runLabel).click();assert.equal((await p.evaluate(()=>window.__overview.navigations))[0].screen,'chay-xet');await readonly(p);});
 await run('OVG03-stored-funds-alone-never-unlock-before-context-is-read',async()=>{const p=await open('flow-loading');await text(p,stored);await disabled(p,[runLabel,exportLabel,councilLabel,reviewLabel]);await p.evaluate(()=>window.__overview.releases.splice(0).forEach(resolve=>resolve()));await text(p,'Đã đủ điều kiện chạy xét');assert(await button(p,runLabel).isEnabled());await readonly(p);});
 for(const mode of ['error','stale'])await run('OVG04-'+mode+'-context-does-not-unlock-from-saved-funds',async()=>{const p=await open('flow-'+mode);await text(p,stored);await disabled(p,[runLabel,exportLabel,councilLabel,reviewLabel]);await readonly(p);});
 for(const mode of ['running','failed'])await run('OVG05-'+mode+'-keeps-history-without-enabling-results',async()=>{const p=await open('flow-'+mode);await text(p,'Lần xét 1 chưa có kết quả hoàn tất.');await disabled(p,[exportLabel,councilLabel,reviewLabel]);assert(await button(p,runLabel).isEnabled());await readonly(p);});
 await run('OVG06-completed-run-unlocks-export-and-council-without-requiring-an-export',async()=>{const p=await open('flow-completed');await text(p,'Chưa lưu bản nháp Hội đồng.');await text(p,'Chưa lưu bản xuất trước họp.');await disabled(p,[reviewLabel]);await button(p,exportLabel).click();await button(p,councilLabel).click();assert.deepEqual(await p.evaluate(()=>window.__overview.navigations),[{screen:'xuat-truoc-hoi-dong',runId:'21'},{screen:'ket-qua-hoi-dong',runId:'21'}]);assert(await button(p,runLabel).isEnabled());await readonly(p);});
 await run('OVG07-unreadable-run-keeps-history-but-locks-result-shortcuts',async()=>{const p=await open('flow-run-error');await text(p,'Chưa đọc được trạng thái lần xét.');await disabled(p,[exportLabel,councilLabel,reviewLabel]);assert(await button(p,runLabel).isEnabled());await readonly(p);});
 for(const mode of ['returned','confirmed'])await run('OVG08-'+mode+'-keeps-existing-review-and-history-accessible',async()=>{const p=await open('flow-'+mode);await text(p,mode==='returned'?'Phó phòng đã yêu cầu sửa.':'Phó phòng đã xác nhận kết quả.');const a=p.getByRole('link',{name:reviewLabel,exact:true});assert.equal(await a.getAttribute('href'),'/quan-ly/hoc-bong/kiem-tra');assert((await a.getAttribute('class')).includes('primary'));for(const name of [runLabel,exportLabel,councilLabel])assert(await button(p,name).isEnabled());if(mode==='confirmed')await text(p,'Chưa đọc được quỹ');await readonly(p);});
 await run('OVG09-review-read-error-does-not-enable-an-unverified-submission',async()=>{const p=await open('flow-review-error');await text(p,'Chưa đọc được trạng thái kiểm tra.');await disabled(p,[reviewLabel]);assert(await button(p,councilLabel).isEnabled());await readonly(p);});
 for(const width of [1440,390])await run('OVL01-overview-work-groups-adapt-'+width,async()=>{const p=await open('flow-completed');await p.setViewportSize({width,height:1000});const a=await p.getByRole('region',{name:'Chuẩn bị và chạy xét',exact:true}).boundingBox(),b=await p.getByRole('region',{name:'Hội đồng và kiểm tra',exact:true}).boundingBox();assert(a&&b);if(width===1440){assert(b.x>a.x+a.width);assert(Math.abs(a.y-b.y)<2);}else assert(b.y>=a.y+a.height);assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));});
 await run('OVL02-saved-stages-use-blue-circles-but-review-stays-pending',async()=>{const p=await open('flow-saved');await text(p,'Đã lưu phiên Hội đồng 1.');await text(p,'1 bản xuất đã lưu.');const list=p.getByRole('region',{name:'Tổng quan chuẩn bị',exact:true}).locator('li');await p.waitForFunction(()=>document.querySelectorAll('[data-hb-step-complete="true"]').length===5);const states=await list.evaluateAll(rows=>rows.map(e=>({done:e.getAttribute('data-hb-step-complete'),bg:getComputedStyle(e,'::before').backgroundColor,color:getComputedStyle(e,'::before').color})));assert.deepEqual(states.map(s=>s.done),['true','true','true','true','true','false']);for(const item of states.slice(0,5)){assert.equal(item.bg,'rgb(7, 87, 148)');assert.equal(item.color,'rgb(255, 255, 255)');}await readonly(p);});
 for(const [mode,done] of [['returned',false],['confirmed',true]])await run('OVL03-review-circle-follows-confirmation-'+mode,async()=>{const p=await open('flow-'+mode);await text(p,mode==='returned'?'Phó phòng đã yêu cầu sửa.':'Phó phòng đã xác nhận kết quả.');const step=p.getByRole('heading',{name:'Kiểm tra kết quả',exact:true}).locator('..');assert.equal(await step.getAttribute('data-hb-step-complete'),String(done));});
 await run('OVL04-existing-run-history-never-means-completed',async()=>{const p=await open('flow-running');await text(p,'Lần xét 1 chưa có kết quả hoàn tất.');assert.equal(await p.getByRole('heading',{name:'Chạy xét học bổng',exact:true}).locator('..').getAttribute('data-hb-step-complete'),'false');});
 console.log(passed+' overview-fund browser cases PASS; synthetic API, no DB.');
}finally{await browser.close();}
