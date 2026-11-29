import test from 'node:test';import assert from 'node:assert/strict';
import {checklistSourceKey,checklistReady,checklistRequest,pendingChecklistKeys} from '../src/features/mghp/intake/checklist-model.mjs';
const view={applicationId:'1',submissionId:'11',policyVersionId:'3',policyCode:'M2',definitionVersion:'v1',items:[{key:'M2.1',label:'A'},{key:'M2.2',label:'B'}],checkedKeys:[]};
test('checklist is source-bound and does not depend on the selected PDF',()=>{
 assert.equal(checklistSourceKey(view),checklistSourceKey({...view,selectedPdfId:'99'}));
 assert.notEqual(checklistSourceKey(view),checklistSourceKey({...view,submissionId:'12'}));
 assert.notEqual(checklistSourceKey(view),checklistSourceKey({...view,applicationId:'2'}));
});
test('an incomplete or empty checklist cannot approve the dossier',()=>{
 assert.equal(checklistReady(null),false);assert.equal(checklistReady({...view,items:[]}),false);
 assert.deepEqual(pendingChecklistKeys({...view,checkedKeys:['M2.1']}),['M2.2']);
 assert.equal(checklistReady({...view,checkedKeys:['M2.1']}),false);
 assert.equal(checklistReady({...view,checkedKeys:['M2.2','M2.1']}),true);
 assert.equal(checklistReady({...view,checkedKeys:['M2.1','M2.1']}),false);
});
test('save payload contains the source and only checked catalog keys',()=>{
 assert.deepEqual(checklistRequest(view,['M2.2','M2.1']),{submissionId:'11',policyVersionId:'3',definitionVersion:'v1',checkedKeys:['M2.1','M2.2']});
 assert.throws(()=>checklistRequest(view,['M1.1']));assert.throws(()=>checklistRequest(view,['M2.1','M2.1']));
 assert.throws(()=>checklistRequest({...view,submissionId:null},[]));
});
