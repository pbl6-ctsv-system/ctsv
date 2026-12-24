// Real four React tables + download controls. API-client STUB; no DB/screenshots.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
import '/src/shared/styles/tokens.css';import workspace from '/src/features/hocbong/HocBongWorkspace.module.css';
import {RunResults} from '/src/features/hocbong/components/RunResults.tsx';import {TruocHoiDong} from '/src/features/hocbong/components/TruocHoiDong.tsx';import {HoiDong,newCouncilMemory} from '/src/features/hocbong/components/HoiDong.tsx';import {ReviewDetail} from '/src/features/hocbong/components/ReviewDetail.tsx';import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';
import {ApiError} from '/src/shared/auth/auth-client.mjs';import {round,semester} from '/tests/fixtures/hocbong-grouped.mjs';import {rev,run,result,summary} from '/tests/fixtures/hocbong-runs.mjs';
const params=new URL(location.href).searchParams,view=params.get('view'),mode=params.get('mode');
const groups=[{...summary,studentCount:24,eligibleCount:24,notAssessedCount:0,selectedCount:12,totalAmount:'1200'},{...summary,groupId:'402',group:{...summary.group,groupId:'402',groupName:'Nhóm thứ hai'},studentCount:1,eligibleCount:1,notAssessedCount:0,selectedCount:1,totalAmount:'100'}];
const students=Array.from({length:25},(_,i)=>({...result,id:String(41+i),studentId:String(1001+i),studentNumber:'SYN-'+i,studentName:'Sinh viên '+String(i).padStart(3,'0'),className:i===1?null:'23T_DT1',groupId:i===24?'402':result.groupId,displayOrder:i+1}));
const rows=students.map((a,i)=>({resultId:a.id,studentId:a.studentId,semesterId:semester.id,decision:i%2===0?'CAP':'KHONG_CAP',finalAmount:i%2===0?'100':'0',reason:null,autoResult:a}));
const revision={id:'501',number:1,runId:run.id,resultHash:rev,parentRevisionId:null,sourceExportId:null,datasetHash:'a'.repeat(64),state:'draft',createdBy:'81',createdAt:'2026-12-18T00:00:00Z',eligibleCount:25,grantedCount:13,totalAmount:'1300',groups,documentIds:[]};
const ctag='"hb-council-'+run.id+'-501-'+revision.datasetHash+'"',state=window.__finalAwards={calls:[],denied:0,ended:new Set()};
const accountId='a0860000-1213-4000-8000-000000000081';
const client={accountId:()=>accountId,sessionGeneration:()=>1,onSessionEnded:fn=>{state.ended.add(fn);return()=>state.ended.delete(fn);},request:async(path,options={})=>{
 state.calls.push({path,method:options.method??'GET'});const url=new URL(path,location.origin);let body,etag='"'+rev+'"';
 if(path==='/api/xac-thuc/toi')body={accountId};
 else if(url.pathname.endsWith('/danh-sach-nhan-hoc-bong'))body={roundId:round.id,runId:run.id,revisionId:revision.id,confirmed:mode!=='unconfirmed'};
 else if(url.pathname.endsWith('/danh-sach-nhan-hoc-bong.xlsx')){
  if(mode==='denied')throw new ApiError(403,'FORBIDDEN',[]);
  if(mode==='slow')await new Promise(r=>setTimeout(r,700));if(options.signal?.aborted)throw new DOMException('Aborted','AbortError');
  const filename='2025-2026_HKII_Dot1_'+(url.searchParams.get('groupId')==='402'?'Nhóm thứ hai':url.searchParams.has('groupId')?'Nhóm thực hành':'TatCaNhom')+'.xlsx';
  return new Response('PK-SYN',{headers:{'Content-Type':'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet','Content-Disposition':"attachment; filename*=UTF-8''"+encodeURIComponent(filename)}});
 }
 else if(url.pathname.endsWith('/hoi-dong')){body={runId:run.id,resultHash:rev,current:revision,councilEtag:ctag,canSave:false,blockingReasons:['ROUND_NOT_EDITABLE'],allowedActions:[]};etag=ctag;}
 else if(url.pathname.endsWith('/ket-qua')){
  const council=url.pathname.includes('/hoi-dong/')||url.pathname.includes('/kiem-tra/');let chosen=council?rows:students;const gid=url.searchParams.get('groupId'),q=url.searchParams.get('q');chosen=chosen.filter(r=>(!gid||(r.autoResult??r).groupId===gid)&&(!q||(r.autoResult??r).studentName.includes(q)));const p=Number(url.searchParams.get('page')??0);body={...(council?{}:{runId:run.id,resultHash:rev,groups}),items:chosen.slice(p*20,p*20+20),page:p,size:20,totalElements:chosen.length};
 }
 else if(url.pathname.endsWith('/lan-xet/'+run.id))body=run;
 else throw Error('Unexpected fixture request '+path);
 return Response.json(body,{headers:{ETag:etag}});
}};
const common={client,roundId:round.id,runId:run.id,onForbidden:()=>{state.denied++;},onBack:()=>{}};
const review={body:{review:{id:'61',roundId:round.id,runId:run.id,revisionId:'501',documentId:'71',documentVersionId:'72',state:'confirmed',submittedBy:'81',submittedAt:'2026-12-18T00:00:00Z',reviewedBy:'82',reviewedAt:'2026-12-18T01:00:00Z',reason:null},council:revision,documentVersion:{id:'72',number:1,file:{id:'73',fileName:'SYN.pdf'},createdAt:'2026-12-18T00:00:00Z',lockedAt:'2026-12-18T01:00:00Z'},effectivity:{rowCount:25,grantedCount:13,totalAmount:'1300'}},etag:'"review"'};
const component=view==='council'?React.createElement(HoiDong,{...common,semesterId:semester.id,memory:newCouncilMemory(),onWorkflowChanged:()=>{}}):view==='before'?React.createElement(TruocHoiDong,common):view==='review'?React.createElement(ReviewDetail,{client,view:review,command:{ready:true,busy:false,intent:null},onRefresh:()=>{},onForbidden:common.onForbidden,canOpenRound:false,refreshing:false}):React.createElement(RunResults,common);
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(HocBongPermissions.Provider,{value:['hocbong.kkht.round.read']},React.createElement('div',{className:workspace.workspace+' '+workspace.viewport},React.createElement('div',{className:workspace.canvas},component))));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
async function open(view,mode='',width=1440){const context=await browser.newContext({viewport:{width,height:950},acceptDownloads:true}),page=await context.newPage();page.setDefaultTimeout(12000);const errors=[];page.on('pageerror',e=>errors.push(e.message));await page.route('**/__final-awards*',r=>r.fulfill({contentType:'text/html',body:html}));await page.goto(origin+'/__final-awards?view='+view+'&mode='+mode);return{context,page,errors};}
try{
 for(const view of ['results','before','council','review']){
  const {context,page,errors}=await open(view);try{
   const first=page.getByRole('row').filter({hasText:'SYN-0'});await expect(first).toBeVisible();const headers=await first.locator('xpath=ancestor::table').getByRole('columnheader').allTextContents();assert.deepEqual(headers.slice(headers.indexOf('Họ tên'),headers.indexOf('Họ tên')+3),['Họ tên','Lớp','Khóa']);const cells=await first.getByRole('cell').allTextContents();assert.equal(cells[headers.indexOf('Lớp')],'23T_DT1');const second=page.getByRole('row').filter({hasText:'SYN-1',hasNotText:'SYN-10'}).first();await expect(second).toBeVisible();assert.equal((await second.getByRole('cell').allTextContents())[headers.indexOf('Lớp')],'—');assert.deepEqual(errors,[]);passed++;
  }finally{await context.close();}
 }
 for(const width of [1440,390]){
  const {context,page,errors}=await open('council','',width);try{
   const button=page.getByRole('button',{name:'Xuất danh sách nhận HB',exact:true});await expect(button).toBeEnabled();let pending=page.waitForEvent('download');await button.click();assert.equal((await pending).suggestedFilename(),'2025-2026_HKII_Dot1_TatCaNhom.xlsx');
   await page.getByRole('combobox',{name:'Nhóm CTĐT',exact:true}).selectOption('402');await page.getByRole('searchbox',{name:'Tìm theo tên sinh viên'}).fill('Không khớp');await expect(page.getByText('Không có sinh viên phù hợp.',{exact:true})).toBeVisible();pending=page.waitForEvent('download');await button.click();assert.equal((await pending).suggestedFilename(),'2025-2026_HKII_Dot1_Nhóm thứ hai.xlsx');const calls=await page.evaluate(()=>window.__finalAwards.calls),downloads=calls.filter(c=>c.path.includes('.xlsx'));assert.equal(downloads.length,2);assert(downloads[1].path.endsWith('?groupId=402'));assert(!downloads[1].path.includes('q='));assert(calls.every(c=>c.method==='GET'));assert.deepEqual(errors,[]);passed++;
  }finally{await context.close();}
 }
 for(const mode of ['unconfirmed','denied','slow']){
  const {context,page,errors}=await open('council',mode);try{
   const button=page.getByRole('button',{name:'Xuất danh sách nhận HB',exact:true});
   if(mode==='unconfirmed'){await expect(button).toBeDisabled();assert.equal((await page.evaluate(()=>window.__finalAwards.calls)).filter(c=>c.path.includes('.xlsx')).length,0);}
   else if(mode==='denied'){await expect(button).toBeEnabled();await button.click();await expect.poll(()=>page.evaluate(()=>window.__finalAwards.denied)).toBe(1);await expect(button).toBeDisabled();}
   else{let downloads=0;page.on('download',()=>downloads++);await expect(button).toBeEnabled();await button.click();await page.evaluate(()=>{for(const fn of window.__finalAwards.ended)fn();});await page.waitForTimeout(1000);assert.equal(downloads,0);await expect(button).toBeDisabled();}
   assert.deepEqual(errors,[]);passed++;
  }finally{await context.close();}
 }
 console.log('PASS '+passed+' browser cases: four class tables, read-only export all/group desktop/mobile, unconfirmed, revoke, session abort (STUB).');
}finally{await browser.close();}
