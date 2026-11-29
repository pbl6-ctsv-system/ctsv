import test from 'node:test';import assert from 'node:assert/strict';
import {reportQuery,percent,comparisonRows} from '../src/features/mghp/reports/model.mjs';
import {visibleNavigation,resolveRoute} from '../src/app/navigation/modules.mjs';
test('three business filters use academic year, never cohort/faculty',()=>{
 const q=reportQuery('results',{academicYear:'2026-2027',semesterId:'1',roundId:'2'});assert.equal(q.toString(),'view=results&academicYear=2026-2027&semesterId=1&roundId=2');assert.equal(q.has('facultyId'),false);
});
test('comparison replaces the single round filter',()=>{const q=reportQuery('operations',{academicYear:'',semesterId:'',roundId:'3'},['1','2']);assert.equal(q.get('roundId'),null);assert.equal(q.get('compareRoundIds'),'1,2');});
test('empty denominator is not a misleading zero percent',()=>{assert.equal(percent(null),'Chưa có dữ liệu');assert.equal(percent(50),'50%');});
test('comparison uses backend totals and preserves unique students',()=>{assert.deepEqual(comparisonRows([{id:'1',name:'Đợt1',totals:{applicationCount:3,studentCount:2,grantedStudentCount:1,grantRate:50}}])[0],{id:'1',label:'Đợt1',applications:3,students:2,granted:1,rate:50});});
test('officer and leadership get separate entries; signing alone grants no reports',()=>{
 assert.ok(visibleNavigation([],{mghpSpecialist:true}).some(x=>x.view==='statistics'));
 assert.ok(visibleNavigation([],{mghpLeadershipReports:true}).some(x=>x.view==='result-reports'));
 assert.equal(resolveRoute('/mghp/bao-cao-ket-qua',[],{mghpSigning:true}).kind,'denied');
 assert.equal(resolveRoute('/mghp/thong-ke',[],{student:true}).kind,'denied');
});

test('publication notice opens own results without asking for a technical identifier',async()=>{
 const {noticeAction}=await import('../src/features/mghp/intake/dossier-model.mjs');
 assert.deepEqual(noticeAction('/mghp/ket-qua-cua-toi'),{href:'/mghp/ket-qua-cua-toi',label:'Xem kết quả MGHP của tôi'});
 assert.equal(noticeAction('https://outside.example/mghp/ket-qua-cua-toi'),null);
});

test('archive deep link retains one exact application and clears it when context changes',async()=>{
 const {archiveLocation,archiveHref}=await import('../src/features/mghp/configuration/archive/model.mjs');
 const state=archiveLocation('42','?archiveRound=42&archiveTab=applications&archiveApplication=501');
 assert.equal(state.applicationId,'501');
 assert.equal(archiveLocation('43','?archiveRound=42&archiveApplication=501').applicationId,'');
 assert.equal(archiveLocation('42','?archiveRound=42&archiveApplication=-1').applicationId,'');
 assert.equal(new URLSearchParams(archiveHref('42',{...state,applicationId:''})).has('archiveApplication'),false);
});
