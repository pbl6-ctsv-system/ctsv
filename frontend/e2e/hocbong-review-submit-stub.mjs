// Real ReviewSubmit/React/native dialog; API-client STUB. No backend, DB or writes.
import {chromium,expect} from '@playwright/test';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5188';
const html='<!doctype html><html lang="vi"><meta charset="utf-8"><body><div id="root"></div><script type="module" src="/e2e/hocbong-council-pdf-harness.tsx"></script></body></html>';
const browser=await chromium.launch({channel:'chrome',headless:true});let passed=0,failed=0;
try{
 for(const mode of ['submit-valid','submit-error','submit-empty','submit-send','submit-storage-failed','submit-preview-tall']){
  const context=await browser.newContext({viewport:{width:mode==='submit-preview-tall'?390:1440,height:520}}),page=await context.newPage(),errors=[];
  page.setDefaultTimeout(7000);page.on('pageerror',e=>errors.push(e.message));
  await page.route('**/__review-submit*',r=>r.fulfill({contentType:'text/html',body:html}));
  try{
   await page.goto(origin+'/__review-submit?mode='+mode);
   await page.getByRole('button',{name:'Mở biên bản',exact:true}).click();
   const d=page.getByRole('dialog',{name:'Gửi Phó phòng kiểm tra',exact:true});
   const send=d.getByRole('button',{name:'Xác nhận gửi kiểm tra',exact:true});
   const missing=d.getByText('Tải biên bản tại “Biên bản phiên” trước khi gửi kiểm tra.',{exact:true});
   if(mode==='submit-empty'){
    await expect(missing).toBeVisible();await expect(send).toBeDisabled();await expect(d.getByRole('alert')).toHaveCount(0);
   }else{
    if(mode==='submit-error'){
     await expect(d.getByRole('alert')).toContainText('Phản hồi Học bổng không hợp lệ');
     await expect(missing).toHaveCount(0);await expect(send).toBeDisabled();
     assert.equal(await page.evaluate(()=>window.__councilPdf.calls.filter(c=>c.path.endsWith('/hoi-dong/phien/501')).length),0);
     await page.evaluate(()=>{window.__councilPdf.invalidContext=false;});
     await d.getByRole('button',{name:'Đối chiếu lại trước khi gửi',exact:true}).click();
    }
    await expect(d.getByLabel('Biên bản gửi kiểm tra')).toHaveValue('701');
    await expect(send).toBeEnabled();await expect(missing).toHaveCount(0);await expect(d.getByRole('alert')).toHaveCount(0);
    await expect(d.getByLabel('Biên bản gửi kiểm tra')).toContainText('SYN-current-two.pdf · Phiên PDF 2');
    if(mode==='submit-valid'||mode==='submit-preview-tall'){
     const button=d.getByRole('button',{name:'Xem biên bản trước khi gửi',exact:true});
     await button.click();const preview=page.getByRole('dialog',{name:'Biên bản Hội đồng · Phiên PDF 2',exact:true});
     await expect(preview).toBeVisible();await expect(d).not.toBeVisible();
     await expect(preview).toContainText('SYN-current-two.pdf');
     await expect(preview.getByRole('region',{name:'PDF đang xem'})).toHaveAttribute('aria-busy','false');
     const canvas=preview.locator('canvas[data-rendered-file="9002"]');await expect(canvas).toBeVisible();
     if(mode==='submit-preview-tall'){
      const area=await canvas.evaluateHandle(c=>{let s=c.parentElement;while(s&&getComputedStyle(s).overflowY!=='auto')s=s.parentElement;return s;});
      const scroll=area.asElement();await scroll.hover({position:{x:30,y:30}});await page.mouse.wheel(0,100000);
      await expect.poll(()=>scroll.evaluate(s=>s.scrollTop+s.clientHeight>=s.scrollHeight-2)).toBe(true);
      assert(await canvas.evaluate(c=>c.getBoundingClientRect().bottom<=c.closest('[role="region"]').getBoundingClientRect().bottom+1));
      await area.dispose();
     }
     const getCount=await page.evaluate(()=>window.__councilPdf.calls.length);
     const downloaded=page.waitForEvent('download');await preview.getByRole('button',{name:'Tải PDF đang xem',exact:true}).click();
     assert.equal((await downloaded).suggestedFilename(),'SYN-current-two.pdf');
     assert.equal(await page.evaluate(()=>window.__councilPdf.calls.length),getCount);
     await page.keyboard.press('Escape');await expect(d).toBeVisible();await expect(button).toBeFocused();
     await expect(d.getByLabel('Biên bản gửi kiểm tra')).toHaveValue('701');await expect(send).toBeEnabled();
     await button.click();await expect(preview).toBeVisible();await preview.getByRole('button',{name:'Đóng',exact:true}).click();await expect(d).toBeVisible();
    }
    if(mode==='submit-send'){
     await send.click();await expect.poll(()=>page.evaluate(()=>window.__councilPdf.sent)).toBe(1);await expect(d).toHaveCount(0);
     const posts=await page.evaluate(()=>window.__councilPdf.submissions);assert.equal(posts.length,1);
     const p=posts[0];assert.equal(p.body.documentId,'701');assert.equal(p.body.revisionId,'501');assert.equal(p.body.documentVersionId,'8002');
     assert.equal(p.etag,'"hb-review-context-'+'A'.repeat(43)+'"');assert.match(p.key,/^[a-f0-9-]{36}$/);
     assert.equal(p.pending.accountId,'a0860000-1213-4000-8000-000000000081');assert.equal(p.pending.key,p.key);
     assert.deepEqual(p.pending.input,p.body);assert.equal('accountId' in p.body,false);
     assert.equal(await page.evaluate(()=>sessionStorage.getItem('hocbong:review:1:a0860000-1213-4000-8000-000000000081')),null);
    }
    if(mode==='submit-storage-failed'){
     await page.evaluate(()=>{Storage.prototype.setItem=function(){throw new DOMException('Synthetic blocked storage','QuotaExceededError');};});
     await send.click();await expect(d.getByRole('alert')).toContainText('Không lưu được thông tin phục hồi trong phiên');
     assert.equal(await page.evaluate(()=>window.__councilPdf.submissions.length),0);
    }
   }
   assert.deepEqual(errors,[]);
   if(mode!=='submit-send')assert((await page.evaluate(()=>window.__councilPdf.calls)).every(c=>c.method==='GET'),'preview/rechecking/storage failure must not submit');
   passed++;console.log('REVIEW SUBMIT PASS '+mode);
  }catch(e){failed++;console.error('REVIEW SUBMIT FAIL '+mode+': '+e.message);console.error((await page.locator('body').innerText()).slice(-1500));}
  finally{await context.close();}
 }
}finally{await browser.close();}
console.log(JSON.stringify({passed,failed,real:'React/ReviewSubmit/dialog',stub:'API-client',database:'NONE'}));
if(failed)process.exitCode=1;
