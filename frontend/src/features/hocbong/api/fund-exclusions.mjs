import {id,record,nullableText} from './validation.mjs';
export const FUND_POLICY='VALID_STUDENTS_ONLY_V1';
export const fundExclusionReasons={
 MISSING_STUDENT:'Thiếu hồ sơ sinh viên',SOURCE_NOT_PRESENT:'SV không còn hiện diện nguồn',AMBIGUOUS_STUDENT:'Trùng hồ sơ sinh viên',
 MISSING_ACADEMIC:'Thiếu học vụ trong kỳ',AMBIGUOUS_ACADEMIC:'Trùng học vụ trong kỳ',INVALID_PERIOD_PROGRAMME:'CTĐT trong kỳ không hợp lệ',
 MISSING_TUITION:'Thiếu học phí trong kỳ',NULL_PAID_TUITION:'Chưa có số tiền thực nộp',AMBIGUOUS_TUITION:'Trùng học phí tổng hợp trong kỳ',
};
export function isFundExclusions(value){
 if(!Array.isArray(value))return false;
 let previous=0n;
 for(const item of value){const s=record(item);
  if(!s||!id(s.studentId)||BigInt(s.studentId)<=previous||!nullableText(s.mssv)||!Array.isArray(s.reasons)||!s.reasons.length
   ||new Set(s.reasons).size!==s.reasons.length||!s.reasons.every(r=>typeof r==='string'&&Object.hasOwn(fundExclusionReasons,r)))return false;
  previous=BigInt(s.studentId);
 }return true;
}
export function sameFundExclusions(a,b){return JSON.stringify(a.map(s=>[s.studentId,s.mssv,s.reasons]))===JSON.stringify(b.map(s=>[s.studentId,s.mssv,s.reasons]));}
