import {academicIssueLabels,isAcademicEvidence} from '../api/academic-evidence.mjs';
import styles from './AssessmentWarnings.module.css';
type Evidence={issues:string[];academicRows:{id:string;programmeId:string|null;academicAverage:string|null;conductRaw:string|null}[];missingCourseRows:{id:string;code:string|null;name:string|null}[]};
export function AcademicEvidence({value}:{value:unknown}){
 if(!isAcademicEvidence(value))return null;const evidence=value as Evidence;
 if(evidence.issues.length===0)return null;
 return <section className={styles.evidence} aria-label="Dữ liệu cần xem xét"><h5>Cần xem xét</h5><ul>{evidence.issues.map(code=><li key={code}>{academicIssueLabels[code as keyof typeof academicIssueLabels]}</li>)}</ul>
  {evidence.academicRows.length>0&&<div className={styles.scroll}><table><thead><tr><th>ĐTBHB</th><th>ĐRL</th></tr></thead><tbody>{evidence.academicRows.map((r,index)=><tr key={r.id+':'+index}><td>{r.academicAverage??'Chưa có'}</td><td>{r.conductRaw??'Chưa có'}</td></tr>)}</tbody></table></div>}
  {evidence.missingCourseRows.length>0&&<><p>Điểm học phần còn thiếu:</p><ul>{evidence.missingCourseRows.map(r=><li key={r.id}>{[r.code,r.name].filter(Boolean).join(' · ')||'Học phần chưa có thông tin'}</li>)}</ul></>}
 </section>;
}
export function AssessmentReviewFlag({student,onInspect}:{student:string;onInspect?:()=>void}){return onInspect?<button type="button" className={styles.flag} title="Mở Căn cứ để kiểm tra dữ liệu." aria-label={'Xem cảnh báo và căn cứ '+student} onClick={onInspect}>⚠ Cần xem xét</button>:<span className={styles.flag} tabIndex={0} title="Xem Căn cứ tại Kết quả tự động.">⚠ Cần xem xét</span>;}
