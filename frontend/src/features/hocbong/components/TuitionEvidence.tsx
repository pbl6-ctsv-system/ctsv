import {isTuitionEvidence,tuitionIssueText} from '../api/tuition-evidence.mjs';
import {exactDecimal} from '../api/data-presentation.mjs';
export function TuitionEvidence({value}:{value:unknown}){
 if(!isTuitionEvidence(value))return null;
 const v=value as {rowId:string|null;actualPaid:string|null;tuitionDue:string|null;issues:(keyof typeof tuitionIssueText)[]};
 return <section aria-label="Căn cứ học phí"><h5>Học phí tại kỳ xét</h5><p>Phải nộp: {exactDecimal(v.tuitionDue)} VND · Thực nộp: {exactDecimal(v.actualPaid)} VND.</p>{v.issues.length>0&&<><ul>{v.issues.map(code=><li key={code}>{tuitionIssueText[code]}</li>)}</ul><p>Chưa tính tiền học bổng nếu học phí phải nộp thiếu hoặc không lớn hơn 0; sinh viên vẫn được xét và xếp hạng.</p></>}</section>;
}
