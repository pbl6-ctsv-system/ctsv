import {id,record} from './validation.mjs';
const decimal=v=>typeof v==='string'&&/^-?(0|[1-9][0-9]*)(\.[0-9]+)?$/.test(v);
export const nonPositiveTuition=v=>decimal(v)&&(v.startsWith('-')||/^0(?:\.0+)?$/.test(v));
export const tuitionIssueText={MISSING_TUITION:'Thiếu dòng học phí tại kỳ xét',NULL_PAID_TUITION:'Học phí thực nộp chưa có giá trị; đóng góp quỹ bằng 0',NULL_DUE_TUITION:'Học phí phải nộp chưa có giá trị',ZERO_DUE_TUITION:'Học phí phải nộp bằng 0',NEGATIVE_DUE_TUITION:'Học phí phải nộp âm'};
export function isTuitionEvidence(value){const v=record(value);if(!v||!['rowId','actualPaid','tuitionDue','issues'].every(k=>Object.hasOwn(v,k))||![v.actualPaid,v.tuitionDue].every(x=>x===null||decimal(x))||!Array.isArray(v.issues))return false;
 const expected=v.rowId===null?['MISSING_TUITION']:[...(v.actualPaid===null?['NULL_PAID_TUITION']:[]),...(v.tuitionDue===null?['NULL_DUE_TUITION']:/^0(?:\.0+)?$/.test(v.tuitionDue)?['ZERO_DUE_TUITION']:v.tuitionDue.startsWith('-')?['NEGATIVE_DUE_TUITION']:[])];
 return (v.rowId===null?v.actualPaid===null&&v.tuitionDue===null:id(v.rowId))&&JSON.stringify(v.issues)===JSON.stringify(expected);
}
