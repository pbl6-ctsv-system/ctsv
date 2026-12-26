import {HocBongColumnLabel} from './HocBongColumnLabel';
import {AcademicEvidence,AssessmentReviewFlag} from './AcademicEvidence';
import warnings from './AssessmentWarnings.module.css';
import {TuitionEvidence} from './TuitionEvidence';
import {StudentTableRegion} from './StudentTableRegion';
import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from './HocBongButton';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {listResults,readResult} from '../api/runs';
import {exactDecimal} from '../api/data-presentation.mjs';
import {resultGroupKey as groupKey} from '../api/group-contract.mjs';
import {groupLabel} from './GroupScopePicker';
import type {ResultPage,ResultDetail,ResultStatus,RunResult} from '../types/run';
import {runMessage} from '../hooks/useRunController';
import styles from './RunAssessment.module.css';
import {HocBongPagination} from './HocBongPagination';
import {HocBongDialog} from './HocBongDialog';
export const resultStatus=(s:string)=>({DAT:'Đủ điều kiện',KHONG_DAT:'Không đạt',KHONG_XET:'Không xét'}[s]??s);
const conditionNames:Record<string,string>={ACADEMIC_AVERAGE_MIN:'Điểm trung bình học bổng',CONDUCT_SCORE_MIN:'Điểm rèn luyện',COURSE_FINAL_GRADE_MIN:'Điểm tổng kết học phần (môn thấp nhất)',GRADUATION_ELIGIBLE:'Đủ điều kiện tốt nghiệp',PROGRAM_TYPE:'Loại CTĐT'};
const text=(v:string|null)=>v===null?'Không có':/^-?\d+(\.\d+)?$/.test(v)?exactDecimal(v):({true:'Có',false:'Không',CN:'Cử nhân',KS:'Kỹ sư'}[v]??v);
export function RunResults({client,roundId,runId,onForbidden}:{client:AuthClient;roundId:string;runId:string;onForbidden:()=>void}){
 const [page,setPage]=useState(0),[status,setStatus]=useState(''),[group,setGroup]=useState(''),[tick,setTick]=useState(0),[state,setState]=useState<{key:string;data:ResultPage|null;error:string}|null>(null),[chosen,setChosen]=useState<string|null>(null),[detail,setDetail]=useState<ResultDetail|null>(null),[detailError,setDetailError]=useState('');
 const [showTotals,setShowTotals]=useState(false),[needsReview,setNeedsReview]=useState(false),[search,setSearch]=useState(''),[name,setName]=useState('');
 useEffect(()=>{const value=search.trim();if(value===name)return;const timer=setTimeout(()=>{setName(value);setPage(0);},300);return()=>clearTimeout(timer);},[search,name]);
 const [knownGroups,setKnownGroups]=useState<ResultPage['groups']>([]);
 const [pagination,setPagination]=useState<{filter:string;total:number;size:number}|null>(null);const filterKey=JSON.stringify([runId,status,group,name,needsReview]);
 const hash=useRef<string|null>(null),detailAbort=useRef<AbortController|null>(null),callbacks=useRef({onForbidden});callbacks.current={onForbidden};
 const key=JSON.stringify([runId,page,status,group,name,needsReview,tick]),current=state?.key===key?state:null,data=current?.data;
 useEffect(()=>{const abort=new AbortController();setState(null);setShowTotals(false);setChosen(null);setDetail(null);setDetailError('');detailAbort.current?.abort();
  const [cohortId,groupId]=group.split(':');void listResults(client,roundId,runId,{page,q:name,needsReview,status:status?status as ResultStatus:undefined,...(group?{cohortId,groupId}:{})},abort.signal).then(v=>{if(abort.signal.aborted)return;if(hash.current&&v.resultHash!==hash.current)throw new Error('Phiên kết quả trả về không khớp. Hãy tải lại lần xét.');hash.current=v.resultHash;setKnownGroups(v.groups);setPagination({filter:filterKey,total:v.totalElements,size:v.size});setState({key,data:v,error:''});}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setState({key,data:null,error:runMessage(e)});}});return()=>abort.abort();
 },[client,roundId,runId,page,status,group,name,needsReview,tick,key]);
 useEffect(()=>()=>detailAbort.current?.abort(),[]);
 function closeDetail(){detailAbort.current?.abort();setChosen(null);setDetail(null);setDetailError('');}
 async function inspect(row:RunResult){detailAbort.current?.abort();const abort=new AbortController();detailAbort.current=abort;setChosen(row.id);setDetail(null);setDetailError('');try{const d=await readResult(client,roundId,runId,row.id,data!.resultHash,abort.signal);if(!abort.signal.aborted)setDetail(d);}catch(e){if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setDetailError(runMessage(e));}}}
 return <section className={styles.results} aria-label="Kết quả của lần xét"><div className={styles.resultsHeader}><div className={styles.resultTitle}><h4>Kết quả tự động</h4><span className={styles.currency}>Đơn vị: VND</span></div>{knownGroups.length>0&&<Button variant="secondary" className={styles.summaryAction} aria-label="Xem tổng hợp các nhóm" onClick={()=>setShowTotals(true)}>Tổng hợp nhóm</Button>}</div>
  {current?.error&&<><Alert>{current.error}</Alert><Button icon="reload" variant="secondary" onClick={()=>setTick(n=>n+1)}>Tải lại kết quả</Button></>}
  {!current&&<p role="status">Đang đọc kết quả đã hoàn tất…</p>}
  {knownGroups.length>0&&<>
   {showTotals&&<HocBongDialog title="Tổng hợp nhóm của lần xét" onClose={()=>setShowTotals(false)}><div className={styles.groupTotals}>{knownGroups.map(g=><section key={groupKey(g.group)} aria-label={'Tổng hợp '+groupLabel(g.group)}><h5>{groupLabel(g.group)}</h5><p>{g.studentCount} sinh viên · {g.eligibleCount} đủ điều kiện · {g.failedCount} không đạt · {g.notAssessedCount} không xét</p><dl className={styles.facts}><div><dt>Toàn bộ học phí</dt><dd>{exactDecimal(g.totalTuition)} VND</dd></div><div><dt>Ngân sách đã dùng xét</dt><dd>{exactDecimal(g.budget)} VND</dd></div><div><dt>Tổng tiền tự động</dt><dd>{exactDecimal(g.totalAmount)} VND</dd></div></dl></section>)}</div></HocBongDialog>}
   <div className={styles.toolbar} data-hb-filter-panel role="group" aria-label="Bộ lọc kết quả tự động"><label className={styles.nameSearch}>Tìm theo tên sinh viên<input type="search" placeholder="Nhập tên sinh viên…" maxLength={100} value={search} onChange={e=>setSearch(e.target.value)}/></label><label>Trạng thái kết quả<select value={status} onChange={e=>{setStatus(e.target.value);setPage(0);}}><option value="">Tất cả sinh viên</option><option value="DAT">Đủ điều kiện</option><option value="KHONG_DAT">Không đạt</option><option value="KHONG_XET">Không xét</option></select></label><label>Nhóm kết quả<select value={group} onChange={e=>{setGroup(e.target.value);setPage(0);}}><option value="">Tất cả nhóm</option>{knownGroups.map(g=><option key={groupKey(g.group)} value={groupKey(g.group)}>{groupLabel(g.group)}</option>)}</select></label></div>
   <div className={warnings.quickFilters}><label><input type="checkbox" checked={status==='KHONG_XET'} onChange={e=>{setStatus(e.target.checked?'KHONG_XET':'');setPage(0);}}/>Chỉ xem sinh viên Không xét</label><Button variant="secondary" tone="warning" aria-pressed={needsReview} onClick={()=>{setNeedsReview(v=>!v);setPage(0);}}>Cần xem xét</Button></div>
  </>}
  {data&&<>
   <p role="status">{data.totalElements} sinh viên trong danh sách đang xem</p>
   {data.items.length===0?<p>Không có sinh viên phù hợp bộ lọc.</p>:<StudentTableRegion className={`${styles.tableScroll} ${styles.studentTable}`} label="Kết quả sinh viên"><table>
    <colgroup>{['orderColumn','studentNumberColumn','studentNameColumn','classColumn','cohortColumn','programmeColumn','facultyColumn','scoreColumn','conductColumn','resultColumn','levelColumn','amountColumn','evidenceColumn'].map(c=><col key={c} className={styles[c]}/>)}</colgroup>
    <thead><tr>{['Thứ tự','MSSV','Họ tên','Lớp','Khóa','CTĐT','Khoa','ĐTBHB','ĐRL','Kết quả','HB Loại','Giá trị HB','Căn cứ'].map(label=><th scope="col" key={label} data-hb-numeric={['ĐTBHB','ĐRL','Giá trị HB'].includes(label)||undefined} data-hb-sticky={label==='MSSV'?'id':label==='Họ tên'?'name':label==='Căn cứ'?'actions':undefined}><HocBongColumnLabel label={label}/></th>)}</tr></thead>
    <tbody>{data.items.map(r=>{const g=data.groups.find(g=>groupKey(g.group)===groupKey(r))!.group,p=g.programmes.find(p=>p.id===r.programmeId);return <tr key={r.id} className={r.needsReview?warnings.row:undefined} data-hb-needs-review={r.needsReview||undefined}>
     <td className={styles.order}>{r.displayOrder??'—'}</td><td data-hb-sticky="id" className={styles.identifier}>{r.studentNumber??'Chưa có MSSV'}</td><td data-hb-sticky="name">{r.studentName??'Chưa có họ tên'}</td><td>{r.className??'—'}</td><td className={styles.identifier}>{g.cohortCode??(g.admissionYear===null?'Chưa có Khóa':String(g.admissionYear))}</td><td>{p?.name??p?.code??'Chưa có CTĐT'}</td><td>{g.facultyName??g.facultyCode??'Chưa có Khoa'}</td>
     <td className={styles.score}>{text(r.academicAverage)}</td><td className={styles.score}>{text(r.conductScore)}</td><td><span className={styles.resultFlag} data-hb-result={r.status}>{resultStatus(r.status)}</span>{r.reason&&<small>{r.reason}</small>}{r.needsReview&&<AssessmentReviewFlag student={r.studentNumber??r.studentName??r.id} onInspect={()=>void inspect(r)}/>}</td><td className={styles.order}>{r.level??'—'}</td><td className={styles.amount}>{r.automaticAmount===null?(r.status==='DAT'?'Chưa tính được':'Không tính tiền'):exactDecimal(r.automaticAmount)}</td><td data-hb-sticky="actions"><Button variant="secondary" className={styles.evidenceAction} aria-label={'Xem căn cứ '+(r.studentNumber??r.studentName??r.id)} onClick={()=>void inspect(r)}>Xem</Button></td>
    </tr>;})}</tbody></table></StudentTableRegion>}


  </>}
  {pagination?.filter===filterKey&&<HocBongPagination page={page} total={pagination.total} size={pagination.size} busy={!current} label="Phân trang kết quả" onChange={setPage}/>}
  {chosen&&<HocBongDialog size="wide" title="Căn cứ xét sinh viên" onClose={closeDetail} error={detailError} footer={<Button variant="secondary" onClick={closeDetail}>Đóng</Button>}>
   {!detail&&!detailError&&<p role="status">Đang đọc căn cứ sinh viên…</p>}{detailError&&<Button icon="reload" variant="secondary" onClick={()=>{const row=data?.items.find(r=>r.id===chosen);if(row)void inspect(row);}}>Tải lại căn cứ</Button>}
  {detail&&<section className={styles.evidence} data-hb-modal-evidence aria-label="Căn cứ xét sinh viên"><h4>Căn cứ xét · {detail.result.studentNumber??detail.result.studentName}</h4><p>{detail.result.studentName} · {resultStatus(detail.result.status)}{detail.result.level?' · Mức '+detail.result.level:''}</p>{detail.result.reason&&<p>{detail.result.reason}</p>}
   {detail.conditions.length===0?<p>{detail.result.status==='KHONG_XET'?'Xem lý do Không xét bên dưới.':'Xếp loại theo ngưỡng học bổng.'}</p>:<div className={styles.tableScroll}><table><thead><tr><th>Điều kiện</th><th>Giá trị đã dùng</th><th>Ngưỡng</th><th>Kết quả kiểm</th></tr></thead><tbody>{detail.conditions.map(c=><tr key={c.ma}><td>{conditionNames[c.ma]??'Điều kiện học bổng'}</td><td>{text(c.thucTe)}</td><td>{text(c.nguong)}</td><td>{c.ketQua==='CANH_BAO'?'Chưa đủ dữ liệu môn — cần xem xét':c.ketQua==='KHONG_AP_DUNG'?'Không áp dụng':c.ketQua==='DAT'?'Đạt':'Không đạt'}</td></tr>)}</tbody></table></div>}
   {detail.classification.length>0&&<><h5>Đối chiếu phân loại</h5><ul>{detail.classification.map(c=><li key={c.loai}>Mức {c.loai}: ĐTBHB từ {text(c.diemHocBongToiThieu)}, ĐRL từ {c.diemRenLuyenToiThieu} · {c.dat?'Đạt':'Không đạt'}</li>)}</ul></>}
   <AcademicEvidence value={detail.sourceBasis.academic}/><TuitionEvidence value={detail.sourceBasis.tuition}/>{detail.amountBasis?.stage==='AMOUNT_UNAVAILABLE'&&<p>Chưa tính được giá trị học bổng vì học phí phải nộp thiếu hoặc không lớn hơn 0.</p>}{detail.amountBasis&&detail.amountBasis.stage!=='AMOUNT_UNAVAILABLE'&&<><h5>Căn cứ tính tiền</h5><p>Học phí {detail.amountBasis.formula==='TUITION_DUE'?'phải nộp':'đã nộp'} {exactDecimal(detail.amountBasis.tuition)} VND × hệ số {text(detail.amountBasis.multiplier)} = {exactDecimal(detail.amountBasis.rounded)} VND (làm tròn đến đồng).</p></>}
  </section>}
  </HocBongDialog>}
 </section>;
}
