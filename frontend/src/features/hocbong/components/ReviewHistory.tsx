import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import type {Review,ReviewHistoryPage} from '../types/review';
import {readReviewHistory} from '../api/review';
import {reviewTitle} from '../api/review-label.mjs';
import {reviewMessage} from '../hooks/useReviewCommand';
import {HocBongDialog} from './HocBongDialog';
import {HocBongPagination} from './HocBongPagination';
import {HocBongButton as Button} from './HocBongButton';
import {HocBongStatus} from './HocBongStatus';
import {reviewDate,reviewLabels} from './ReviewDetail';
import styles from '../pages/KiemTraPage.module.css';

export function ReviewHistory({client,review,onClose,onInspect,onForbidden}:{client:AuthClient;review:Review;onClose:()=>void;onInspect:(id:string)=>void;onForbidden:()=>void}){
 const [page,setPage]=useState(0),[data,setData]=useState<ReviewHistoryPage|null>(null),[error,setError]=useState(''),[tick,setTick]=useState(0);
 useEffect(()=>{const a=new AbortController();setData(null);setError('');
  void readReviewHistory(client,review.id,review.roundId,review.runId,page,a.signal).then(v=>{if(!a.signal.aborted)setData(v);})
   .catch(e=>{if(!a.signal.aborted){setError(reviewMessage(e));if(e instanceof ApiError&&e.status===403)onForbidden();}});
  return()=>a.abort();
 },[client,review.id,review.roundId,review.runId,page,tick]);
 return <HocBongDialog size="wide" title="Lịch sử kiểm tra" onClose={onClose} error={error}>
  <p>{reviewTitle(review)}</p><p>Mỗi vòng giữ đúng danh sách và biên bản đã gửi. Mở hồ sơ để xem căn cứ và PDF của vòng đó.</p>
  {!data&&!error&&<p role="status">Đang tải lịch sử kiểm tra…</p>}
  {error&&<Button icon="reload" variant="secondary" onClick={()=>setTick(n=>n+1)}>Thử tải lịch sử</Button>}
  {data&&<><p role="status">{data.totalElements} vòng gửi</p>
   <div className={styles.table} role="region" aria-label="Các vòng kiểm tra" tabIndex={0}><table><thead><tr>{['Vòng gửi','Gửi lúc','Trạng thái','Xử lý lúc','Nội dung cần sửa','Thao tác'].map(x=><th key={x}>{x}</th>)}</tr></thead>
    <tbody>{data.items.map((v,i)=><tr key={v.id}><td>Vòng {data.totalElements-page*data.size-i}{v.id===data.latestReviewId&&<><br/><strong>Mới nhất</strong></>}</td><td>{reviewDate(v.submittedAt)}</td><td><HocBongStatus tone={v.state==='confirmed'?'success':v.state==='changes_requested'?'warning':'info'}>{reviewLabels[v.state]}</HocBongStatus></td><td>{v.reviewedAt?reviewDate(v.reviewedAt):'—'}</td><td className={styles.reason}>{v.reason??'—'}</td><td><button type="button" className={styles.link} aria-label={'Xem hồ sơ vòng '+(data.totalElements-page*data.size-i)} onClick={()=>onInspect(v.id)}>Xem hồ sơ</button></td></tr>)}</tbody>
   </table></div>
   <HocBongPagination page={page} size={20} total={data.totalElements} label="Phân trang lịch sử kiểm tra" onChange={setPage}/>
  </>}
 </HocBongDialog>;
}
