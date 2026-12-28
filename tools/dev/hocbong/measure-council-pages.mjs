// Synthetic objects only. Run with node --expose-gc from the repository root.
import assert from 'node:assert/strict';
import {retainChanges} from '../../../frontend/src/features/hocbong/hooks/listPerformance.ts';

if(!global.gc)throw new Error('Run with --expose-gc');
function sample(prune,pages){
  global.gc();
  const heap=process.memoryUsage().heapUsed;
  const seen=new Map(), edits=[{resultId:'1'}];
  for(let page=0;page<pages;page++){
    const rows=Array.from({length:20},(_,index)=>{
      const resultId=String(page*20+index);
      return {resultId,autoResult:{studentName:'SYN '+resultId,groupId:'1',automaticAmount:'5000000'}};
    });
    for(const row of rows)seen.set(row.resultId,row);
    if(prune)retainChanges(seen,edits,rows);
  }
  global.gc();
  const bytes=process.memoryUsage().heapUsed-heap;
  assert.equal(seen.size,prune?21:pages*20);
  assert.equal(seen.get('1').autoResult.studentName,'SYN 1');
  return bytes;
}
for(const pages of [50,500,1500]){
  for(const prune of [false,true]){
    sample(prune,pages);
    const bytes=Array.from({length:5},()=>sample(prune,pages)).sort((a,b)=>a-b);
    console.log({pages,retained:prune?21:pages*20,medianHeapDelta:bytes[2]});
  }
}
