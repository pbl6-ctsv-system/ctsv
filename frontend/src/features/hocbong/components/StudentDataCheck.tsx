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
import {HocBongPagination} from './HocBongPagination';
type Props={initiallyBlocked?:boolean;client:AuthClient;round:GroupedRound;etag:string;onReload:()=>void;onForbidden:()=>void;onObserve?:(state:Observation<DataCheck>)=>void};
export function StudentDataCheck({client,round,etag,onReload,onForbidden,onObserve,initiallyBlocked=false}:Props){
 const [started,setStarted]=useState(false),[page,setPage]=useState(0),[onlyNull,setOnlyNull]=useState(false),[revision,setRevision]=useState(0),[blocked,setBlocked]=useState(initiallyBlocked);
 const [aggregate,setAggregate]=useState<DataCheck|null>(null);
 const [pagination,setPagination]=useState<{filter:string;total:number;size:number}|null>(null),focusResult=useRef(false);
 const filterKey=JSON.stringify([round.id,etag,onlyNull]);
 const [state,setState]=useState<{key:string;data:DataCheck|null;error:string;loading:boolean}|null>(null);const heading=useRef<HTMLHeadingElement>(null),callbacks=useRef({onForbidden,onObserve});callbacks.current={onForbidden,onObserve};
 const key=JSON.stringify([round.id,etag,page,onlyNull,revision]),current=state?.key===key?state:null;
 const snapshot=aggregate?.context.round.id===round.id&&aggregate.context.roundEtag===etag?aggregate:null;
 const loading=started&&!blocked&&(!current||current.loading),checking=loading&&!snapshot;
 useEffect(()=>{const status=blocked?'blocked':!started?'not-read':current?.error?'error':snapshot?'current':loading?'loading':'not-read';callbacks.current.onObserve?.({status,value:status==='current'?snapshot:null});},[started,blocked,current?.error,snapshot,loading]);
 useEffect(()=>{if(!started||blocked)return;const abort=new AbortController();setState({key,data:null,error:'',loading:true});
  void checkStudentData(client,round.id,etag,{page,notAssessed:onlyNull?true:undefined},abort.signal).then(data=>{if(!abort.signal.aborted){setState({key,data,error:'',loading:false});setAggregate(data);setPagination({filter:filterKey,total:data.totalElements,size:data.size});if(focusResult.current){heading.current?.focus();focusResult.current=false;}}}).catch(e=>{if(abort.signal.aborted)return;if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();
   const stale=e instanceof ApiError&&[412,428].includes(e.status),scopeChanged=e instanceof ApiError&&e.code==='SCOPE_SOURCE_CHANGED';if(stale||scopeChanged)setBlocked(true);
   setState({key,data:null,loading:false,error:stale?'Đợt đã thay đổi. Hãy tải lại chi tiết, đối chiếu phạm vi và cấu hình rồi kiểm tra dữ liệu lại.':scopeChanged?'Danh mục nhóm đã thay đổi so với phạm vi đã lưu. Hãy tải lại chi tiết và sửa phạm vi trước khi kiểm tra lại.':e instanceof ApiError&&e.status===503?'Chưa tải được dữ liệu. Máy chủ đang bận, hãy thử lại.':errorMessage(e)});
  });return()=>abort.abort();
 },[client,round.id,etag,page,onlyNull,revision,started,blocked,key]);
 const data=current?.data;
 return <section className={styles.content} aria-labelledby="student-check-title"><h3 id="student-check-title" ref={heading} tabIndex={-1}>Dữ liệu sinh viên tại kỳ xét</h3>
  <p>Đọc dữ liệu học vụ, học phần và học phí hiện có theo toàn bộ nhóm đã lưu. Thao tác này không lưu bản chụp hoặc chạy xét học bổng.</p>
  <div className={styles.toolbar}><Button disabled={loading||blocked} onClick={()=>{focusResult.current=true;setAggregate(null);setStarted(true);setPage(0);setRevision(n=>n+1);}}>{checking?'Đang kiểm tra…':started?'Kiểm tra lại dữ liệu sinh viên':'Kiểm tra dữ liệu sinh viên'}</Button>{blocked&&<Button variant="secondary" onClick={onReload}>Tải lại chi tiết để đối chiếu</Button>}</div>
  {checking&&<p role="status">Đang kiểm tra dữ liệu toàn phạm vi…</p>}{current?.error&&<Alert>{current.error}</Alert>}
  {snapshot&&<>
   <p role="status">{blocked?'Đợt đã thay đổi; số liệu đang hiển thị thuộc lần kiểm tra trước. Hãy tải lại chi tiết.':current?.error?'Chưa tải được trang đang chọn. Số liệu tổng hợp thuộc lần kiểm tra thành công gần nhất.':snapshot.canUseData?'Dữ liệu đang kiểm tra đáp ứng yêu cầu sử dụng.':'Dữ liệu còn thiếu hoặc chưa hợp lệ; cần bổ sung hoặc đối chiếu trước khi xét.'} Đây chưa phải kết quả đủ điều kiện hoặc cấp học bổng.</p>
   <dl className={`${styles.facts} ${styles.studentFacts}`}><div><dt>Tổng sinh viên</dt><dd>{snapshot.studentCount}</dd></div><div><dt>Không xét do chưa có ĐTBHB</dt><dd>{snapshot.notAssessedCount}</dd></div><div><dt>Dòng học phần</dt><dd>{snapshot.courseCount}</dd></div><div><dt>Tổng học phí đã nộp</dt><dd>{snapshot.tuitionTotal===null?'Chưa xác định đủ':`${exactDecimal(snapshot.tuitionTotal)} VND`}</dd></div><div><dt>Lỗi dữ liệu</dt><dd>{snapshot.errorCount}</dd></div></dl>
   <p>Tổng học phí gồm cả sinh viên “Không xét” và sinh viên chưa đạt điều kiện học bổng. Các tổng trên luôn tính toàn phạm vi.</p>
   {snapshot.errorCount>0&&<section aria-label="Lỗi dữ liệu sinh viên"><h4>Các dữ liệu cần kiểm tra</h4><p>{snapshot.errorCount>100?'Hiển thị 100 lỗi đầu tiên. ':''}Bổ sung hoặc sửa dữ liệu tại nguồn rồi kiểm tra lại; không nhập thay tại màn hình này.</p><ul>{snapshot.errors.map((e,i)=><li key={i}>{snapshot.students.find(s=>s.studentId===e.studentId)?.mssv??(e.studentId?'Sinh viên ngoài trang đang xem':'Toàn phạm vi')} · {dataDiagnostic(e.field,e.code)}</li>)}</ul></section>}
   <label className={styles.studentFilter}><input type="checkbox" checked={onlyNull} onChange={e=>{setOnlyNull(e.target.checked);setPage(0);}}/><span>Chỉ xem sinh viên Không xét do chưa có ĐTBHB</span></label>
  </>}
  {(snapshot||current?.error)&&<section className={styles.studentList} aria-label="Danh sách sinh viên tại kỳ xét" aria-busy={loading}>
   {loading?<p role="status" className={styles.listStatus}>Đang tải danh sách sinh viên…</p>:data?<>
   <p role="status">{data.totalElements} sinh viên trong danh sách đang xem</p>
   {data.students.length===0?<p>Không có sinh viên phù hợp với bộ lọc này.</p>:<div className={`${styles.tableScroll} ${styles.studentTable}`} role="region" aria-label="Dữ liệu sinh viên" tabIndex={0}><table className={styles.table}><thead><tr><th scope="col">MSSV · Họ tên</th><th scope="col">Nhóm · CTĐT</th><th scope="col">ĐTBHB</th><th scope="col">ĐRL</th><th scope="col">Đủ ĐK tốt nghiệp</th><th scope="col">Học phí đã nộp (VND)</th><th scope="col">Học phần</th><th scope="col">Ghi chú</th></tr></thead><tbody>{data.students.map(s=>{const g=round.scope.groups.find(g=>g.cohortId===s.cohortId&&g.internalMajorId===s.internalMajorId),p=g?.programmes.find(p=>p.id===s.programmeId);return <tr key={s.studentId}><td>{s.mssv??'Thiếu MSSV'}<br/>{s.fullName??'Thiếu họ tên'}</td><td>{g?groupLabel(g):'Chưa xác định nhóm'}<br/>{p?`${p.code} · ${p.name}`:'Chưa xác định CTĐT'}</td><td>{s.academicAverage===null?'Chưa có':exactDecimal(s.academicAverage)}</td><td>{s.conductScore===null?'Chưa có':exactDecimal(s.conductScore)}</td><td>{s.graduationEligible===null?'Chưa có':s.graduationEligible?'Có':'Không'}</td><td>{exactDecimal(s.tuition)}</td><td>{s.courseCount}</td><td>{s.notAssessedReason??'Chưa chạy xét điều kiện'}</td></tr>;})}</tbody></table></div>}

   </>:current?.error?<p>Chưa tải được danh sách. Chọn một trang hoặc kiểm tra lại dữ liệu để thử lại.</p>:null}
  </section>}
  {pagination?.filter===filterKey&&<HocBongPagination page={page} total={pagination.total} size={pagination.size} busy={loading||blocked} label="Phân trang dữ liệu sinh viên" onChange={setPage}/>}
 </section>;
}
