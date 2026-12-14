// Desktop form geometry and related rule behavior; HTTP STUB only, no DB writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
import {createInterface} from 'node:readline/promises';
process.env.CTSV_FRONTEND_ORIGIN??='https://127.0.0.1:5173';
const {fixture,cases}=await import('./hocbong-rules.mjs');
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0;
const checks=[['HBRULEVIEW-B01-inline-thresholds-and-side-by-side-options',async t=>{
 await t.inherit();
 const region=t.page.getByRole('region',{name:'Soạn phiên quy tắc',exact:true});
 assert((await region.getByRole('textbox',{name:'Số quyết định',exact:true}).boundingBox()).width<=280);
 for(const name of ['effectiveFrom','effectiveTo'])assert((await region.locator('input[name='+name+']').boundingBox()).width<=180);
 const create=await region.getByRole('button',{name:'Tạo phiên mới',exact:true}).boundingBox();assert(create.width<(await region.boundingBox()).width/2,'Create action must fit its content');
 for(const label of ['Điểm trung bình học bổng tối thiểu','Điểm rèn luyện tối thiểu','Điểm tổng kết học phần tối thiểu']){
  const check=t.page.getByRole('checkbox',{name:label,exact:true}),input=t.page.getByRole('textbox',{name:'Ngưỡng '+label.toLocaleLowerCase('vi'),exact:true});
  const a=await check.boundingBox(),b=await input.boundingBox();assert(Math.abs(a.y+a.height/2-b.y-b.height/2)<4,label+' must share a row with its threshold: '+JSON.stringify({check:a,input:b,label:await check.evaluate(e=>({display:getComputedStyle(e.parentElement).display,classes:e.parentElement.className,row:e.parentElement.parentElement.className,grid:getComputedStyle(e.parentElement.parentElement).gridTemplateColumns,html:e.parentElement.outerHTML}))}));assert(b.x>a.x+a.width);
  assert(b.width<=110,label+' threshold must stay compact');const value=await input.inputValue();await check.uncheck();await expect(input).toBeDisabled();await check.check();await expect(input).toBeEnabled();await expect(input).toHaveValue(value);
 }
 const g=await t.page.getByRole('checkbox',{name:'Điều kiện tốt nghiệp',exact:true}).boundingBox(),p=await t.page.getByRole('checkbox',{name:'Điều kiện loại CTĐT',exact:true}).boundingBox();assert(Math.abs(g.y-p.y)<4&&p.x>g.x,'Optional conditions must share a row');
 assert.equal(t.state.posts.length,0);assert.equal(t.state.puts.length,0);
}],['HBRULEVIEW-B02-threshold-validation-keeps-linked-error-and-focus',async t=>{
 await t.inherit();const input=t.page.getByRole('textbox',{name:'Ngưỡng điểm trung bình học bổng tối thiểu',exact:true});await input.fill('không hợp lệ');await t.page.getByRole('button',{name:'Tạo phiên mới',exact:true}).click();await expect(input).toHaveAttribute('aria-invalid','true');await expect(input).toBeFocused();const error=t.page.getByRole('alert');await expect(error).toContainText('Nhập số thập phân hợp lệ');assert.equal(await input.getAttribute('aria-describedby'),await error.getAttribute('id'));const box=await error.boundingBox();assert(box.y>=0&&box.y+box.height<=950);assert.equal(t.state.posts.length,0);
}],...Object.entries(cases).filter(([name])=>['create-readback','edit-readback','unknown-post-no-duplicate','parent-lock-after-open','student-denied'].includes(name))];
try{for(const [id,work]of checks){
 if(process.argv[2]&&!id.includes(process.argv[2]))continue;
 const t=await fixture(browser);
 for(;;){try{await work(t);assert.deepEqual(t.state.pageErrors,[]);console.log(id+' PASS desktop/HTTP STUB');passed++;await t.context.close();break;}catch(e){console.error(id+' FAIL '+e.message);console.error((await t.page.locator('body').ariaSnapshot()).slice(-4500));const input=createInterface({input:process.stdin,output:process.stdout});const line=await input.question('Rule layout retained context: retry or stop\n');input.close();if(line!=='retry')throw e;}}
}console.log('Rule layout '+passed+' PASS desktop/HTTP STUB; no REAL/DB claim');}finally{await browser.close();}
