import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {Button} from '../../../shared/ui/Button';
import {Alert} from '../../../shared/ui/Alert';
import {checkStudentData} from '../api/grouped-rounds';
import {exactDecimal,dataDiagnostic} from '../api/data-presentation.mjs';
import type {DataCheck,GroupedRound} from '../types/grouped-round';
import type {Observation} from '../types/preparation';
import {groupLabel} from './GroupScopePicker';
import styles from '../pages/KkhtRoundsPage.module.css';
type Props={initiallyBlocked?:boolean;client:AuthClient;round:GroupedRound;etag:string;onReload:()=>void;onForbidden:()=>void;onObserve?:(state:Observation<DataCheck>)=>void};
export function StudentDataCheck({client,round,etag,onReload,onForbidden,onObserve,initiallyBlocked=false}:Props){
 const [started,setStarted]=useState(false),[page,setPage]=useState(0),[onlyNull,setOnlyNull]=useState(false),[revision,setRevision]=useState(0),[blocked,setBlocked]=useState(initiallyBlocked);
 const [state,setState]=useState<{key:string;data:DataCheck|null;error:string;loading:boolean}|null>(null);const heading=useRef<HTMLHeadingElement>(null),callbacks=useRef({onForbidden,onObserve});callbacks.current={onForbidden,onObserve};
 const key=JSON.stringify([round.id,etag,page,onlyNull,revision]),current=state?.key===key?state:null;
 useEffect(()=>{callbacks.current.onObserve?.({status:blocked?'blocked':!started?'not-read':!current||current.loading?'loading':current.error?'error':'current',value:blocked||!current||current.loading||current.error?null:current.data});},[key,started,blocked,current]);
 useEffect(()=>{if(!started||blocked)return;const abort=new AbortController();setState({key,data:null,error:'',loading:true});
  void checkStudentData(client,round.id,etag,{page,notAssessed:onlyNull?true:undefined},abort.signal).then(data=>{if(!abort.signal.aborted){setState({key,data,error:'',loading:false});heading.current?.focus();}}).catch(e=>{if(abort.signal.aborted)return;if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();
   const stale=e instanceof ApiError&&[412,428].includes(e.status),scopeChanged=e instanceof ApiError&&e.code==='SCOPE_SOURCE_CHANGED';if(stale||scopeChanged)setBlocked(true);
   setState({key,data:null,loading:false,error:stale?'Đợt đã thay đổi. Hãy đọc lại chi tiết, đối chiếu phạm vi và cấu hình rồi kiểm tra dữ liệu lại.':scopeChanged?'Danh mục nhóm đã thay đổi so với phạm vi đã lưu. Hãy đọc lại chi tiết và sửa phạm vi trước khi kiểm tra lại.':errorMessage(e)});
  });return()=>abort.abort();
 },[client,round.id,etag,page,onlyNull,revision,started,blocked,key]);
 const data=current?.data,loading=started&&!blocked&&(!current||current.loading);
 return <section className={styles.content} aria-labelledby="student-check-title"><h3 id="student-check-title" ref={heading} tabIndex={-1}>Dữ liệu sinh viên tại kỳ xét</h3>
  <p>Đọc dữ liệu học vụ, học phần và học phí hiện có theo toàn bộ nhóm đã lưu. Thao tác này không lưu bản chụp hoặc chạy xét học bổng.</p>
  <div className={styles.toolbar}><Button disabled={loading||blocked} onClick={()=>{setStarted(true);setPage(0);setRevision(n=>n+1);}}>{loading?'Đang kiểm tra…':started?'Kiểm tra lại dữ liệu sinh viên':'Kiểm tra dữ liệu sinh viên'}</Button>{blocked&&<Button variant="secondary" onClick={onReload}>Đọc lại chi tiết để đối chiếu</Button>}</div>
  {loading&&<p role="status">Đang kiểm tra dữ liệu toàn phạm vi…</p>}{current?.error&&<Alert>{current.error}</Alert>}
  {data&&<>
   <p role="status">{data.canUseData?'Dữ liệu đang kiểm tra đáp ứng yêu cầu sử dụng.':'Dữ liệu còn thiếu hoặc chưa hợp lệ; cần bổ sung hoặc đối chiếu trước khi xét.'} Đây chưa phải kết quả đủ điều kiện hoặc cấp học bổng.</p>
   <dl className={styles.facts}><div><dt>Tổng sinh viên</dt><dd>{data.studentCount}</dd></div><div><dt>Không xét do chưa có ĐTBHB</dt><dd>{data.notAssessedCount}</dd></div><div><dt>Dòng học phần</dt><dd>{data.courseCount}</dd></div><div><dt>Tổng học phí đã nộp</dt><dd>{data.tuitionTotal===null?'Chưa xác định đủ':`${exactDecimal(data.tuitionTotal)} VND`}</dd></div><div><dt>Lỗi dữ liệu</dt><dd>{data.errorCount}</dd></div></dl>
   <p>Tổng học phí gồm cả sinh viên “Không xét” và sinh viên chưa đạt điều kiện học bổng. Các tổng trên luôn tính toàn phạm vi.</p>
   {data.errorCount>0&&<section aria-label="Lỗi dữ liệu sinh viên"><h4>Các dữ liệu cần kiểm tra</h4><p>{data.errorCount>100?'Hiển thị 100 lỗi đầu tiên. ':''}Bổ sung hoặc sửa dữ liệu tại nguồn rồi kiểm tra lại; không nhập thay tại màn hình này.</p><ul>{data.errors.map((e,i)=><li key={i}>{data.students.find(s=>s.studentId===e.studentId)?.mssv??(e.studentId?'Sinh viên ngoài trang đang xem':'Toàn phạm vi')} · {dataDiagnostic(e.field,e.code)}</li>)}</ul></section>}
   <label><input type="checkbox" checked={onlyNull} onChange={e=>{setOnlyNull(e.target.checked);setPage(0);}}/> Chỉ xem sinh viên Không xét do chưa có ĐTBHB</label>
   <p role="status">{data.totalElements} sinh viên trong danh sách đang xem</p>
   {data.students.length===0?<p>Không có sinh viên phù hợp với bộ lọc này.</p>:<div className={styles.tableScroll} role="region" aria-label="Dữ liệu sinh viên" tabIndex={0}><table className={styles.table}><thead><tr><th scope="col">MSSV · Họ tên</th><th scope="col">Nhóm · CTĐT</th><th scope="col">ĐTBHB</th><th scope="col">ĐRL</th><th scope="col">Đủ ĐK tốt nghiệp</th><th scope="col">Học phí đã nộp (VND)</th><th scope="col">Học phần</th><th scope="col">Ghi chú</th></tr></thead><tbody>{data.students.map(s=>{const g=round.scope.groups.find(g=>g.cohortId===s.cohortId&&g.internalMajorId===s.internalMajorId),p=g?.programmes.find(p=>p.id===s.programmeId);return <tr key={s.studentId}><td>{s.mssv??'Thiếu MSSV'}<br/>{s.fullName??'Thiếu họ tên'}</td><td>{g?groupLabel(g):'Chưa xác định nhóm'}<br/>{p?`${p.code} · ${p.name}`:'Chưa xác định CTĐT'}</td><td>{s.academicAverage===null?'Chưa có':exactDecimal(s.academicAverage)}</td><td>{s.conductScore===null?'Chưa có':exactDecimal(s.conductScore)}</td><td>{s.graduationEligible===null?'Chưa có':s.graduationEligible?'Có':'Không'}</td><td>{exactDecimal(s.tuition)}</td><td>{s.courseCount}</td><td>{s.notAssessedReason??'Chưa chạy xét điều kiện'}</td></tr>;})}</tbody></table></div>}
   <nav className={styles.pagination} aria-label="Phân trang dữ liệu sinh viên"><Button variant="secondary" disabled={page===0||loading} onClick={()=>setPage(n=>n-1)}>Trang sinh viên trước</Button><span>Trang {page+1} / {Math.max(1,Math.ceil(data.totalElements/data.size))}</span><Button variant="secondary" disabled={(page+1)*data.size>=data.totalElements||loading||(page+1)*20>100000} onClick={()=>setPage(n=>n+1)}>Trang sinh viên sau</Button></nav>
  </>}
 </section>;
}
