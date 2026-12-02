import test from 'node:test';
import assert from 'node:assert/strict';
import {exportQuery,selectionKey,restoreExport} from '../src/features/mghp/reports/application-export.mjs';
const choices={semesterIds:['1','2'],policyCodes:['M1','M2'],states:['selected','approved_v1']};
test('all selections omit scope filters; subset is stable and keeps multi values',()=>{
 assert.equal(exportQuery(choices,choices).toString(),'');
 const q=exportQuery({...choices,semesterIds:['2'],states:['approved_v1']},choices);
 assert.equal(q.get('semesterIds'),'2');assert.equal(q.get('states'),'approved_v1');assert.equal(q.has('policyCodes'),false);
});
test('export keeps preview filters and hash but never page or size',()=>{
 const q=exportQuery({...choices,semesterIds:['1']},choices,{hash:'a'.repeat(64)});
 assert.equal(q.get('expectedDataHash'),'a'.repeat(64));assert.equal(q.has('page'),false);assert.equal(q.has('size'),false);
});
test('selection key ignores checkbox ordering and pagination survives refresh',()=>{
 assert.equal(selectionKey(choices),selectionKey({...choices,states:[...choices.states].reverse()}));
 const r=restoreExport('?tab=export&semesterIds=2&policyCodes=M1&states=selected&listed=1&page=2');
 assert.deepEqual(r.filters.semesterIds,['2']);assert.deepEqual(r.filters.states,['selected']);assert.equal(r.page,2);assert.equal(r.listed,true);
});
