import {academicIssueLabels,isAcademicEvidence} from '../api/academic-evidence.mjs';
import styles from './AssessmentWarnings.module.css';
type Evidence={issues:string[];academicRows:{id:string;programmeId:string|null;academicAverage:string|null;conductRaw:string|null}[];missingCourseRows:{id:string;code:string|null;name:string|null}[]};
export function AcademicEvidence({value}:{value:unknown}){
 if(!isAcademicEvidence(value))return null;const evidence=value as Evidence;
 if(evidence.issues.length===0)return null;
 return <section className={styles.evidence} aria-label="Dữ liệu cần xem xét"><h5>Cần xem xét</h5><p>Chuyên viên chủ động đối chiếu các căn cứ dưới đây trước khi sử dụng kết quả.</p><ul>{evidence.issues.map(code=><li key={code}>{academicIssueLabels[code as keyof typeof academicIssueLabels]}</li>)}</ul>
  {evidence.academicRows.length>0&&<div className={styles.scroll}><table><thead><tr><th>Bản ghi học vụ</th><th>CTĐT tại kỳ</th><th>ĐTBHB nguồn</th><th>ĐRL nguồn</th></tr></thead><tbody>{evidence.academicRows.map((r,index)=><tr key={r.id+':'+index}><td>{r.id}</td><td>{r.programmeId??'Chưa xác định'}</td><td>{r.academicAverage??'Chưa có'}</td><td>{r.conductRaw??'Chưa có'}</td></tr>)}</tbody></table></div>}
  {evidence.missingCourseRows.length>0&&<><p>Các dòng điểm học phần chưa có giá trị:</p><ul>{evidence.missingCourseRows.map(r=><li key={r.id}>{[r.code,r.name].filter(Boolean).join(' · ')||'Học phần chưa có thông tin'} (bản ghi {r.id})</li>)}</ul></>}
 </section>;
}
export function AssessmentReviewFlag({student,onInspect}:{student:string;onInspect?:()=>void}){return onInspect?<button type="button" className={styles.flag} title="Dữ liệu cần xem xét. Chuyên viên chủ động mở Căn cứ để đối chiếu chi tiết." aria-label={'Xem cảnh báo và căn cứ '+student} onClick={onInspect}>⚠ Cần xem xét</button>:<span className={styles.flag} tabIndex={0} title="Dữ liệu cần xem xét. Chuyên viên chủ động mở Căn cứ tại Kết quả tự động để đối chiếu chi tiết.">⚠ Cần xem xét</span>;}
