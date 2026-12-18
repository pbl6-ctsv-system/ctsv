// Real page/components; API-client STUB, no backend/DB, no screenshots.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
import {NhomCtdtPage} from '/src/features/hocbong/pages/NhomCtdtPage.tsx';import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';import {ApiError} from '/src/shared/auth/auth-client.mjs';
import {group,semester} from '/tests/fixtures/hocbong-grouped.mjs';
const scenario=new URL(location.href).searchParams.get('scenario'),base='/api/ctsv/hoc-bong/quan-ly/kkht/nhom-ctdt',second={...semester,id:'9007199254740994',code:'9720',name:'Kỳ cần bổ sung',semesterOrder:2};
const state=window.__balances={calls:[],amount:'-10.123456789012',other:null,version:1};
function detail(){return {...group,id:group.groupId,name:group.groupName,editable:false,lockReason:'GROUP_MEMBERSHIP_LOCKED',sourceAvailable:true,openingBalance:{semesterId:semester.id,semesterCode:semester.code,semesterName:semester.name,amount:state.amount},allowedActions:scenario==='readonly'?[]:['group.balance.manage']};}
function balance(id){const locked=scenario==='locked',v={groupId:group.groupId,semesterId:id,semesterCode:id===semester.id?semester.code:second.code,semesterName:id===semester.id?semester.name:second.name,amount:id===semester.id?state.amount:state.other,editable:!locked,lockReason:locked?'ROUND_REVIEW_IN_PROGRESS':null,etag:'"balance-'+state.version+'"',allowedActions:locked?[]:['group.balance.update']};return v;}
const client={accountId:()=> '81',sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path,options={})=>{
 const command=options.body?JSON.parse(options.body):null,method=options.method??'GET';state.calls.push({path,method,command,tag:options.headers?.['If-Match']});let body,etag='"group-v1"';
 if(path===base+'/nguon?')body={catalogRevision:'A'.repeat(43),cohorts:[],faculties:[],majors:[],programmes:[]};
 else if(path.startsWith(base+'?'))body={items:[detail()],page:0,size:20,totalElements:1};
 else if(path===base+'/'+group.groupId)body=detail();
 else if(path===base+'/'+group.groupId+'/so-du')body={items:[balance(semester.id),...(state.other===null?[]:[balance(second.id)])]};
 else if(path.startsWith(base+'/'+group.groupId+'/so-du/')){const id=path.split('/').at(-1);if(method==='PUT'){
  if(scenario==='stale'){state.amount='700';state.version++;throw new ApiError(412,'VERSION_CONFLICT');}
  if(id===semester.id)state.amount=command.amount;else state.other=command.amount;state.version++;if(scenario==='lost')throw new ApiError(503,'DEPENDENCY_UNAVAILABLE');
 }body=balance(id);etag=body.etag;}
 else if(path.includes('/hoc-ky?'))body={items:[semester,second],page:0,size:20,totalElements:2};
 else throw Error('Unexpected '+path);
 return Response.json(body,{headers:{ETag:etag}});
}};
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(HocBongPermissions.Provider,{value:scenario==='readonly'?['hocbong.kkht.round.read']:['hocbong.kkht.round.read','hocbong.kkht.config.manage']},React.createElement(NhomCtdtPage,{client})));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
try{for(const [scenario,width] of [...['edit','missing','locked','stale','lost','readonly'].map(s=>[s,1440]),['edit',390],['missing',390]]){
 const context=await browser.newContext({viewport:{width,height:950}}),page=await context.newPage(),errors=[];page.setDefaultTimeout(12000);page.on('pageerror',e=>errors.push(e.message));
 await page.route('**/__opening-balances*',r=>r.fulfill({contentType:'text/html',body:html}));
 try{await page.goto(origin+'/__opening-balances?scenario='+scenario);await page.getByRole('button',{name:'Xem nhóm Nhóm thực hành',exact:true}).click();
  if(scenario==='readonly'){await expect(page.getByRole('button',{name:'Quản lý số dư đầu kỳ',exact:true})).toHaveCount(0);}
  else{await page.getByRole('button',{name:'Quản lý số dư đầu kỳ',exact:true}).click();const d=page.getByRole('dialog',{name:'Số dư đầu kỳ · Nhóm thực hành',exact:true});
   if(scenario==='missing'){await d.getByRole('combobox',{name:'Tìm học kỳ',exact:true}).click();await d.getByRole('option').filter({hasText:'Kỳ cần bổ sung'}).click();await expect(d.getByText(/Đang chọn:/)).toContainText('Chưa nhập');}
   else await d.getByRole('button',{name:/Kỳ thực hành ·/}).click();
   const money=d.getByRole('textbox',{name:'Số dư đầu kỳ (VND)',exact:true}),save=d.getByRole('button',{name:'Lưu số dư đầu kỳ',exact:true});
   if(scenario==='locked'){await expect(save).toBeDisabled();await expect(money).toBeDisabled();await expect(d).toContainText('Có đợt đã gửi PP kiểm tra');}
   else{await money.fill(scenario==='missing'?'0':'-20,123456789012');await expect(d.getByRole('combobox',{name:'Tìm học kỳ',exact:true})).toBeDisabled();await save.click();
    if(scenario==='stale'){await expect(d).toContainText('Số dư đã thay đổi');await expect(save).toBeDisabled();await expect(money).toHaveValue('-20,123456789012');await d.getByRole('button',{name:'Đọc lại để đối chiếu',exact:true}).click();await expect(d.getByText(/Đang chọn:/)).toContainText('700');await expect(money).toHaveValue('-20,123456789012');await expect(save).toBeEnabled();}
    else if(scenario==='lost'){await d.getByRole('button',{name:'Kiểm tra kết quả lưu',exact:true}).click();await expect(d).toContainText('Số dư đang lưu: -20,123456789012 VND');await expect(save).toBeDisabled();}
    else{await expect(d).toHaveCount(0);await expect(page.getByRole('status')).toContainText('Đã lưu số dư đầu kỳ');await page.getByRole('button',{name:'Xem nhóm Nhóm thực hành',exact:true}).click();if(scenario==='edit')await expect(page.getByRole('dialog')).toContainText('-20,123456789012 VND');}
   }
  }
  const calls=await page.evaluate(()=>window.__balances.calls),puts=calls.filter(c=>c.method==='PUT');assert.equal(puts.length,['locked','readonly'].includes(scenario)?0:1);if(puts.length){assert.deepEqual(Object.keys(puts[0].command),['amount']);assert.equal(puts[0].tag,'"balance-1"');assert.equal(puts[0].command.amount,scenario==='missing'?'0':'-20.123456789012');}assert.deepEqual(errors,[]);passed++;console.log('OPENING BALANCE STUB PASS '+scenario+' '+width);
 }catch(e){console.error(JSON.stringify({scenario,width,errors,body:(await page.locator('body').innerText()).slice(0,3500)}));throw e;}finally{await context.close();}
}console.log(JSON.stringify({passed,boundary:'React page/API-client STUB',database:'NONE'}));}finally{await browser.close();}
