import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {base} from '../supplements/api';
import {SUPPLEMENT_MEDIA} from '../supplements/supplement-model.mjs';
import {parseApplicationContext,formatAcademicScore,academicIssue,type ApplicationContext} from './application-context.mjs';
import styles from './SponsoredProfile.module.css';

/** Supplemental source read: never replaces immutable submitted answers or changes review eligibility. */
export function ApplicationComparison({client,id,management=false,onAccessLost}:{client:AuthClient;id:string;management?:boolean;onAccessLost?:(message:string)=>void}){
 const [data,setData]=useState<ApplicationContext|null>(null),[error,setError]=useState(''),[tick,setTick]=useState(0),[ended,setEnded]=useState(false);
 const owner=client.accountId(),generation=client.sessionGeneration?.();
 useEffect(()=>client.onSessionEnded(()=>{setEnded(true);setData(null);setError('');}),[client]);
 useEffect(()=>{if(ended)return;const c=new AbortController();setData(null);setError('');
  void client.request(base(management)+'/ho-so/'+id+'/doi-chieu',{headers:{Accept:SUPPLEMENT_MEDIA},signal:c.signal}).then(async r=>parseApplicationContext(await r.json(),id)).then(v=>{if(!c.signal.aborted&&owner===client.accountId()&&generation===client.sessionGeneration?.())setData(v);}).catch(e=>{if(c.signal.aborted||owner!==client.accountId()||generation!==client.sessionGeneration?.())return;if(e instanceof ApiError&&[401,403].includes(e.status)){setEnded(true);setData(null);onAccessLost?.('Quyền xem hồ sơ đã thay đổi. Vui lòng đăng nhập lại.');}else setError(e.message??'Chưa đọc được thông tin đối chiếu.');});
  return()=>c.abort();
 },[client,id,management,owner,generation,tick,ended]);
 if(ended)return null;
 return <section className={styles.card} aria-label="Thông tin đối chiếu học bổng"><h3>Thông tin đối chiếu</h3>{error?<Alert>{error}<Button variant="secondary" icon="reload" onClick={()=>setTick(n=>n+1)}>Thử lại thông tin đối chiếu</Button></Alert>:!data?<p role="status">Đang đọc điểm và điều kiện học bổng…</p>:<>
  <dl className={styles.academicFacts}><div><dt>Học kỳ tại ngày nộp hồ sơ</dt><dd>{data.academic.semesterName??'Chưa xác định'}</dd></div><div><dt>ĐTB học tập · hệ 10</dt><dd>{formatAcademicScore(data.academic.average)}</dd></div><div><dt>Điểm rèn luyện</dt><dd>{formatAcademicScore(data.academic.conduct)}</dd></div></dl>
  {academicIssue(data.academic.status)&&<p className={styles.academicWarning}>{academicIssue(data.academic.status)}</p>}
  <p className={styles.hint}>Điểm nguồn hiện tại của học kỳ ứng với ngày nộp ban đầu ({data.academic.referenceDate.split('-').reverse().join('/')}). Đây là thông tin để đối chiếu khi duyệt hồ sơ.</p>
  <details className={styles.noticeComparison} open><summary>Nội dung và điều kiện học bổng</summary><div className={styles.columns}><section><h4>Nội dung học bổng</h4><p className={styles.value}>{data.notice.content}</p></section><section><h4>Điều kiện</h4><p className={styles.value}>{data.notice.conditions}</p></section></div></details>
 </>}</section>;
}
