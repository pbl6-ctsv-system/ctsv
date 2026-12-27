import assert from 'node:assert/strict';

export async function assertSponsoredHeaderSpacing(page){
 await page.locator(':is([data-hbtt-page],[data-hbtt-workflow-header]) > [data-hb-page-header]').filter({visible:true}).first().waitFor();
 const metrics=await page.evaluate(()=>{
  for(const root of document.querySelectorAll('[data-hbtt-page],[data-hbtt-workflow-header]')){
   const header=root.querySelector(':scope > [data-hb-page-header]');
   if(!header||!header.getBoundingClientRect().height)continue;
   let next=header.nextElementSibling;
   while(next&&(!next.getBoundingClientRect().height||getComputedStyle(next).display==='none'))next=next.nextElementSibling;
   if(next)return {gap:next.getBoundingClientRect().top-header.getBoundingClientRect().bottom,padding:parseFloat(getComputedStyle(header).paddingBottom)};
  }
  return null;
 });
 assert.ok(metrics,'Expected a visible sponsored heading and its content');
 assert.equal(metrics.padding,0,'Header padding must not accumulate with the page gap');
 assert.ok(metrics.gap>=15&&metrics.gap<=24,JSON.stringify(metrics));
}
