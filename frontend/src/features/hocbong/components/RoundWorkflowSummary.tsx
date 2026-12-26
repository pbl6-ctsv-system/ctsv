import {useContext,useEffect,useLayoutEffect,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import type {GroupedRound} from '../types/grouped-round';
import {HocBongPermissions} from '../access/HocBongPermissions';
import {readRun} from '../api/runs';
import {readCouncilContext} from '../api/council';
import {listExports} from '../api/ban-xuat';
import {readReviewContext} from '../api/review';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button,HocBongLinkButton} from './HocBongButton';
import type {RoundScreen} from './RoundPreparation';
import styles from './RoundPreparation.module.css';

type Steps={key:string;completed:boolean;hasReview:boolean;exportSaved:boolean;councilSaved:boolean;reviewConfirmed:boolean;run:string;export:string;council:string;review:string;error?:string};
const empty:Steps={key:'',completed:false,hasReview:false,exportSaved:false,councilSaved:false,reviewConfirmed:false,run:'Chưa có lần xét.',export:'Cần hoàn tất chạy xét trước khi lập danh sách.',council:'Cần hoàn tất chạy xét trước khi lập kết quả Hội đồng.',review:'Chưa có hồ sơ gửi kiểm tra.'};
export function RoundWorkflowSummary({client,round,latestRunId,loading,onNavigate,onForbidden,onRunObservation}:{client:AuthClient;round:GroupedRound;latestRunId:string|null|undefined;loading:boolean;onNavigate:(screen:RoundScreen,runId?:string|null)=>void;onForbidden:()=>void;onRunObservation?:(value:{key:string;completed:boolean})=>void}){
 const permissions=useContext(HocBongPermissions),mayReview=permissions.some(p=>['hocbong.kkht.decision.manage','hocbong.kkht.decision.confirm'].includes(p)),mayReadContext=permissions.includes('hocbong.kkht.decision.manage');
 const key=JSON.stringify([round.id,round.status,latestRunId,mayReadContext]);
 const [observed,setSteps]=useState<Steps>(empty);
 const steps=observed.key===key?observed:empty,completed=!loading&&steps.completed;
 useLayoutEffect(()=>{onRunObservation?.({key:JSON.stringify([round.id,round.status,latestRunId??null]),completed});},[onRunObservation,round.id,round.status,latestRunId,completed]);
 const hasReview=!loading&&(steps.hasReview||['reviewing','confirmed'].includes(round.status));
 useEffect(()=>{const abort=new AbortController();if(!latestRunId){setSteps({...empty,key});return()=>abort.abort();}setSteps({...empty,key,run:'Đang đọc lần xét…',export:'Đang đọc…',council:'Đang đọc…',review:'Đang đọc…'});
  void (async()=>{try{const run=await readRun(client,round.id,latestRunId,abort.signal);if(abort.signal.aborted)return;if(!run.resultAvailable){setSteps({...empty,key,run:'Lần xét '+run.runNumber+' chưa có kết quả hoàn tất.'});return;}setSteps({...empty,key,completed:true,run:'Lần xét '+run.runNumber+' đã hoàn tất.',export:'Đang đọc lịch sử bản xuất…',council:'Đang đọc phiên Hội đồng…',review:'Đang đọc hồ sơ kiểm tra…'});
   const [exports,council,review]=await Promise.allSettled([listExports(client,round.id,run.id,0,abort.signal),readCouncilContext(client,round.id,run.id,abort.signal),mayReadContext?readReviewContext(client,round.id,run.id,abort.signal):Promise.resolve(null)]);if(abort.signal.aborted)return;
   for(const value of [exports,council])if(value.status==='rejected'&&value.reason instanceof ApiError&&value.reason.status===403){onForbidden();return;}
   const current=review.status==='fulfilled'?review.value?.current:null;
   setSteps({key,completed:true,hasReview:!!current,exportSaved:exports.status==='fulfilled'&&exports.value.totalElements>0,councilSaved:council.status==='fulfilled'&&!!council.value.current,reviewConfirmed:current?.state==='confirmed'||round.status==='confirmed',run:'Lần xét '+run.runNumber+' đã hoàn tất.',export:exports.status==='fulfilled'?(exports.value.totalElements?exports.value.totalElements+' bản xuất đã lưu.':'Chưa lưu bản xuất trước họp.'):'Chưa đọc được lịch sử bản xuất.',council:council.status==='fulfilled'?(council.value.current?'Đã lưu phiên Hội đồng '+council.value.current.number+'.':'Chưa lưu bản nháp Hội đồng.'):'Chưa đọc được phiên Hội đồng.',review:current?({submitted:'Đang chờ Phó phòng kiểm tra.',changes_requested:'Phó phòng đã yêu cầu sửa.',confirmed:'Phó phòng đã xác nhận kết quả.'}[current.state]):round.status==='reviewing'?'Đợt đang được kiểm tra.':round.status==='confirmed'?'Đợt đã được xác nhận.':review.status==='rejected'?'Chưa đọc được trạng thái kiểm tra.':'Chưa có hồ sơ gửi kiểm tra.'});
  }catch(e){if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)onForbidden();setSteps({...empty,key,run:'Chưa đọc được trạng thái lần xét.',error:'Mở Chạy xét và lịch sử để tải lại trạng thái.'});}}})();return()=>abort.abort();
 },[client,key,round.id,round.status,latestRunId,mayReadContext,onForbidden]);
 return <>
  <li className={styles.step} data-hb-step-complete={!loading&&steps.exportSaved}><h4>Xuất trước Hội đồng</h4><div className={styles.details} id="overview-export-prerequisite"><p>{loading?'Đang tải…':steps.run}</p><p>{steps.export}</p>{steps.error&&<p>{steps.error}</p>}</div><Button variant="secondary" disabled={!completed} aria-describedby="overview-export-prerequisite" title={completed?undefined:'Cần một lần xét đã hoàn tất.'} onClick={()=>{if(completed)onNavigate('xuat-truoc-hoi-dong',latestRunId??null);}}>Xem danh sách xuất</Button></li>
  <li className={styles.step} data-hb-step-complete={!loading&&steps.councilSaved}><h4>Kết quả Hội đồng</h4><div className={styles.details} id="overview-council-prerequisite"><p>{steps.council}</p><p>Đối chiếu Cấp/Không cấp và tiền cuối trước khi gửi kiểm tra.</p></div><Button variant="secondary" disabled={!completed} aria-describedby="overview-council-prerequisite" title={completed?undefined:'Cần một lần xét đã hoàn tất.'} onClick={()=>{if(completed)onNavigate('ket-qua-hoi-dong',latestRunId??null);}}>Xem kết quả Hội đồng</Button></li>
  {mayReview&&<li className={styles.step} data-hb-step-complete={!loading&&steps.reviewConfirmed}><h4>Kiểm tra kết quả</h4><div className={styles.details} id="overview-review-prerequisite"><p>{loading?'Đang tải…':steps.review}</p><p>Phó phòng xác nhận kết quả. Ký và công bố là các bước riêng.</p></div>{hasReview?<HocBongLinkButton variant="primary" href="/quan-ly/hoc-bong/kiem-tra">Theo dõi hồ sơ đã gửi</HocBongLinkButton>:<Button disabled aria-describedby="overview-review-prerequisite" title="Cần có hồ sơ gửi Phó phòng kiểm tra.">Theo dõi hồ sơ đã gửi</Button>}</li>}
 </>;
}
