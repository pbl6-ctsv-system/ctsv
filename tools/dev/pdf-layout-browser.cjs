const assert=require('node:assert/strict');
// Native Chrome/scrollbars are required for this layout regression; headless can mask it.
async function sampleLayout(page,duration=2000){
 return page.evaluate(duration=>new Promise(resolve=>{
  const canvas=document.querySelector('canvas'),samples=[];let last='';const stop=performance.now()+duration;
  function tick(){const box=canvas.closest('section').getBoundingClientRect();
   const value=[box.width,box.height,canvas.hidden,canvas.width,canvas.height,canvas.dataset.renderedPage??''].join(':');
   if(last!==value){samples.push(value);last=value;}
   if(performance.now()<stop)requestAnimationFrame(tick);else resolve({changes:samples.length,samples,renderedFile:canvas.dataset.renderedFile,hidden:canvas.hidden});
  }tick();
 }),duration);
}
async function assertStable(page){
 await page.waitForFunction(()=>!!document.querySelector('canvas')?.dataset.renderedFile);
 // First paint may legitimately introduce a native scrollbar and one fit-to-width render.
 // Measure the idle window after that initial layout, not while the file is opening.
 await sampleLayout(page,500);
 const result=await sampleLayout(page);
 assert.equal(result.hidden,false,'PDF must remain visible while idle');
 assert(result.changes<=2,'Idle PDF layout must settle, observed '+result.changes+' geometry/visibility changes');
 return result;
}
module.exports={sampleLayout,assertStable};
