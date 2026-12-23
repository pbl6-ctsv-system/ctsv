import test from 'node:test';
import assert from 'node:assert/strict';
import {declarationIdentity,trainingWindow} from '../src/features/mghp/source/model.mjs';
import {sameGroup} from '../src/features/mghp/decisions/model.mjs';
import {evaluationContent} from '../src/features/mghp/review/model.mjs';

test('SIS registration sends the observed source reference without a process ID',()=>{
 assert.deepEqual(declarationIdentity({sourceMode:'sis',sourceReference:'abc'},'99'),{sourceReference:'abc'});
 assert.deepEqual(declarationIdentity({},'99'),{studyProcessId:'99'});
});
test('missing or unverified SIS study bounds never produce a suggested period',()=>{
 const term={startsOn:'2026-08-10',endsOn:'2026-12-31'};
 assert.equal(trainingWindow({admissionDate:'2022-09-01'},null,term),null);
 assert.deepEqual(trainingWindow({admissionDate:'2022-09-01'},{studyingFrom:'2026-09-01',studyingUntil:'2027-01-01',reason:'Đối chiếu xác nhận'},term),{from:'2026-09-01',to:'2026-12-31'});
});
test('approved DANG_HOC is valid only in the attached semester and without unresolved source conflicts',()=>{
 const source={program:{id:'71'},studyStatus:'DANG_HOC',semesterId:'12',statusSemesterId:'12',admissionDate:'2022-09-01',issues:[]};
 const term={startDate:'2026-08-10',endDate:'2026-12-31'};
 assert.deepEqual(trainingWindow(source,null,term),{from:'2026-08-10',to:'2026-12-31'});
 assert.equal(trainingWindow({...source,statusSemesterId:'11'},null,term),null);
 assert.equal(trainingWindow({...source,issues:['CLASS_PROGRAM_DIFFERS']},null,term),null);
});
test('decision groups use student identity for SIS; null processes do not merge different students',()=>{
 const row={processId:null,studentId:'71',semesterId:'12',scopeCode:'hoc_phi'};
 assert.equal(sameGroup(row,{...row,studentId:'72'}),false);
 assert.equal(sameGroup(row,{...row}),true);
 assert.equal(sameGroup({...row,processId:'11'},{...row,processId:'12'}),false);
});
test('evaluation payload keeps only a typed resolution, never a client-owned source snapshot',()=>{
 const resolution={studyStartedOn:null,studyEndedOn:null,studyingFrom:'2026-08-10',studyingUntil:'2026-12-31',reason:'Đối chiếu',evidenceDocumentId:null};
 const content=evaluationContent({trainingResolution:resolution,trainingSource:{studentId:'999'}});
 assert.deepEqual(content.trainingResolution,resolution);
 assert.equal(Object.hasOwn(content,'trainingSource'),false);
});

test('partially entered study resolution serializes the complete contract whitelist',()=>{
 const payload=evaluationContent({trainingResolution:{studyingFrom:'2026-08-10',studyingUntil:'2027-01-31',reason:'Đối chiếu',studentId:'untrusted'}});
 assert.deepEqual(payload.trainingResolution,{
  studyStartedOn:null,studyEndedOn:null,studyingFrom:'2026-08-10',studyingUntil:'2027-01-31',reason:'Đối chiếu',evidenceDocumentId:null,
 });
});
