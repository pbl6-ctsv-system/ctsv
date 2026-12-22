import test from 'node:test';
import assert from 'node:assert/strict';
import {exportQuery,selectionKey,restoreExport,restoreRoundSelection} from '../src/features/mghp/reports/application-export.mjs';
const choices={roundIds:['10','11'],policyCodes:['M1','M2'],states:['selected','approved_v1']};
test('all selections omit scope filters; subset is stable and keeps multi values',()=>{
 assert.equal(exportQuery(choices,choices).toString(),'');
 const q=exportQuery({...choices,roundIds:['11'],states:['approved_v1']},choices);
 assert.equal(q.get('roundIds'),'11');assert.equal(q.has('semesterIds'),false);assert.equal(q.get('states'),'approved_v1');assert.equal(q.has('policyCodes'),false);
});
test('export keeps preview filters and hash but never page or size',()=>{
 const q=exportQuery({...choices,roundIds:['10']},choices,{hash:'a'.repeat(64)});
 assert.equal(q.get('expectedDataHash'),'a'.repeat(64));assert.equal(q.has('page'),false);assert.equal(q.has('size'),false);
});
test('selection key ignores checkbox ordering and pagination survives refresh',()=>{
 assert.equal(selectionKey(choices),selectionKey({...choices,states:[...choices.states].reverse()}));
 const r=restoreExport('?tab=export&roundIds=11&policyCodes=M1&states=selected&listed=1&page=2');
 assert.deepEqual(r.filters.roundIds,['11']);assert.deepEqual(r.filters.states,['selected']);assert.equal(r.page,2);assert.equal(r.listed,true);
});
test('legacy semester URLs map to their rounds rather than silently selecting every round',()=>{
 const rounds=[{id:'10',semesterId:'1'},{id:'11',semesterId:'1'},{id:'12',semesterId:'2'}];
 assert.deepEqual(restoreRoundSelection(restoreExport('?semesterIds=1'),rounds),['10','11']);
 assert.deepEqual(restoreRoundSelection(restoreExport('?semesterIds=9'),rounds),[]);
 assert.deepEqual(restoreRoundSelection(restoreExport('?roundIds=11&semesterIds=2'),rounds),['11']);
});
