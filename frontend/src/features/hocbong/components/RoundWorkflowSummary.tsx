import {useContext,useEffect,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import type {GroupedRound} from '../types/grouped-round';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {readRun} from '../api/runs';
import {readCouncilContext} from '../api/council';
import {listExports} from '../api/ban-xuat';
import {readReviewContext} from '../api/review';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from './HocBongButton';
import type {RoundScreen} from './RoundPreparation';
import styles from './RoundPreparation.module.css';

type Steps={run:string;export:string;council:string;review:string;error?:string};
const empty:Steps={run:'Chưa có lần xét.',export:'Chọn một lần xét hoàn tất để lập danh sách.',council:'Chọn một lần xét hoàn tất để lập hoặc xem kết quả.',review:'Chưa đọc hồ sơ kiểm tra.'};
export function RoundWorkflowSummary({client,round,latestRunId,loading,onNavigate,onForbidden}:{client:AuthClient;round:GroupedRound;latestRunId:string|null|undefined;loading:boolean;onNavigate:(screen:RoundScreen,runId?:string|null)=>void;onForbidden:()=>void}){
 const permissions=useContext(HocBongPermissions),mayReview=permissions.some(p=>['hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm'].includes(p)),mayReadContext=permissions.includes('hocbong.kkht.decision.manage');
 const [steps,setSteps]=useState<Steps>(empty),[completed,setCompleted]=useState(false);
 useEffect(()=>{const abort=new AbortController();setCompleted(false);if(!latestRunId){setSteps(empty);return()=>abort.abort();}setSteps({run:'Đang đọc lần xét…',export:'Đang đọc…',council:'Đang đọc…',review:'Đang đọc…'});
  void (async()=>{try{const run=await readRun(client,round.id,latestRunId,abort.signal);if(abort.signal.aborted)return;if(!run.resultAvailable){setSteps({...empty,run:'Lần xét '+run.runNumber+' chưa có kết quả hoàn tất.'});return;}setCompleted(true);
   const [exports,council,review]=await Promise.allSettled([listExports(client,round.id,run.id,0,abort.signal),readCouncilContext(client,round.id,run.id,abort.signal),mayReadContext?readReviewContext(client,round.id,run.id,abort.signal):Promise.resolve(null)]);if(abort.signal.aborted)return;
   for(const value of [exports,council])if(value.status==='rejected'&&value.reason instanceof ApiError&&value.reason.status===403){onForbidden();return;}
   const current=review.status==='fulfilled'?review.value?.current:null;
   setSteps({run:'Lần xét '+run.runNumber+' đã hoàn tất.',export:exports.status==='fulfilled'?(exports.value.totalElements?exports.value.totalElements+' bản xuất đã lưu.':'Chưa lưu bản xuất trước họp.'):'Chưa đọc được lịch sử bản xuất.',council:council.status==='fulfilled'?(council.value.current?'Đã lưu phiên Hội đồng '+council.value.current.number+'.':'Chưa lưu bản nháp Hội đồng.'):'Chưa đọc được phiên Hội đồng.',review:current?({submitted:'Đang chờ Phó phòng kiểm tra.',changes_requested:'Phó phòng đã yêu cầu sửa.',confirmed:'Phó phòng đã xác nhận kết quả.'}[current.state]):round.status==='reviewing'?'Đợt đang được kiểm tra.':round.status==='confirmed'?'Đợt đã được xác nhận.':review.status==='rejected'?'Chưa đọc được trạng thái kiểm tra.':'Đợt đang soạn; xem hồ sơ đã gửi để đối chiếu.'});
  }catch(e){if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)onForbidden();setSteps({...empty,run:'Chưa đọc được trạng thái lần xét.',error:'Mở Chạy xét và lịch sử để tải lại trạng thái; không tự suy rằng chưa chạy.'});}}})();return()=>abort.abort();
 },[client,round.id,round.status,latestRunId,mayReadContext,onForbidden]);
 return <>
  <li className={styles.step}><h4>Xuất trước Hội đồng</h4><div className={styles.details}><p>{loading?'Đang đọc ngữ cảnh…':steps.run}</p><p>{steps.export}</p>{steps.error&&<p>{steps.error}</p>}</div><Button variant="secondary" onClick={()=>onNavigate(completed?'xuat-truoc-hoi-dong':'chay-xet',latestRunId??null)}>{completed?'Xem danh sách xuất':'Chọn lần xét'}</Button></li>
  <li className={styles.step}><h4>Kết quả Hội đồng</h4><div className={styles.details}><p>{steps.council}</p><p>Đối chiếu Cấp/Không cấp và tiền cuối trước khi gửi kiểm tra.</p></div><Button variant="secondary" onClick={()=>onNavigate(completed?'ket-qua-hoi-dong':'chay-xet',latestRunId??null)}>{completed?'Xem kết quả Hội đồng':'Chọn lần xét'}</Button></li>
  {mayReview&&<li className={styles.step}><h4>Kiểm tra kết quả</h4><div className={styles.details}><p>{steps.review}</p><p>Phó phòng xác nhận kết quả. Ký và công bố là các bước riêng.</p></div><a href="/quan-ly/hoc-bong/kiem-tra">Theo dõi hồ sơ đã gửi</a></li>}
 </>;
}
