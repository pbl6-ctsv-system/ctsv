// Run with node --expose-gc. Keep fixture creation outside the timed section.
import assert from 'node:assert/strict';
import {performance} from 'node:perf_hooks';
import * as council from '../../../frontend/src/features/hocbong/api/council-draft.mjs';

for (const n of [1000,10000,30000]) {
  const ids=Array.from({length:n},(_,i)=>String(9007199254740993n+BigInt(i)));
  const rows=ids.slice(-20).map(resultId=>({resultId,decision:'KHONG_CAP',autoResult:{automaticAmount:'100'}}));
  const selection={mode:'explicit',resultIds:ids};
  const edits=ids.map(resultId=>({resultId,finalAmount:'0',reason:'SYN'}));
  for (const count of [1,10,30]) {
    const samples=[];
    for(let trial=0;trial<6;trial++){
      global.gc?.();
      const before=process.memoryUsage().heapUsed;
      const start=performance.now();
      const decide=council.indexDecisions?.(selection,edits,[]) ??
        (row=>council.rowDecision(row,selection,edits));
      let results;
      for(let pass=0;pass<count;pass++)results=rows.map(decide);
      const ms=performance.now()-start;
      const heapDelta=process.memoryUsage().heapUsed-before;
      assert.ok(results.every(row=>row.finalAmount==='0' && row.decision==='CAP'));
      if(trial)samples.push({ms,heapDelta});
    }
    samples.sort((a,b)=>a.ms-b.ms);
    console.log(JSON.stringify({n,count,medianMs:+samples[2].ms.toFixed(3),heapDelta:samples[2].heapDelta}));
  }
}
