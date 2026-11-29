import test from 'node:test';import assert from 'node:assert/strict';
import * as hardcopy from '../src/features/mghp/review/hard-copy-model.mjs';
const policy={policyCode:'M2',ruleVerificationStatus:'da_doi_chieu_nguon',effectiveFrom:'2026-01-01',criteria:[{id:'old',name:'Điều kiện đã chuyển V1',required:true}],documentGroups:[{minimumRequired:1,documents:[{id:'r',hardCopyRequired:true}]}]};
const docs=[{id:'d',submissionId:'s',requirementId:'r',checks:['form','content','validity','subject'].map(kind=>({kind,result:'pass'})).concat([{kind:'hard_copy',result:'received'}])}];
const term={verificationStatus:'verified',startDate:'2026-09-01',endDate:'2027-01-31'},process={verificationStatus:'verified',actualStart:'2026-09-01'};
const view={applicationId:'a',submissionId:'s',policyVersionId:'p',definitionVersion:'v1',items:[{key:'M2.1'},{key:'M2.2'}],checkedKeys:['M2.1','M2.2'],status:'approved'};
const form={applicationId:'a',submissionId:'s',policyVersionId:'p',criteria:[],evidence:[{documentId:'d',criterionId:null,result:'dat',from:'2026-09-01',to:'2027-01-31'}],eligiblePeriods:[{from:'2026-09-01',to:'2027-01-31',evidence:'Căn cứ thật'}],timeEvidence:'Căn cứ thật'};
test('application V2 consumes approved V1 without repeating policy criteria',()=>{
 assert.deepEqual(hardcopy.reviewReadiness(form,policy,docs,term,process,view),[]);
 assert.ok(hardcopy.reviewReadiness(form,policy,docs,term,process,null).some(s=>s.includes('V1')));
 assert.ok(hardcopy.reviewReadiness(form,policy,docs,term,process,{...view,submissionId:'other'}).some(s=>s.includes('V1')));
});
test('reusing V1 cannot bypass paper checks or extend beyond the proven interval',()=>{
 assert.ok(hardcopy.reviewReadiness(form,policy,[{...docs[0],checks:[]}],term,process,view).length>0);
 assert.ok(hardcopy.reviewReadiness({...form,eligiblePeriods:[{from:'2026-09-01',to:'2027-02-28',evidence:'Sai khoảng'}]},policy,docs,term,process,view).length>0);
});
test('entering paper dates creates common time evidence and never passes criteria',()=>{
 const start={...form,evidence:[],criteria:[]};const changed=hardcopy.changeCommonPaperDates(start,'d','2026-09-01','2026-10-31');
 assert.deepEqual(changed.criteria,[]);assert.deepEqual(changed.evidence,[{documentId:'d',criterionId:null,from:'2026-09-01',to:'2026-10-31',result:'dat',reason:null}]);
 assert.deepEqual(hardcopy.changeCommonPaperDates(changed,'d','','').evidence,[]);
});
