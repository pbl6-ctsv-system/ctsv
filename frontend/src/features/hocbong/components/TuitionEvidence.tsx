import {isTuitionEvidence,tuitionIssueText} from '../api/tuition-evidence.mjs';
import {exactDecimal} from '../api/data-presentation.mjs';
export function TuitionEvidence({value}:{value:unknown}){
 if(!isTuitionEvidence(value))return null;
 const v=value as {rowId:string|null;actualPaid:string|null;tuitionDue:string|null;issues:(keyof typeof tuitionIssueText)[]};
 return <section aria-label="Căn cứ học phí"><h5>Học phí tại kỳ xét</h5><p>Phải nộp: {exactDecimal(v.tuitionDue)} VND · Thực nộp: {exactDecimal(v.actualPaid)} VND.</p>{v.issues.length>0&&<><ul>{v.issues.map(code=><li key={code}>{tuitionIssueText[code]}</li>)}</ul><p>Dữ liệu học phí không thay đổi kết quả học vụ hoặc thứ hạng. Chỉ tính tiền học bổng khi học phí phải nộp lớn hơn 0.</p></>}</section>;
}
