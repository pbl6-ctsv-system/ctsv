import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {Button} from '../../../shared/ui/Button';
import {Alert} from '../../../shared/ui/Alert';
import {listResults,readResult} from '../api/runs';
import {exactDecimal} from '../api/data-presentation.mjs';
import {groupKey} from '../api/group-contract.mjs';
import {groupLabel} from './GroupScopePicker';
import type {ResultPage,ResultDetail,ResultStatus,RunResult} from '../types/run';
import {runMessage} from '../hooks/useRunController';
import styles from './RunAssessment.module.css';
export const resultStatus=(s:string)=>({DAT:'Đủ điều kiện',KHONG_DAT:'Không đạt',KHONG_XET:'Không xét'}[s]??s);
const conditionNames:Record<string,string>={ACADEMIC_AVERAGE_MIN:'Điểm trung bình học bổng',CONDUCT_SCORE_MIN:'Điểm rèn luyện',COURSE_FINAL_GRADE_MIN:'Điểm tổng kết học phần (gồm học lại)',GRADUATION_ELIGIBLE:'Đủ điều kiện tốt nghiệp',PROGRAM_TYPE:'Loại CTĐT'};
const text=(v:string|null)=>v===null?'Không có':/^-?\d+(\.\d+)?$/.test(v)?exactDecimal(v):({true:'Có',false:'Không',CN:'Cử nhân',KS:'Kỹ sư'}[v]??v);
export function RunResults({client,roundId,runId,onForbidden}:{client:AuthClient;roundId:string;runId:string;onForbidden:()=>void}){
 const [page,setPage]=useState(0),[status,setStatus]=useState(''),[group,setGroup]=useState(''),[tick,setTick]=useState(0),[state,setState]=useState<{key:string;data:ResultPage|null;error:string}|null>(null),[chosen,setChosen]=useState<string|null>(null),[detail,setDetail]=useState<ResultDetail|null>(null),[detailError,setDetailError]=useState('');
 const [knownGroups,setKnownGroups]=useState<ResultPage['groups']>([]);
 const returnFocus=useRef<HTMLButtonElement|null>(null);
 const hash=useRef<string|null>(null),detailAbort=useRef<AbortController|null>(null),heading=useRef<HTMLHeadingElement>(null),callbacks=useRef({onForbidden});callbacks.current={onForbidden};
 const key=JSON.stringify([runId,page,status,group,tick]),current=state?.key===key?state:null,data=current?.data;
 useEffect(()=>{const abort=new AbortController();setState(null);setChosen(null);setDetail(null);setDetailError('');detailAbort.current?.abort();
  const [cohortId,internalMajorId]=group.split(':');void listResults(client,roundId,runId,{page,status:status?status as ResultStatus:undefined,...(group?{cohortId,internalMajorId}:{})},abort.signal).then(v=>{if(abort.signal.aborted)return;if(hash.current&&v.resultHash!==hash.current)throw new Error('Phiên kết quả trả về không khớp. Hãy đọc lại lần xét.');hash.current=v.resultHash;setKnownGroups(v.groups);setState({key,data:v,error:''});}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setState({key,data:null,error:runMessage(e)});}});return()=>abort.abort();
 },[client,roundId,runId,page,status,group,tick,key]);
 useEffect(()=>()=>detailAbort.current?.abort(),[]);
 useEffect(()=>{if(detail)heading.current?.focus();},[detail]);
 async function inspect(row:RunResult){detailAbort.current?.abort();const abort=new AbortController();detailAbort.current=abort;setChosen(row.id);setDetail(null);setDetailError('');try{const d=await readResult(client,roundId,runId,row.id,data!.resultHash,abort.signal);if(!abort.signal.aborted)setDetail(d);}catch(e){if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setDetailError(runMessage(e));}}}
 return <section className={styles.results} aria-label="Kết quả của lần xét"><h4>Kết quả tự động</h4><p className={styles.muted}>Giữ toàn bộ sinh viên trong lần xét. Đây là kết quả tự động, chưa phải quyết định cấp sau Hội đồng.</p>
  {current?.error&&<><Alert>{current.error}</Alert><Button variant="secondary" onClick={()=>setTick(n=>n+1)}>Đọc lại kết quả</Button></>}
  {!current&&<p role="status">Đang đọc kết quả đã hoàn tất…</p>}
  {knownGroups.length>0&&<>
   <div className={styles.groupTotals}>{knownGroups.map(g=><section key={groupKey(g.group)} aria-label={'Tổng hợp '+groupLabel(g.group)}><h5>{groupLabel(g.group)}</h5><p>{g.studentCount} sinh viên · {g.eligibleCount} đủ điều kiện · {g.failedCount} không đạt · {g.notAssessedCount} không xét</p><dl className={styles.facts}><div><dt>Toàn bộ học phí</dt><dd>{exactDecimal(g.totalTuition)} VND</dd></div><div><dt>Ngân sách đã dùng xét</dt><dd>{exactDecimal(g.budget)} VND</dd></div><div><dt>Tổng tiền tự động</dt><dd>{exactDecimal(g.totalAmount)} VND</dd></div></dl></section>)}</div>
   <div className={styles.toolbar}><label>Trạng thái kết quả<select value={status} onChange={e=>{setStatus(e.target.value);setPage(0);}}><option value="">Tất cả sinh viên</option><option value="DAT">Đủ điều kiện</option><option value="KHONG_DAT">Không đạt</option><option value="KHONG_XET">Không xét</option></select></label><label>Nhóm kết quả<select value={group} onChange={e=>{setGroup(e.target.value);setPage(0);}}><option value="">Tất cả nhóm</option>{knownGroups.map(g=><option key={groupKey(g.group)} value={groupKey(g.group)}>{groupLabel(g.group)}</option>)}</select></label></div>
  </>}
  {data&&<>
   <p role="status">{data.totalElements} sinh viên trong danh sách đang xem</p>
   {data.items.length===0?<p>Không có sinh viên phù hợp bộ lọc.</p>:<div className={styles.tableScroll} role="region" aria-label="Kết quả sinh viên" tabIndex={0}><table><thead><tr><th scope="col">MSSV · Họ tên</th><th scope="col">Nhóm · CTĐT</th><th scope="col">ĐTBHB · ĐRL</th><th scope="col">Kết quả · Mức</th><th scope="col">Tiền tự động (VND)</th><th scope="col">Căn cứ</th></tr></thead><tbody>{data.items.map(r=>{const g=data.groups.find(g=>groupKey(g.group)===groupKey(r))!,p=g.group.programmes.find(p=>p.id===r.programmeId);return <tr key={r.id}><td>{r.studentNumber??'Chưa có MSSV'}<br/>{r.studentName??'Chưa có họ tên'}</td><td>{groupLabel(g.group)}<br/>{p?.name??p?.code??'CTĐT'}</td><td>{text(r.academicAverage)} · {text(r.conductScore)}</td><td>{resultStatus(r.status)}{r.level?' · '+r.level:''}{r.displayOrder!==null&&<small>Thứ tự trong nhóm: {r.displayOrder}</small>}{r.reason&&<small>{r.reason}</small>}</td><td>{r.automaticAmount===null?'Không tính tiền':exactDecimal(r.automaticAmount)}</td><td><Button variant="secondary" aria-label={'Xem căn cứ '+(r.studentNumber??r.studentName??r.id)} onClick={e=>{returnFocus.current=e.currentTarget;void inspect(r);}}>Xem căn cứ</Button></td></tr>;})}</tbody></table></div>}
   <nav className={styles.toolbar} aria-label="Phân trang kết quả"><Button variant="secondary" disabled={page===0} onClick={()=>setPage(n=>n-1)}>Kết quả trang trước</Button><span>Trang {page+1} / {Math.max(1,Math.ceil(data.totalElements/20))}</span><Button variant="secondary" disabled={(page+1)*20>=data.totalElements||page>=5000} onClick={()=>setPage(n=>n+1)}>Kết quả trang sau</Button></nav>
  </>}
  {chosen&&!detail&&!detailError&&<p role="status">Đang đọc căn cứ sinh viên…</p>}{detailError&&<Alert>{detailError}</Alert>}
  {detail&&<section className={styles.evidence} aria-label="Căn cứ xét sinh viên"><div className={styles.toolbar}><h4 ref={heading} tabIndex={-1}>Căn cứ xét · {detail.result.studentNumber??detail.result.studentName}</h4><Button variant="secondary" onClick={()=>{setChosen(null);setDetail(null);returnFocus.current?.focus();}}>Đóng căn cứ</Button></div><p>{detail.result.studentName} · {resultStatus(detail.result.status)}{detail.result.level?' · Mức '+detail.result.level:''}</p>{detail.result.reason&&<p>{detail.result.reason}</p>}
   {detail.conditions.length===0?<p>{detail.result.status==='KHONG_XET'?'Không đánh giá tiếp điều kiện vì chưa có điểm trung bình học bổng.':'Phiên quy tắc này không có điều kiện đầu vào cần kiểm. Kết quả phân loại vẫn được đối chiếu theo ngưỡng học bổng.'}</p>:<div className={styles.tableScroll}><table><thead><tr><th>Điều kiện</th><th>Giá trị đã dùng</th><th>Ngưỡng</th><th>Kết quả kiểm</th></tr></thead><tbody>{detail.conditions.map(c=><tr key={c.ma}><td>{conditionNames[c.ma]??'Điều kiện học bổng'}</td><td>{text(c.thucTe)}</td><td>{text(c.nguong)}</td><td>{c.ketQua==='KHONG_AP_DUNG'?'Không áp dụng':c.ketQua==='DAT'?'Đạt':'Không đạt'}</td></tr>)}</tbody></table></div>}
   {detail.classification.length>0&&<><h5>Đối chiếu phân loại</h5><ul>{detail.classification.map(c=><li key={c.loai}>Mức {c.loai}: ĐTBHB từ {text(c.diemHocBongToiThieu)}, ĐRL từ {c.diemRenLuyenToiThieu} · {c.dat?'Đạt':'Không đạt'}</li>)}</ul></>}
   {detail.amountBasis&&<><h5>Căn cứ tính tiền</h5><p>Học phí {exactDecimal(detail.amountBasis.tuition)} VND × hệ số {text(detail.amountBasis.multiplier)} = {exactDecimal(detail.amountBasis.unrounded)} VND. Làm tròn HALF_UP tới đồng: {exactDecimal(detail.amountBasis.rounded)} VND.</p></>}
  </section>}
 </section>;
}
