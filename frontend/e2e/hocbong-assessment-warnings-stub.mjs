// Real React components and production CSS, API-client STUB. No DB, screenshots or business writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html=`<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><body><div id="root"></div><script type="module">
import React from '/node_modules/.vite/deps/react.js';import ReactDOM from '/node_modules/.vite/deps/react-dom_client.js';
import '/src/shared/styles/tokens.css';import workspace from '/src/features/hocbong/HocBongWorkspace.module.css';
import {RunResults} from '/src/features/hocbong/components/RunResults.tsx';import {HoiDong,newCouncilMemory} from '/src/features/hocbong/components/HoiDong.tsx';import {HocBongPermissions} from '/src/features/hocbong/access/HocBongPermissions.ts';
import {round} from '/tests/fixtures/hocbong-grouped.mjs';import {rev,run,result,summary,detail} from '/tests/fixtures/hocbong-runs.mjs';
const rows=Array.from({length:24},(_,n)=>({...result,id:String(100+n),studentId:String(1000+n),studentNumber:'SYN-W'+n,studentName:'Sinh viên '+n,needsReview:[0,21,22,23].includes(n),reviewReasons:n===0?['MISSING_COURSE_GRADES']:n===21?['NULL_COURSE_GRADE']:n===22?['MISSING_CONDUCT_SCORE','MISSING_COURSE_GRADES']:n===23?['MISSING_ACADEMIC','MISSING_COURSE_GRADES']:[],...(n===21?{status:'KHONG_DAT',academicAverage:'6',level:null,multiplier:null,automaticAmount:null,displayOrder:null}:n>=22?{status:'KHONG_XET',reason:n===22?'Không xét: chưa có điểm rèn luyện':'Không xét: thiếu bản ghi học vụ trong kỳ',academicAverage:n===22?'9':null,conductScore:null,level:null,multiplier:null,automaticAmount:null,displayOrder:null}:{displayOrder:n+1})}));
const group={...summary,studentCount:24,eligibleCount:21,failedCount:1,notAssessedCount:2,selectedCount:21};
const view=new URL(location.href).searchParams.get('view'),state=window.__warnings={calls:[]};
const client={accountId:()=> '81',sessionGeneration:()=>1,onSessionEnded:()=>()=>{},request:async(path,options={})=>{
 state.calls.push({path,method:options.method??'GET'});const url=new URL(path,location.origin);let body,etag='"'+rev+'"';
 if(url.pathname==='/api/xac-thuc/toi')body={accountId:'81'};
 else if(url.pathname.endsWith('/hoi-dong/xem-truoc'))body={runId:run.id,resultHash:rev,sourceExportId:null,eligibleCount:21,grantedCount:0,totalAmount:'0',groups:[{...group,selectedCount:0,totalAmount:'0',remaining:group.budget}],affectedAdjustmentResultIds:[]};
 else if(url.pathname.endsWith('/hoi-dong')){body={runId:run.id,resultHash:rev,current:null,councilEtag:'"hb-council-'+run.id+'-0-'+rev+'"',canSave:true,blockingReasons:[],allowedActions:['council.save','council.preview']};etag=body.councilEtag;}
 else if(url.pathname.endsWith('/ket-qua')){let selected=rows.filter(r=>(!url.searchParams.get('status')||r.status===url.searchParams.get('status'))&&(!url.searchParams.has('needsReview')||r.needsReview)&&(!url.searchParams.get('q')||r.studentName.includes(url.searchParams.get('q'))));const p=Number(url.searchParams.get('page')??0);body={runId:run.id,resultHash:rev,groups:[group],items:selected.slice(p*20,p*20+20),page:p,size:20,totalElements:selected.length};}
 else if(url.pathname.includes('/ket-qua/')){const r=rows.find(r=>url.pathname.endsWith('/'+r.id)),missing=r.id==='123',noConduct=r.id==='122';const academic={version:'ACADEMIC_WARNINGS_1',profileStatus:'PRESENT',assignedProgrammeId:r.programmeId,academicRows:missing?[]:[{id:'51',programmeId:r.programmeId,academicAverage:r.academicAverage,conductRaw:noConduct?null:r.conductScore,graduationEligible:true}],issues:r.reviewReasons,missingCourseRows:r.id==='121'?[{id:'88',code:'SYN-HP',name:'Học phần chưa có điểm'}]:[]};body={...detail,result:r,conditions:r.status==='KHONG_XET'?[]:[...detail.conditions,{ma:'COURSE_FINAL_GRADE_MIN',thucTe:null,nguong:'5',ketQua:'CANH_BAO'}],classification:r.status==='DAT'?detail.classification:[],amountBasis:r.status==='DAT'?detail.amountBasis:null,sourceBasis:{...detail.sourceBasis,academicId:missing?null:'51',academic}};}
 else if(url.pathname.endsWith('/lan-xet/'+run.id))body={...run,context:{...run.context,pipelineVersion:'KKHT-GROUPS-FULL-5'}};
 else throw new Error('Unexpected harness request '+path);
 return Response.json(body,{headers:{ETag:etag}});
}};
const common={client,roundId:round.id,runId:run.id,onForbidden:()=>{},onBack:()=>{}};
const component=view==='council'?React.createElement(HoiDong,{...common,semesterId:'1',memory:newCouncilMemory(),onWorkflowChanged:()=>{}}):React.createElement(RunResults,common);
ReactDOM.createRoot(document.getElementById('root')).render(React.createElement(HocBongPermissions.Provider,{value:['hocbong.kkht.round.read','hocbong.kkht.decision.manage']},React.createElement('div',{className:workspace.workspace+' '+workspace.viewport},React.createElement('div',{className:workspace.canvas},component))));
</script></body></html>`;
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
try{for(const width of [1440,390])for(const view of ['results','council']){
 const context=await browser.newContext({viewport:{width,height:950}}),page=await context.newPage(),errors=[];page.setDefaultTimeout(12000);page.on('pageerror',e=>errors.push(e.message));await page.route('**/__academic-warnings*',r=>r.fulfill({contentType:'text/html',body:html}));
 try{await page.goto(origin+'/__academic-warnings?view='+view);
  const warned=page.getByRole('row').filter({hasText:'SYN-W0'});await expect(warned).toBeVisible();await expect(warned).toHaveAttribute('data-hb-needs-review','true');
  const colour=await warned.evaluate(e=>getComputedStyle(e).backgroundColor);assert.equal(colour,'rgb(255, 243, 217)');
  const flag=warned.getByRole('button',{name:'Xem cảnh báo và căn cứ SYN-W0',exact:true});await expect(flag).toHaveAttribute('title',/chủ động mở Căn cứ/);await flag.focus();
  const sticky=warned.locator('[data-hb-sticky=id]');if(width>1100)assert.equal(await sticky.evaluate(e=>getComputedStyle(e).backgroundColor),await warned.evaluate(e=>getComputedStyle(e).backgroundColor));
  await flag.click();const dialog=page.getByRole('dialog');await expect(dialog).toContainText('Chưa có bản ghi điểm học phần trong kỳ');await expect(dialog).toContainText('Chưa đủ dữ liệu môn — cần xem xét');await dialog.getByRole('button',{name:'Đóng',exact:true}).click();
  if(view==='results'){
   await expect(page.getByRole('combobox',{name:'Trạng thái kết quả'}).locator('option[value="DAT"]')).toHaveText('Đủ điều kiện');await expect(page.getByRole('combobox',{name:'Trạng thái kết quả'}).locator('option[value="KHONG_DAT"]')).toHaveText('Không đạt');
   await page.getByRole('button',{name:'Cần xem xét',exact:true}).click();await expect(page.getByText('4 sinh viên trong danh sách đang xem',{exact:true})).toBeVisible();
   await page.getByRole('checkbox',{name:'Chỉ xem sinh viên Không xét',exact:true}).check();await expect(page.getByText('2 sinh viên trong danh sách đang xem',{exact:true})).toBeVisible();
   await page.getByRole('button',{name:'Xem cảnh báo và căn cứ SYN-W22',exact:true}).click();await expect(page.getByRole('dialog')).toContainText('Chưa có điểm rèn luyện');await page.getByRole('dialog').getByRole('button',{name:'Đóng',exact:true}).click();
   await page.getByRole('combobox',{name:'Trạng thái kết quả'}).selectOption('KHONG_DAT');await expect(page.getByText('1 sinh viên trong danh sách đang xem',{exact:true})).toBeVisible();await expect(page.getByRole('row').filter({hasText:'SYN-W21'})).toContainText('Không đạt');
   await page.getByRole('combobox',{name:'Trạng thái kết quả'}).selectOption('DAT');await expect(page.getByText('1 sinh viên trong danh sách đang xem',{exact:true})).toBeVisible();await expect(page.getByRole('checkbox',{name:'Chỉ xem sinh viên Không xét'})).not.toBeChecked();
   const calls=await page.evaluate(()=>window.__warnings.calls);assert(calls.some(c=>c.path.includes('needsReview=true')&&c.path.includes('status=KHONG_DAT')));
  }
  assert((await page.evaluate(()=>window.__warnings.calls)).every(c=>c.method==='GET'||c.path.endsWith('/hoi-dong/xem-truoc')));assert.deepEqual(errors,[]);passed++;console.log('ACADEMIC WARNINGS COMPONENT STUB PASS '+view+' '+width);
 }catch(e){console.error(JSON.stringify({view,width,errors,body:(await page.locator('body').innerText()).slice(0,2500)}));throw e;}finally{await context.close();}
}console.log(JSON.stringify({passed,boundary:'React/API-client STUB with production CSS',database:'NONE'}));}finally{await browser.close();}
