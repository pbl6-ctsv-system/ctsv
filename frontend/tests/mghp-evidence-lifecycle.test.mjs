import test from 'node:test';
import assert from 'node:assert/strict';
import {officialResponse,verificationInput,workState,latestChecks,hasPreparedPdf,paperSignal,registeredPolicyVersion} from '../src/features/mghp/evidence/model.mjs';
import {policyContent} from '../src/features/mghp/configuration/model.mjs';
import {visibleNavigation} from '../src/app/navigation/modules.mjs';
test('new evidence work uses the registered policy, independent of newer selectable versions',()=>{
 assert.equal(registeredPolicyVersion({policyVersionId:'27',policyId:'2'}),'27');
 assert.equal(registeredPolicyVersion({policyVersionId:'3',policyId:'2',versions:[{id:'99',selectable:true}]}),'3');
 assert.throws(()=>registeredPolicyVersion({policyId:'2'}),/phiên bản chính sách/);
});
test('one official response explicitly records missing papers and reuses one operation key',()=>{
 const req={revisionId:'5',items:[{id:'1'},{id:'2'}]};
 const result=officialResponse(req,{'1':{mode:'provided',fileId:'20'}},'op');
 assert.equal(result.operationId,'op');assert.equal(result.items[0].fileId,'20');
 assert.equal(result.items[1].mode,'missing');assert.equal(result.items[1].fileId,null);
});
test('opening the existing-paper picker does not count as having supplied a PDF',()=>{
 assert.equal(hasPreparedPdf({mode:'reused',sourceDocumentId:null}),false);
 assert.equal(hasPreparedPdf({mode:'provided',fileId:'21'}),true);
 assert.equal(hasPreparedPdf({mode:'reused',sourceDocumentId:'7'}),true);
});
test('verification binds selected checks without assuming all PDFs are valid',()=>{
 const checks=latestChecks([{id:'1',kind:'content',result:'pass'},{id:'2',kind:'content',result:'fail'}]);
 assert.equal(checks.content.result,'fail');
 const body=verificationInput({checks:[{id:'2',kind:'content',result:'fail'}]}, {expiryKind:'none',proofFrom:'2027-02-01',proofUntil:'2027-06-30'},'unsatisfied','Sai giấy');
 assert.deepEqual(body.checkIds,['2']);assert.equal(body.reason,'Sai giấy');assert.equal(body.expiresOn,null);
});
test('past validity and request deadlines are distinct',()=>{
 assert.equal(workState({requestStatus:'open',deadline:'2026-11-01T00:00:00Z',status:'waiting'},new Date('2026-11-30T00:00:00Z')),'overdue');
 assert.equal(workState({requestStatus:'responded',deadline:'2026-11-01T00:00:00Z',status:'verification'},new Date('2026-11-30T00:00:00Z')),'verification');
});
test('paper expiry warning does not change request state or invent an expiry for unknown dates',()=>{
 assert.equal(paperSignal({expiryKind:'dated',expiresOn:'2026-12-30'},'2026-11-30'),'expiring');
 assert.equal(paperSignal({expiryKind:'dated',expiresOn:'2026-11-29'},'2026-11-30'),'paper_expired');
 assert.equal(paperSignal({expiryKind:'none'},'2026-11-30'),null);
 assert.equal(paperSignal({},'2026-11-30'),'missing_dates');
});
test('policy editing preserves simultaneous per-paper rules and stable type reference',()=>{
 const rules={initialRequired:true,eachSemester:true,eachAcademicYear:true,trackActualExpiry:true,onConditionChange:true,allowManual:true,requireFullPeriod:true};
 const value=policyContent({criteria:[],documentGroups:[{code:'G',documents:[{code:'X',evidenceTypeId:'4',evidenceRules:rules}]}]});
 assert.deepEqual(value.documentGroups[0].documents[0].evidenceRules,rules);assert.equal(value.documentGroups[0].documents[0].evidenceTypeId,'4');
});
test('evidence navigation uses the correct specialist or student view, not Auth Admin',()=>{
 assert.equal(visibleNavigation([],{mghpSpecialist:true}).find(n=>n.id==='mghp-evidence')?.view,'evidence');
 assert.equal(visibleNavigation([],{student:true}).find(n=>n.id==='mghp-evidence')?.view,'own-evidence');
 assert.equal(visibleNavigation([{code:'auth.rbac.manage',active:true}],null).some(n=>n.id==='mghp-evidence'),false);
});
