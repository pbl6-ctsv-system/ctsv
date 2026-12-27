import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from './HocBongButton';
import type {GroupedRound} from '../types/grouped-round';
import type {FundList} from '../types/fund';
import type {Observation,FundSummary} from '../types/preparation';
import {preparationSummary} from '../api/preparation.mjs';
import {listFunds} from '../api/funds';
import {AppliedConfiguration} from './RuleConfiguration';
import {GroupSummary} from './GroupScopePicker';
import {GroupFunds,type FundMemory} from './GroupFunds';
import {RunAssessment} from './RunAssessment';
import {HoiDong,type CouncilMemory} from './HoiDong';
import {TruocHoiDong} from './TruocHoiDong';
import {RoundWorkflowSummary} from './RoundWorkflowSummary';
import styles from './RoundPreparation.module.css';
import {useRunController} from '../hooks/useRunController';
export type RoundScreen='overview'|'pham-vi-cau-hinh'|'quy-nhom'|'chay-xet'|'xuat-truoc-hoi-dong'|'ket-qua-hoi-dong';
const fundText:Record<FundSummary['status'],string>={'not-read':'Chưa đọc quỹ','loading':'Đang đọc hoặc xử lý quỹ','current':'Đã đọc','stored':'Đã lưu quỹ','missing':'Có nhóm thiếu số dư đầu kỳ','unconfirmed':'Có nhóm chưa xác nhận quỹ','changed':'Cần đối chiếu và xác nhận lại quỹ','error':'Chưa đọc được quỹ','blocked':'Cần tải lại đợt xét','unknown':'Chưa xác định được kết quả lưu quỹ'};
type Props={councilMemory:(run:string)=>CouncilMemory;screen:RoundScreen;onNavigate:(screen:RoundScreen,runId?:string|null,replace?:boolean)=>void;fundMemory:FundMemory;client:AuthClient;round:GroupedRound;etag:string;onReload:()=>void;onForbidden:()=>void;onBusy:(busy:boolean)=>void;onRunLocked:(locked:boolean)=>void};
export function RoundPreparation({client,round,etag,onReload,onForbidden,onBusy,onRunLocked,screen,onNavigate,fundMemory,councilMemory}:Props){
 const [runObservation,setRunObservation]=useState({key:'',completed:false});
 const [funds,setFunds]=useState<Observation<FundList>>({status:'not-read',value:null});
 const fundObservation=useRef(funds);fundObservation.current=funds;
 const [fundPending,setFundPending]=useState(!!fundMemory.unknownGroupKey),[runPending,setRunPending]=useState(false);
 const busyCallback=useRef(onBusy);busyCallback.current=onBusy;
 const forbiddenCallback=useRef(onForbidden);forbiddenCallback.current=onForbidden;
 useEffect(()=>{
  if(screen!=='overview'||fundObservation.current.status==='blocked')return;
  // An uncertain save still needs the explicit reconciliation in GroupFunds.
  if(fundMemory.unknownGroupKey){setFunds({status:'unknown',value:null});return;}
  const abort=new AbortController();setFunds({status:'loading',value:null});
  void listFunds(client,round,abort.signal).then(value=>{
   if(!abort.signal.aborted)setFunds(value.roundEtag===etag?{status:'current',value}:{status:'blocked',value:null});
  }).catch(error=>{
   if(abort.signal.aborted)return;
   const blocked=error instanceof ApiError&&([412,428].includes(error.status)||['SCOPE_SOURCE_CHANGED','ROUND_NOT_EDITABLE'].includes(error.code));
   setFunds({status:blocked?'blocked':'error',value:null});
   if(error instanceof ApiError&&error.status===403)forbiddenCallback.current();
  });
  return()=>abort.abort();
 },[client,round,etag,screen,fundMemory]);
 useEffect(()=>{busyCallback.current(fundPending);return()=>busyCallback.current(false);},[fundPending]);
 useEffect(()=>{onRunLocked(runPending);return()=>onRunLocked(false);},[runPending,onRunLocked]);
 const runController=useRunController({client,roundId:round.id,etag,onReload,onForbidden,onBusy:setRunPending,onSelect:(id,replace)=>onNavigate('chay-xet',id,replace),tracking:screen==='chay-xet',screenKey:screen});
 const observedRunKey=JSON.stringify([round.id,round.status,runController.context?.latestRunId??null]);
 const runCompleted=runObservation.key===observedRunKey&&runObservation.completed&&!runController.loading;
 const exportRunId=new URLSearchParams(window.location.search).get('lanXetId');
 const summary=preparationSummary(round,etag,funds),blocked=funds.status==='blocked';
 const fundTone=['stored','current'].includes(summary.funds.status)?styles.statusComplete:styles.statusPending;
 const hasRunHistory=!!(runController.context?.latestRunId||runController.context?.activeRunId||runController.intent);
 const canOpenRuns=hasRunHistory||!runController.loading&&!runController.error&&!fundPending&&!fundMemory.unknownGroupKey&&!blocked&&runController.context?.roundEtag===etag&&runController.context.canStart;
 const runBlockedReason=runController.loading?'Đang kiểm tra điều kiện chạy xét…':!runController.context||runController.error||blocked?'Tải lại đợt xét để kiểm tra điều kiện chạy xét.':round.scope.groups.some(g=>g.membershipChanged||g.deleted)?'Cập nhật phạm vi và xác nhận lại quỹ trước khi chạy xét.':runController.context.blockingReasons.includes('FUND_DATA_NOT_READY')||fundMemory.unknownGroupKey?'Xác nhận quỹ của tất cả nhóm trước khi chạy xét.':runController.context.blockingReasons.includes('PREPARED_DATA_NOT_READY')?'Bổ sung hoặc sửa dữ liệu đầu vào trước khi chạy xét.':round.status!=='draft'?'Đợt hiện chỉ đọc và chưa có lịch sử xét.':'Kiểm tra phạm vi, cấu hình và quỹ trước khi chạy xét.';
 return <div className={styles.preparation}>
  {round.status==='draft'&&(screen==='overview'||screen==='pham-vi-cau-hinh')&&round.scope.groups.filter(g=>g.membershipChanged||g.deleted).map(g=><div role="alert" className={styles.groupWarning} key={g.groupId}><strong>Nhóm CTĐT {g.groupName} thuộc đợt xét này {g.deleted?'đã bị xóa':'có sự thay đổi các CTĐT thành viên'}. Kiểm tra ngay!</strong><p>Cập nhật phạm vi, sau đó xác nhận lại quỹ trước khi chạy xét.</p>{screen==='overview'&&<Button variant="secondary" onClick={()=>onNavigate('pham-vi-cau-hinh')}>Kiểm tra ngay</Button>}</div>)}
  {screen==='overview'&&<section className={styles.overview} aria-labelledby="preparation-overview-title"><div className={styles.overviewHeading}><h2 id="preparation-overview-title">Tổng quan chuẩn bị</h2><p className={styles.intro}>Theo dõi dữ liệu đã lưu và mở đúng bước cần xử lý của đợt xét.</p></div>{(round.status!=='draft'||!round.semester.selectable)&&<p className={styles.footnote}>Đợt hoặc kỳ hiện chỉ đọc.</p>}
   <div className={styles.workflowColumns}><section className={styles.workflowGroup} aria-label="Chuẩn bị và chạy xét"><header><h3>Chuẩn bị và chạy xét</h3><p>Chốt đầu vào và tạo kết quả xét tự động.</p></header><ol className={styles.steps}>
    <li className={styles.step} data-hb-step-complete={round.scope.groups.length>0&&!round.scope.groups.some(g=>g.deleted||g.membershipChanged)}><h4>Phạm vi và cấu hình</h4><div className={styles.details}><p className={`${styles.status} ${styles.statusComplete}`}>Đã lưu · {round.scope.groups.length} nhóm · {round.scope.groups.reduce((n,g)=>n+g.programmes.length,0)} CTĐT</p></div><Button variant="secondary" onClick={()=>onNavigate('pham-vi-cau-hinh')}>Xem phạm vi và cấu hình</Button></li>
    <li className={styles.step} data-hb-step-complete={summary.funds.status==='stored'}><h4>Quỹ theo nhóm</h4><div className={styles.details}><p className={`${styles.status} ${fundTone}`}>{fundText[summary.funds.status]}</p>{['stored','missing','unconfirmed','changed'].includes(summary.funds.status)&&<p>Phiên quỹ đã lưu: {summary.funds.storedCount}/{summary.funds.totalCount} nhóm.</p>}{summary.funds.missingBalanceCount>0&&<p>{summary.funds.missingBalanceCount} nhóm cần bổ sung số dư đầu kỳ.</p>}{summary.funds.unconfirmedCount>0&&<p>{summary.funds.unconfirmedCount} nhóm cần xem trước và xác nhận quỹ.</p>}{summary.funds.changedCount>0&&<p>{summary.funds.changedCount} nhóm có thay đổi số dư hoặc CTĐT, cần xác nhận lại quỹ.</p>}</div><Button variant="secondary" onClick={()=>onNavigate('quy-nhom')}>Đến quỹ nhóm</Button></li>
    <li className={styles.step} data-hb-step-complete={runCompleted}><h4>Chạy xét học bổng</h4><div className={styles.details}><p className={styles.status}>{hasRunHistory?'Xem kết quả và lịch sử xét':canOpenRuns?'Đã đủ điều kiện chạy xét':'Chưa thể chạy xét'}</p><p id="overview-run-prerequisite">{canOpenRuns?'Kết quả gồm Đủ điều kiện, Không đạt và Không xét.':runBlockedReason}</p></div><Button variant="secondary" disabled={!canOpenRuns} aria-describedby="overview-run-prerequisite" hint={canOpenRuns?undefined:runBlockedReason} onClick={()=>{if(canOpenRuns)onNavigate('chay-xet',runController.selected);}}>Đến chạy xét và lịch sử</Button></li>
   </ol></section><section className={styles.workflowGroup} aria-label="Hội đồng và kiểm tra"><header><h3>Hội đồng và kiểm tra</h3><p>Chuẩn bị cuộc họp, hoàn thiện và gửi kiểm tra.</p></header><ol start={4} className={styles.steps}>
    <RoundWorkflowSummary onRunObservation={setRunObservation} client={client} round={round} latestRunId={runController.context?.latestRunId} loading={runController.loading} onNavigate={onNavigate} onForbidden={onForbidden}/>
   </ol></section></div>
  </section>}
  {screen==='pham-vi-cau-hinh'&&<div className={styles.savedInputs}><AppliedConfiguration client={client} round={round} onForbidden={onForbidden}/><section className={styles.savedScope} aria-label="Phạm vi đã lưu"><h3>Phạm vi đã lưu</h3><GroupSummary groups={round.scope.groups}/></section></div>}
  {screen==='quy-nhom'&&<div><GroupFunds initiallyBlocked={blocked} memory={fundMemory} client={client} round={round} etag={etag} onReload={onReload} onForbidden={onForbidden} onBusy={setFundPending} onObserve={setFunds} writeLocked={runPending}/></div>}
  {screen==='chay-xet'&&<RunAssessment client={client} round={round} onForbidden={onForbidden} controller={runController} inputBusy={fundPending} onCouncil={id=>onNavigate('ket-qua-hoi-dong',id)} onExport={id=>onNavigate('xuat-truoc-hoi-dong',id)}/>}
  {screen==='ket-qua-hoi-dong'&&(exportRunId?<HoiDong key={exportRunId} memory={councilMemory(exportRunId)} onWorkflowChanged={onReload} client={client} roundId={round.id} runId={exportRunId} semesterId={round.semester.id} onForbidden={onForbidden} onBack={()=>onNavigate('chay-xet',exportRunId)}/>:<section><h3>Kết quả Hội đồng</h3><p>Chọn một lần xét đã hoàn tất để xem đúng phiên kết quả.</p><Button icon="check" variant="secondary" onClick={()=>onNavigate('chay-xet',runController.selected)}>Chọn lần xét</Button></section>)}
  {screen==='xuat-truoc-hoi-dong'&&(exportRunId?<TruocHoiDong key={exportRunId} client={client} roundId={round.id} runId={exportRunId} onForbidden={onForbidden} onBack={()=>onNavigate('chay-xet',exportRunId)}/>:<section><h3>Xuất trước Hội đồng</h3><p>Chọn một lần xét đã hoàn tất để xem và xuất đúng phiên kết quả.</p><Button icon="check" variant="secondary" onClick={()=>onNavigate('chay-xet',runController.selected)}>Chọn lần xét</Button></section>)}
 </div>;
}
