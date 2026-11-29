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
