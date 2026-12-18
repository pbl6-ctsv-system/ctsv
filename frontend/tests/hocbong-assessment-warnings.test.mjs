import test from 'node:test';
import assert from 'node:assert/strict';
import {listResults,readResult} from '../src/features/hocbong/api/runs.ts';
import {isAcademicEvidence,isReviewFields} from '../src/features/hocbong/api/academic-evidence.mjs';
import {row as councilRow} from '../src/features/hocbong/api/council-wire.mjs';
import {rev,run,result,results,detail} from './fixtures/hocbong-runs.mjs';
import {round} from './fixtures/hocbong-grouped.mjs';
const academic={version:'ACADEMIC_WARNINGS_1',profileStatus:'PRESENT',assignedProgrammeId:result.programmeId,academicRows:[{id:'51',programmeId:result.programmeId,academicAverage:'8.5',conductRaw:'90',graduationEligible:true}],issues:['MISSING_COURSE_GRADES'],missingCourseRows:[]};
const r={...result,needsReview:true,reviewReasons:academic.issues};
const evidence={...detail,result:r,conditions:[...detail.conditions,{ma:'COURSE_FINAL_GRADE_MIN',thucTe:null,nguong:'5',ketQua:'CANH_BAO'}],sourceBasis:{...detail.sourceBasis,academic}};
const fake=(body,inspect=()=>{})=>({request:async(path)=>{inspect(path);return Response.json(body,{headers:{ETag:'"'+rev+'"'}});}});
test('warning filter is sent to backend with existing status/name/group filters',async()=>{
 const failed={...r,status:'KHONG_DAT',level:null,multiplier:null,automaticAmount:null,displayOrder:null};let path;
 const body={...results,items:[failed],totalElements:1};assert.deepEqual(await listResults(fake(body,p=>path=p),round.id,run.id,{status:'KHONG_DAT',q:' Sinh viên ',cohortId:r.cohortId,groupId:r.groupId,needsReview:true}),body);
 const q=new URL('https://test'+path).searchParams;assert.equal(q.get('needsReview'),'true');assert.equal(q.get('status'),'KHONG_DAT');assert.equal(q.get('q'),'Sinh viên');assert.equal(q.get('groupId'),r.groupId);
});
test('warning result retains normal eligibility and exact course warning in evidence',async()=>{
 assert.deepEqual(await readResult(fake(evidence),round.id,run.id,r.id,rev),evidence);
 assert.equal(evidence.result.status,'DAT');assert.equal(evidence.result.displayOrder,1);assert.equal(evidence.result.automaticAmount,'12000000');
});
test('flag and reasons must agree while legacy rows remain readable',()=>{
 assert(isReviewFields(result));assert(isReviewFields(r));
 for(const value of [{...r,needsReview:false},{...r,reviewReasons:[]},{...r,reviewReasons:['UNKNOWN']},{...r,reviewReasons:undefined},{...r,reviewReasons:['MISSING_COURSE_GRADES','MISSING_COURSE_GRADES']}])assert(!isReviewFields(value));
 assert(isAcademicEvidence(academic));assert(!isAcademicEvidence({...academic,version:'unknown'}));
});
test('missing evidence, inconsistent warning list, and wrong warning condition are rejected',async()=>{
 for(const sourceBasis of [{},{...evidence.sourceBasis,academic:{...academic,issues:[]}}])await assert.rejects(()=>readResult(fake({...evidence,sourceBasis}),round.id,run.id,r.id,rev));
 await assert.rejects(()=>readResult(fake({...evidence,conditions:[{ma:'CONDUCT_SCORE_MIN',thucTe:null,nguong:'65',ketQua:'CANH_BAO'}]}),round.id,run.id,r.id,rev));
});
test('server must return only flagged rows when warning filter is active',async()=>{
 await assert.rejects(()=>listResults(fake(results),round.id,run.id,{needsReview:true}));
 await assert.rejects(()=>listResults(fake(results),round.id,run.id,{needsReview:'true'}));
});
test('Council carries flag independently of final decision and validates it',()=>{
 const value={resultId:r.id,studentId:r.studentId,semesterId:'1',autoResult:r,decision:'KHONG_CAP',finalAmount:'0',reason:null};assert(councilRow(value));assert(!councilRow({...value,autoResult:{...r,needsReview:false}}));
});
