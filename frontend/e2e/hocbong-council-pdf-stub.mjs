// Real component/native dialogs/PDF.js + API-client/storage STUB. No screenshots/DB.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createHash} from 'node:crypto';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html='<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><body><div id="root"></div><script type="module" src="/e2e/hocbong-council-pdf-harness.tsx"></script></body></html>';
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0,failed=0;
const parentName='Biên bản phiên Hội đồng 1';
const parent=page=>page.getByRole('dialog',{name:parentName,exact:true});
const preview=(page,n)=>page.getByRole('dialog',{name:'Biên bản Hội đồng · Phiên PDF '+n,exact:true});
async function ready(page,n,viewportRatio=0.2){
 const d=preview(page,n);await expect(d).toBeVisible();
 await expect(d.getByRole('region',{name:'PDF đang xem'})).toHaveAttribute('aria-busy','false');
 const canvas=d.locator('canvas[data-rendered-file="'+(9000+n)+'"]');await expect(canvas).toBeVisible();await expect(canvas).toBeInViewport({ratio:viewportRatio});
 assert(await canvas.evaluate(c=>{const pixels=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let dark=0;for(let i=0;i<pixels.length;i+=4)if(pixels[i]<150&&pixels[i+1]<150&&pixels[i+2]<150&&pixels[i+3]>0)dark++;return dark>100;}),'PDF must contain rendered text');
 return d;
}
async function openHistory(page){
 const p=parent(page);await p.getByRole('button',{name:'Lịch sử PDF',exact:true}).click();
 await expect(p.getByRole('region',{name:'Lịch sử PDF',exact:true})).toContainText('Phiên PDF 1');return p;
}
async function select(page,n){const p=await openHistory(page);await p.getByRole('button',{name:'Xem PDF phiên '+n,exact:true}).click();return ready(page,n);}
async function download(page,d,n){
 const before=await page.evaluate(()=>window.__councilPdf.calls.length),expected=await page.evaluate(n=>{const f=window.__councilPdf.files[n-1];return {fileName:f.fileName,sha256:f.sha256};},n);
 const pending=page.waitForEvent('download');await d.getByRole('button',{name:'Tải PDF đang xem',exact:true}).click();
 const result=await pending;assert.equal(result.suggestedFilename(),expected.fileName);
 const stream=await result.createReadStream(),chunks=[];for await(const chunk of stream)chunks.push(chunk);
 assert.equal(createHash('sha256').update(Buffer.concat(chunks)).digest('hex'),expected.sha256);
 assert.equal(await page.evaluate(()=>window.__councilPdf.calls.length),before,'download must reuse viewed bytes');
}
async function longScroll(page){
 await parent(page).getByRole('button',{name:'Xem PDF',exact:true}).click();const d=await ready(page,2,0.05),canvas=d.locator('canvas');
 const area=await canvas.evaluateHandle(c=>{let s=c.parentElement;while(s&&getComputedStyle(s).overflowY!=='auto')s=s.parentElement;return s;});
 const scroll=area.asElement();
 for(let n=0;n<2;n++){
  const box=await scroll.evaluate(s=>{const r=s.getBoundingClientRect(),b=s.closest('[role="region"]').getBoundingClientRect();return {bottom:r.bottom,bodyBottom:b.bottom,height:s.clientHeight,scrollHeight:s.scrollHeight};});
  assert(box.scrollHeight>box.height,'fixture must overflow');
  assert(box.bottom<=box.bodyBottom+1,'PDF scroll viewport is clipped by modal: '+JSON.stringify(box));
  await scroll.hover({position:{x:60,y:30}});await page.mouse.wheel(0,100000);
  await expect.poll(()=>scroll.evaluate(s=>s.scrollTop+s.clientHeight>=s.scrollHeight-2)).toBe(true);
  const bottom=await canvas.evaluate(c=>({page:c.getBoundingClientRect().bottom,body:c.closest('[role="region"]').getBoundingClientRect().bottom}));
  assert(bottom.page<=bottom.body+1,'bottom of page must be reachable by mouse wheel');
  if(n===0){await d.getByRole('button',{name:'Phóng to PDF',exact:true}).click();await expect(d.getByRole('region',{name:'PDF đang xem'})).toHaveAttribute('aria-busy','false');}
 }
 await area.dispose();
}
const cases=[
 ['current-modal','ok',1440,async page=>{
  const p=parent(page);await p.getByRole('button',{name:'Xem PDF',exact:true}).click();const d=await ready(page,2);
  await expect(p).not.toBeVisible();await expect(d).toContainText('SYN-current-two.pdf');await download(page,d,2);
  await d.getByRole('button',{name:'Đóng',exact:true}).click();await expect(p).toBeVisible();
  await expect(p.getByRole('button',{name:'Xem PDF',exact:true})).toBeFocused();
 }],
 ['history-modal','ok',1440,async page=>{
  const d=await select(page,1);await expect(d).toContainText('SYN-historical-one.pdf');await download(page,d,1);
  await page.keyboard.press('Escape');await expect(parent(page)).toBeVisible();
  await expect(parent(page).getByRole('button',{name:'Xem PDF phiên 1',exact:true})).toBeFocused();
  await expect(parent(page).getByRole('region',{name:'Lịch sử PDF',exact:true})).toBeVisible();
 }],
 ['repeat-versions','ok',1440,async page=>{
  for(const n of [1,2,1,2]){const d=await select(page,n);await expect(d).toContainText(n===1?'SYN-historical-one.pdf':'SYN-current-two.pdf');await d.getByRole('button',{name:'Đóng',exact:true}).click();}
  const calls=await page.evaluate(()=>window.__councilPdf.calls.filter(c=>c.path.endsWith('/noi-dung')).map(c=>c.path.split('/').at(-2)));
  assert.deepEqual(calls,['9001','9002','9001','9002']);
 }],
 ['draft-retained','ok',1440,async page=>{
  const p=parent(page),input=p.getByLabel('Chọn biên bản PDF (tối đa 10 MB)',{exact:true});
  await input.setInputFiles({name:'SYN-pending.pdf',mimeType:'application/pdf',buffer:Buffer.from('%PDF-1.4\nSYN pending only')});
  await p.getByRole('button',{name:'Xem PDF',exact:true}).click();const d=await ready(page,2);
  await d.getByRole('button',{name:'Đóng',exact:true}).click();
  assert.equal(await input.evaluate(e=>e.files[0].name),'SYN-pending.pdf');
  await expect(p.getByRole('button',{name:'Tải và gắn biên bản',exact:true})).toBeEnabled();
 }],
 ['error-retry','error',1440,async page=>{
  await parent(page).getByRole('button',{name:'Xem PDF',exact:true}).click();const d=preview(page,2);
  await expect(d.getByRole('alert')).toBeVisible();assert.equal(await d.locator('canvas:visible').count(),0);
  await page.evaluate(()=>{window.__councilPdf.fail=false;});
  await d.getByRole('button',{name:'Thử mở lại PDF',exact:true}).click();await ready(page,2);
 }],
 ['close-loading','delay',1440,async page=>{
  const p=await openHistory(page);await p.getByRole('button',{name:'Xem PDF phiên 1',exact:true}).click();
  await expect(preview(page,1)).toBeVisible();await preview(page,1).getByRole('button',{name:'Đóng',exact:true}).click();
  await p.getByRole('button',{name:'Xem PDF phiên 2',exact:true}).click();await ready(page,2);
  await page.waitForTimeout(650);await expect(preview(page,2)).toContainText('SYN-current-two.pdf');
  assert.equal(await preview(page,2).locator('canvas[data-rendered-file="9001"]:visible').count(),0);
 }],
 ['readonly','readonly',1440,async page=>{
  await expect(parent(page).getByRole('button',{name:'Thay PDF',exact:true})).toHaveCount(0);await select(page,1);
 }],
 ['scroll-return','ok',1440,async page=>{
  const p=await openHistory(page),button=p.getByRole('button',{name:'Xem PDF phiên 1',exact:true});
  await p.getByRole('region',{name:'Nội dung hộp thoại',exact:true}).evaluate(e=>{e.style.maxHeight='180px';e.style.gridAutoRows='min-content';});
  await button.scrollIntoViewIfNeeded();
  const body=p.getByRole('region',{name:'Nội dung hộp thoại',exact:true}),top=await body.evaluate(e=>e.scrollTop);assert(top>0,'fixture must scroll before opening PDF');
  await button.click();const d=await ready(page,1);await d.getByRole('button',{name:'Đóng',exact:true}).click();
  await expect(button).toBeFocused();await expect.poll(async()=>Math.abs((await body.evaluate(e=>e.scrollTop))-top)).toBeLessThan(2);
 }],
 ['keyboard-backdrop','ok',1440,async page=>{
  await parent(page).getByRole('button',{name:'Xem PDF',exact:true}).click();const d=await ready(page,2);
  for(let n=0;n<10;n++){await page.keyboard.press('Tab');assert(await d.evaluate(e=>e.contains(document.activeElement)),'focus must remain in preview');}
  await page.mouse.click(5,5);await expect(d).not.toBeVisible();await expect(parent(page)).toBeVisible();
 }],
 ['long-scroll','tall',1440,longScroll],
 ['mobile-long-scroll','tall',390,longScroll],
 ['short-long-scroll','tall',1440,longScroll],
 ['short-mobile-long-scroll','tall',390,longScroll],
 ['parent-focus','ok',1440,async page=>{
  await parent(page).getByRole('button',{name:'Xem PDF',exact:true}).click();const d=await ready(page,2);
  await d.getByRole('button',{name:'Đóng',exact:true}).click();
  await parent(page).getByRole('button',{name:'Đóng',exact:true}).click();
  await expect(page.getByRole('button',{name:'Mở biên bản',exact:true})).toBeFocused();
 }],
 ['legacy-default','legacy',1440,async page=>{
  const v=page.getByRole('region',{name:'PDF đang xem'});await expect(v).toHaveAttribute('aria-busy','false');
  await expect(page.getByText('SYN legacy default viewer',{exact:true})).toBeVisible();
  await page.getByRole('button',{name:'Trang PDF sau',exact:true}).click();
  await expect(v.locator('canvas[data-rendered-page="2"]')).toBeVisible();await download(page,v,2);
 }],
 ['integrity','corrupt',1440,async page=>{
  await parent(page).getByRole('button',{name:'Xem PDF',exact:true}).click();const d=preview(page,2);
  await expect(d.getByRole('alert')).toBeVisible();assert.equal(await d.locator('canvas:visible').count(),0);
 }],
 ['mobile-current','ok',390,async page=>{await parent(page).getByRole('button',{name:'Xem PDF',exact:true}).click();await ready(page,2);}],
 ['mobile-history','ok',390,async page=>{await select(page,1);}],
];
try{
 for(const [name,mode,width,work] of cases){
  if(process.argv[2]&&!process.argv[2].split(',').includes(name))continue;
  const context=await browser.newContext({viewport:{width,height:name==='scroll-return'||name.startsWith('short-')?520:850}}),page=await context.newPage(),errors=[];
  page.setDefaultTimeout(7000);page.on('pageerror',e=>errors.push(e.message));
  await page.route('**/__council-pdf-preview*',r=>r.fulfill({contentType:'text/html',body:html}));
  try{
   await page.goto(origin+'/__council-pdf-preview?mode='+mode);
   if(mode!=='legacy'){await page.getByRole('button',{name:'Mở biên bản',exact:true}).click();await expect(parent(page).getByRole('button',{name:'Xem PDF',exact:true})).toBeVisible();}await work(page);
   assert.deepEqual(errors,[]);assert.equal(await page.evaluate(()=>window.__councilPdf.closed),name==='parent-focus'?1:0);
   assert((await page.evaluate(()=>window.__councilPdf.calls)).every(c=>c.method==='GET'),'preview must not write');
   assert(await page.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
   passed++;console.log('COUNCIL PDF PASS '+name+' '+width);
  }catch(e){failed++;console.error('COUNCIL PDF FAIL '+name+': '+e.message);console.error(JSON.stringify({errors,body:(await page.locator('body').innerText()).slice(-1800)}));}
  finally{await context.close();}
 }
}finally{await browser.close();}
console.log(JSON.stringify({passed,failed,boundary:'React/native dialog/PDF.js REAL; API-client/storage STUB',database:'NONE'}));
if(failed)process.exitCode=1;
