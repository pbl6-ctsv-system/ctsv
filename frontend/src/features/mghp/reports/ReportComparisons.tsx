import type {Summary,Round} from './types';
import {Bars} from './ReportCharts';
import {count,percent} from './model.mjs';
import styles from './Reports.module.css';
export function RoundComparisons({rounds}:{rounds:Round[]}){
 return <><div className={styles.grid}><Bars title="Tỷ lệ hồ sơ từng yêu cầu bổ sung" unit="% trên tổng hồ sơ của từng đợt" maxValue={100} items={rounds.map(r=>({key:r.id,label:r.name,value:r.operations?.supplementRate??null}))}/><Bars title="Tỷ lệ bản cứng không đáp ứng" unit="% trên hồ sơ đã đối chiếu bản cứng của từng đợt" maxValue={100} items={rounds.map(r=>({key:r.id,label:r.name,value:r.operations?.paperRejectionRate??null}))}/></div>
  <div className={styles.grid}><Bars title="Thời gian hoàn tất thực tế" unit="ngày từ mở đợt đến hoàn tất, chỉ tính khi đủ mốc thực tế" items={rounds.map(r=>({key:r.id,label:r.name,value:r.durationDays??null}))}/><section className={styles.card}><h2>Công bố so với kế hoạch</h2><div className={styles.tableWrap}><table><thead><tr><th>Đợt xét</th><th>So với hạn công bố</th></tr></thead><tbody>{rounds.map(r=><tr key={r.id}><td>{r.name}</td><td>{r.publicationDelayDays==null?'Chưa đủ mốc để tính':r.publicationDelayDays>0?`Muộn ${count(r.publicationDelayDays)} ngày`:r.publicationDelayDays<0?`Sớm ${count(-r.publicationDelayDays)} ngày`:'Đúng hạn dự kiến'}</td></tr>)}</tbody></table></div><p className={styles.muted}>Mốc kế hoạch mềm, không quyết định hiệu lực văn bản hoặc kết quả hưởng.</p></section></div></>;
}
export function PolicyTrends({semesters}:{semesters:Summary['semesters']}){
 const policies=[...new Set(semesters.flatMap(s=>s.policies.map(p=>p.key)))].sort();
 return <section className={styles.card}><h2>Diện hưởng qua các học kỳ</h2><p className={styles.muted}>Số sinh viên được hưởng trong từng diện M. Một sinh viên có thể xuất hiện ở nhiều diện/đợt; không cộng các ô để thay tổng sinh viên duy nhất.</p><div className={styles.tableWrap}><table><thead><tr><th>Học kỳ / Năm học</th>{policies.map(p=><th key={p}>{p==='UNMAPPED'?'Chưa ánh xạ':p}</th>)}<th>Tỷ lệ được hưởng</th></tr></thead><tbody>{semesters.map(s=><tr key={s.id}><td>{s.name}<small>{s.academicYear??'Chưa xác định năm học'}</small></td>{policies.map(p=><td key={p}>{count(s.policies.find(x=>x.key===p)?.publishedStudentCount??0)}</td>)}<td>{percent(s.totals.publishedRate)}</td></tr>)}</tbody></table></div></section>;
}
