import test from 'node:test';import assert from 'node:assert/strict';
import {semesterLabel} from '../src/features/hocbong/components/semester-label.mjs';
test('HBPOLISH-N01 semester display uses its name without identifiers',()=>{
 const value={id:'9007199254740993',code:'2610',name:' Học kỳ 1 năm học 2026-2027 ',academicYear:'2026-2027',semesterOrder:1};
 assert.equal(semesterLabel(value),'Học kỳ 1 năm học 2026-2027');assert.equal(value.code,'2610');assert.equal(value.id,'9007199254740993');
});
test('HBPOLISH-N02 missing names use known semester metadata without exposing codes',()=>{
 assert.equal(semesterLabel({code:'2510',name:null,academicYear:'2025-2026',semesterOrder:1}),'Học kỳ 1 năm học 2025-2026');
 assert.equal(semesterLabel({code:'2520',name:' ',academicYear:null,semesterOrder:null}),'Học kỳ chưa có tên');assert.equal(semesterLabel(null),'Học kỳ chưa có tên');
});
