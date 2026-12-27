import test from 'node:test';
import assert from 'node:assert/strict';
import {readOverview} from '../src/features/hocbong/sponsorship/review/overview-api.ts';
import {STAGES} from '../src/features/hocbong/sponsorship/review/review-model.mjs';
const counts=(n=0)=>({...Object.fromEntries(Object.keys(STAGES).map(k=>[k,0])),ALL:n,CHUA_SO_DUYET:n});
const response=(year=null,notice=null)=>({noticeId:notice,academicYear:year,stageCounts:counts(3),scholarships:[{noticeId:notice??'1',stageCounts:counts(3)}]});
function fixture(body){const calls=[];return{calls,client:{request:async(path,options)=>{calls.push({path,options});return Response.json(body);}}};}
test('overview accepts year, scholarship and combined filters independently without loading dossiers',async()=>{
 for(const [notice,year] of [['',''],['1',''],['','2026-2027'],['1','2026-2027']]){
  const f=fixture(response(year||null,notice||null));const r=await readOverview(f.client,notice,year);
  assert.equal(r.stageCounts.ALL,3);assert.equal(f.calls.length,1);assert.match(f.calls[0].path,/\/so-duyet\/tong-quan/);
  const q=new URL(f.calls[0].path,'https://fixture.invalid').searchParams;assert.equal(q.get('noticeId'),notice||null);assert.equal(q.get('academicYear'),year||null);assert.equal('items' in r,false);
 }
});
test('overview validates aggregate, stage, per-scholarship totals and echoed filters',async()=>{
 const base=response();for(const bad of [{...base,noticeId:'2'},{...base,academicYear:'2026-2027'},{...base,stageCounts:{...counts(3),ALL:2}},{...base,stageCounts:{...counts(3),CAN_BO_SUNG:-1}},{...base,scholarships:[...base.scholarships,...base.scholarships]},{...base,scholarships:[{noticeId:'1',stageCounts:counts(2)}]}])await assert.rejects(()=>readOverview(fixture(bad).client,'',''));
});
test('overview invalid filters never issue HTTP and caller cancellation is forwarded',async()=>{
 const f=fixture(response());for(const [notice,year] of [['01',''],['0',''],['','2026-2028'],['','0000-0001']])await assert.rejects(()=>readOverview(f.client,notice,year));assert.equal(f.calls.length,0);
 const a=new AbortController();await readOverview(f.client,'','',a.signal);assert.equal(f.calls[0].options.signal,a.signal);
});
