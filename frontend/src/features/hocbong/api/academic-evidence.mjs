import {record,id,nullableText} from './validation.mjs';
export const academicIssueLabels={
 MISSING_STUDENT:'Thiếu hồ sơ sinh viên',AMBIGUOUS_STUDENT:'Trùng hồ sơ sinh viên',SOURCE_NOT_PRESENT:'Sinh viên không còn hiện diện nguồn',
 MISSING_ACADEMIC:'Thiếu bản ghi học vụ trong kỳ',AMBIGUOUS_ACADEMIC:'Trùng bản ghi học vụ trong kỳ',
 MISSING_PERIOD_PROGRAMME:'Chưa xác định CTĐT học vụ trong kỳ',MISMATCHED_PERIOD_PROGRAMME:'CTĐT học vụ không khớp phạm vi',
 MISSING_ACADEMIC_AVERAGE:'Chưa có điểm trung bình học bổng',INVALID_ACADEMIC_AVERAGE:'Điểm trung bình học bổng ngoài khoảng 0–10',
 MISSING_CONDUCT_SCORE:'Chưa có điểm rèn luyện',INVALID_CONDUCT_SCORE:'Điểm rèn luyện không hợp lệ hoặc ngoài khoảng 0–100',
 MISSING_COURSE_GRADES:'Chưa có bản ghi điểm học phần trong kỳ',NULL_COURSE_GRADE:'Có điểm học phần chưa có giá trị',
};
export const isAcademicIssues=x=>Array.isArray(x)&&new Set(x).size===x.length&&x.every(v=>typeof v==='string'&&Object.hasOwn(academicIssueLabels,v));
export function isReviewFields(r){return r.needsReview===undefined&&r.reviewReasons===undefined||typeof r.needsReview==='boolean'&&isAcademicIssues(r.reviewReasons)&&r.needsReview===(r.reviewReasons.length>0);}
export function isAcademicEvidence(value){const r=record(value);return !!r&&r.version==='ACADEMIC_WARNINGS_1'&&['PRESENT','NOT_PRESENT','MISSING','AMBIGUOUS'].includes(r.profileStatus)&&id(r.assignedProgrammeId)&&isAcademicIssues(r.issues)&&Array.isArray(r.academicRows)&&r.academicRows.every(x=>{const a=record(x);return a&&id(a.id)&&(a.programmeId===null||id(a.programmeId))&&nullableText(a.academicAverage)&&nullableText(a.conductRaw)&&(a.graduationEligible===null||typeof a.graduationEligible==='boolean');})&&Array.isArray(r.missingCourseRows)&&r.missingCourseRows.every(x=>{const c=record(x);return c&&id(c.id)&&nullableText(c.code)&&nullableText(c.name);});}
