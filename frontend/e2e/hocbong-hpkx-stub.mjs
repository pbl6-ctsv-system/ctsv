// Real React components with API-client STUB, no app Auth/backend/DB or screenshots.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
import {RunResults} from '/src/features/hocbong/components/RunResults.tsx';
import {HoiDong,newCouncilMemory} from '/src/features/hocbong/components/HoiDong.tsx';
import {SelectionBudgetBar} from '/src/features/hocbong/components/SelectionBudgetBar.tsx';
import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';
import {ApiError} from '/src/shared/auth/auth-client.mjs';
import {round} from '/tests/fixtures/hocbong-grouped.mjs';import {rev,run,result,results,summary,detail} from '/tests/fixtures/hocbong-runs.mjs';
const view=new URL(location.href).searchParams.get('view'),r={...result,tuition:'0',automaticAmount:null},g={...summary,totalAmount:null,remaining:null};
const evidence={...detail,result:r,sourceBasis:{...detail.sourceBasis,tuitionId:null,tuition:{rowId:null,actualPaid:null,tuitionDue:null,issues:['MISSING_TUITION']}},amountBasis:{...detail.amountBasis,formula:'TUITION_DUE',tuition:null,unrounded:null,rounded:null,stage:'AMOUNT_UNAVAILABLE'}};
const state=window.__hpkx={calls:[]},ctx={runId:run.id,resultHash:rev,current:null,councilEtag:'"hb-council-'+run.id+'-0-'+rev+'"',canSave:true,blockingReasons:[],allowedActions:['council.save','council.preview']};
const client={accountId:()=> '81',sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path,options={})=>{
 const command=options.body?JSON.parse(options.body):null;state.calls.push({path,method:options.method??'GET',command});let body,etag='"'+rev+'"';
 if(path==='/api/xac-thuc/toi')body={accountId:'81'};
 else if(path.endsWith('/hoi-dong')){body=ctx;etag=ctx.councilEtag;}
 else if(path.endsWith('/hoi-dong/xem-truoc')){const grant=command.selection.mode==='all'||command.selection.mode==='explicit'&&command.selection.resultIds.includes(r.id),edit=command.changes.find(c=>c.resultId===r.id);if(grant&&!edit?.finalAmount)throw new ApiError(409,'COUNCIL_AMOUNT_REQUIRED');const total=grant?edit.finalAmount:'0';body={runId:run.id,resultHash:rev,sourceExportId:null,eligibleCount:1,grantedCount:grant?1:0,totalAmount:total,groups:[{...summary,selectedCount:grant?1:0,totalAmount:total,remaining:grant?'-123.001':summary.budget}],affectedAdjustmentResultIds:[]};}
 else if(path.endsWith('/ket-qua/'+r.id))body=evidence;
 else if(path.includes('/ket-qua?'))body={...results,groups:[g],items:view==='council'?[r]:[r,results.items[1]],totalElements:view==='council'?1:2};
 else if(path.endsWith('/lan-xet/'+run.id))body={...run,context:{...run.context,pipelineVersion:'KKHT-GROUPS-FULL-4'}};
 else throw new Error('Unexpected harness request '+path);
 return Response.json(body,{headers:{ETag:etag}});
}};
const common={client,roundId:round.id,runId:run.id,onForbidden:()=>{},onBack:()=>{}};
const component=view==='budget'?React.createElement(SelectionBudgetBar,{count:2,total:null,onShowFunds:()=>{}}):view==='council'?React.createElement(HoiDong,{...common,semesterId:'1',memory:newCouncilMemory(),onWorkflowChanged:()=>{}}):React.createElement(RunResults,common);
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(HocBongPermissions.Provider,{value:['hocbong.kkht.round.read','hocbong.kkht.decision.manage']},component));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
try{for(const width of [1440,390])for(const view of ['results','budget','council']){
 const context=await browser.newContext({viewport:{width,height:950}}),page=await context.newPage(),errors=[];page.setDefaultTimeout(12000);page.on('pageerror',e=>errors.push(e.message));
 await page.route('**/__hpkx-harness*',r=>r.fulfill({contentType:'text/html',body:html}));
 try{await page.goto(origin+'/__hpkx-harness?view='+view);
  if(view==='results'){
   await expect(page.getByRole('row').filter({hasText:'SYN-A'})).toContainText('Chưa tính được');
   await page.getByRole('button',{name:'Xem căn cứ SYN-A',exact:true}).click();const dialog=page.getByRole('dialog',{name:'Căn cứ xét sinh viên'});
   await expect(dialog).toContainText('Thiếu dòng học phí tại kỳ xét');await expect(dialog).toContainText('Chưa tính được giá trị học bổng');await expect(dialog).toContainText('Mức B');
  }else if(view==='budget'){
   await expect(page.getByRole('status')).toContainText('Thiếu dữ liệu');await expect(page.getByRole('status')).toContainText('Chưa xác định đủ số dư quỹ');await expect(page.getByText('Không có nhóm vượt quỹ',{exact:true})).toHaveCount(0);
  }else{
   await expect(page.getByRole('combobox',{name:'Quyết định SYN-A'})).toBeEnabled();await page.getByRole('button',{name:'Cấp cho toàn bộ sinh viên đủ điều kiện',exact:true}).click();
   await expect(page.getByText('Sinh viên được chọn Cấp chưa có tiền tự động. Hãy nhập số tiền cuối và lý do điều chỉnh.',{exact:true})).toBeVisible();
   await page.getByRole('button',{name:'Điều chỉnh',exact:true}).click();const d=page.getByRole('dialog',{name:'Điều chỉnh số tiền nhận học bổng'});await expect(d.getByRole('textbox',{name:'Số tiền cuối (VND)',exact:true})).toHaveValue('');
   await d.getByRole('textbox',{name:'Số tiền cuối (VND)',exact:true}).fill('123');await d.getByRole('button',{name:'Áp dụng số tiền',exact:true}).click();await expect(d).toContainText('Nhập lý do khi tiền cuối khác tiền tự động.');
   await d.getByRole('textbox',{name:'Lý do điều chỉnh',exact:true}).fill('Theo biên bản');await d.getByRole('button',{name:'Áp dụng số tiền',exact:true}).click();await expect(d).toHaveCount(0);await expect(page.getByRole('button',{name:'Lưu bản nháp Hội đồng',exact:true})).toBeEnabled();
  }
  const calls=await page.evaluate(()=>window.__hpkx.calls);assert(calls.every(c=>c.method==='GET'||c.path.endsWith('/xem-truoc')));assert.deepEqual(errors,[]);passed++;console.log('HPKX COMPONENT STUB PASS '+view+' '+width);
 }catch(e){console.error(JSON.stringify({view,width,errors,body:(await page.locator('body').innerText()).slice(0,2800)}));throw e;}finally{await context.close();}
}console.log(JSON.stringify({passed,boundary:'React/API-client STUB',database:'NONE'}));}finally{await browser.close();}
