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
test('V2 no longer needs separate paper-check flags, but still validates any entered benefit interval',()=>{
 assert.deepEqual(hardcopy.reviewReadiness(form,policy,[{...docs[0],checks:[]}],term,process,view),[]);
 assert.deepEqual(hardcopy.reviewReadiness(form,policy,[{...docs[0],checks:[{kind:'subject',result:'needs_verification'}]}],term,process,view),[]);
 assert.deepEqual(hardcopy.reviewReadiness({...form,evidence:[]},policy,docs,term,process,view),[]);
 assert.deepEqual(hardcopy.reviewReadiness({...form,eligiblePeriods:[]},policy,docs,term,process,view),[]);
 assert.ok(hardcopy.reviewReadiness({...form,eligiblePeriods:[{from:'2026-09-01',to:'2027-02-28',evidence:'Sai khoảng'}]},policy,docs,term,process,view).length>0);
});
test('entering paper dates creates common time evidence and never passes criteria',()=>{
 const start={...form,evidence:[],criteria:[]};const changed=hardcopy.changeCommonPaperDates(start,'d','2026-09-01','2026-10-31');
 assert.deepEqual(changed.criteria,[]);assert.deepEqual(changed.evidence,[{documentId:'d',criterionId:null,from:'2026-09-01',to:'2026-10-31',result:'dat',reason:null}]);
 assert.deepEqual(hardcopy.changeCommonPaperDates(changed,'d','','').evidence,[{documentId:'d',criterionId:null,from:null,to:null,result:'dat',reason:null}]);
});
test('V2 can approve with no paper dates or benefit dates without inventing either',()=>{
 const value={...form,evidence:[],eligiblePeriods:[],timeEvidence:null};
 assert.deepEqual(hardcopy.reviewReadiness(value,policy,docs,term,process,view),[]);
 const content=hardcopy.prepareHardCopyEvidence(value,docs);
 assert.deepEqual(content.evidence,[{documentId:'d',criterionId:null,from:null,to:null,result:'dat',reason:null}]);
 assert.deepEqual(content.eligiblePeriods,[]);assert.equal(content.timeEvidence,null);
 assert.deepEqual(value.evidence,[]);
});
test('optional paper dates constrain an entered benefit period; unrelated or rejected papers never replace a requirement',()=>{
 const value={...form,evidence:[{...form.evidence[0],from:null,to:null}]};
 assert.deepEqual(hardcopy.reviewReadiness(value,policy,docs,term,process,view),[]);
 for(const evidence of [[{...value.evidence[0],to:'2026-12-01'}],[{...value.evidence[0],result:'khong_dat',reason:'Sai giấy'}]]){
  assert.ok(hardcopy.reviewReadiness({...value,evidence},policy,docs,term,process,view).length>0);
 }
 assert.ok(hardcopy.reviewReadiness({...value,eligiblePeriods:[]},policy,[{...docs[0],submissionId:'old'}],term,process,view).length>0);
 assert.ok(hardcopy.reviewReadiness(value,policy,[{...docs[0],expiresOn:'2026-12-01'}],term,process,view).length>0);
 assert.ok(hardcopy.reviewReadiness({...value,eligiblePeriods:[{from:'2026-09-01',to:'',evidence:'Đang nhập'}]},policy,docs,term,process,view).length>0);
});
test('clearing the two benefit dates returns to pending without creating an empty period',()=>{
 let value=hardcopy.changeBenefitDate(form,0,'from','');
 value=hardcopy.changeBenefitDate(value,0,'to','');
 assert.deepEqual(value.eligiblePeriods,[]);assert.equal(value.timeEvidence,null);
});
test('owner assumes enrollment: missing SIS study dates/status never block hard-copy approval or invent benefit dates',()=>{
 const value={...form,trainingSource:{program:{id:'71'},studyStatus:null,admissionDate:null,issues:['STUDY_STATUS_REQUIRES_VERIFICATION']},trainingResolution:null,eligiblePeriods:[],timeEvidence:null};
 assert.deepEqual(hardcopy.reviewReadiness(value,policy,docs,term,null,view),[]);
 assert.deepEqual(value.eligiblePeriods,[]);assert.equal(value.trainingResolution,null);
 assert.deepEqual(hardcopy.reviewReadiness({...value,trainingSource:null},policy,docs,term,{},view),[]);
});
test('assumed enrollment keeps policy/semester/paper limits and does not rewrite an old study resolution',()=>{
 const resolution={studyingFrom:'2026-12-01',studyingUntil:'2026-12-31'};
 const value={...form,trainingSource:{program:{id:'71'},studyStatus:'unknown'},trainingResolution:resolution};
 assert.deepEqual(hardcopy.reviewReadiness(value,policy,docs,term,null,view),[]);
 assert.equal(value.trainingResolution,resolution);
 assert.ok(hardcopy.reviewReadiness(value,{...policy,effectiveFrom:'2026-12-01'},docs,term,null,view).length>0);
 assert.ok(hardcopy.reviewReadiness(value,policy,docs,{...term,verificationStatus:'unverified'},null,view).length>0);
});
