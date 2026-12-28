import test from 'node:test';
import assert from 'node:assert/strict';
import {scheduleSearch, retainChanges} from '../src/features/hocbong/hooks/listPerformance.ts';

test('HB-PERF-19 typing, composing and cancelling produce one settled search', t=>{
 t.mock.timers.enable({apis:['setTimeout']});
 const sent=[];
 const apply=q=>sent.push(q);
 const cancel=scheduleSearch('Ti','',false,apply);
 t.mock.timers.tick(150);
 cancel();
 scheduleSearch('Tie','',true,apply);
 t.mock.timers.tick(500);
 assert.deepEqual(sent,[]);
 scheduleSearch(' Tiến ','',false,apply);
 t.mock.timers.tick(299);
 assert.deepEqual(sent,[]);
 t.mock.timers.tick(1);
 assert.deepEqual(sent,['Tiến']);
 scheduleSearch('Tiến ','Tiến',false,apply);
 scheduleSearch('B','Tiến',false,apply)();
 t.mock.timers.tick(500);
 assert.deepEqual(sent,['Tiến']);
 scheduleSearch('','Tiến',false,apply);
 t.mock.timers.tick(300);
 assert.deepEqual(sent,['Tiến','']);
});

test('HB-PERF-20 keeps only changed originals across 500 pages and releases reverted rows',()=>{
 const seen=new Map();
 const changes=[{resultId:'3'}];
 for(let page=0;page<500;page++){
  const rows=Array.from({length:20},(_,i)=>({resultId:String(20*page+i)}));
  for(const r of rows)seen.set(r.resultId,r);
  retainChanges(seen,changes,rows);
  assert.ok(seen.size<=21);
 }
 assert.deepEqual(seen.get('3'),{resultId:'3'});
 retainChanges(seen,[],[]);
 assert.equal(seen.size,0);
});
