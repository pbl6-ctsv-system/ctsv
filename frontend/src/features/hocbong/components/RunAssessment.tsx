import {useHocBongAction} from '../access/HocBongPermissions';
import {semesterLabel} from './semester-label.mjs';
import {useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import type {GroupedRound} from '../types/grouped-round';
import {HocBongButton as Button} from './HocBongButton';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {activeRun} from '../api/runs';
import type {useRunController} from '../hooks/useRunController';
import {HocBongDialog} from './HocBongDialog';
import {RunResults} from './RunResults';
import {HocBongStatus} from './HocBongStatus';
import styles from './RunAssessment.module.css';
export const runStatus=(s:string)=>({queued:'Đang chờ xử lý',running:'Đang chạy',retry_wait:'Đang chờ thử lại',succeeded:'Đã hoàn tất',failed:'Không hoàn tất',stale:'Dữ liệu đã thay đổi'}[s]??s);
const phase=(s:string)=>({queued:'Chờ xử lý',validating:'Kiểm tra dữ liệu',conditions:'Kiểm điều kiện',classification:'Phân loại học bổng',amounts:'Tính tiền',ranking:'Xếp hạng',publishing:'Lưu kết quả',finished:'Hoàn tất'}[s]??s);
const instant=(s:string|null)=>s?new Intl.DateTimeFormat('vi-VN',{dateStyle:'short',timeStyle:'short'}).format(new Date(s)):'Chưa có';
const reason=(s:string)=>({FUND_DATA_NOT_READY:'Cần xem trước và xác nhận quỹ của các nhóm.',ROUND_RUN_ACTIVE:'Đã có lần xét đang xử lý; hãy theo dõi trạng thái bên dưới.',ROUND_NOT_EDITABLE:'Đợt hiện chỉ đọc; vẫn có thể xem lịch sử.',RUN_ENGINE_UNAVAILABLE:'Chưa thể chạy xét. Vui lòng thử lại sau.',SCOPE_SOURCE_CHANGED:'Nhóm CTĐT đã thay đổi. Hãy kiểm tra phạm vi, cập nhật và xác nhận lại quỹ trước khi chạy.',SCOPE_GROUP_UNAVAILABLE:'Có nhóm không còn khả dụng trong phạm vi.',PREPARED_DATA_NOT_READY:'Dữ liệu đầu vào còn thiếu hoặc chưa hợp lệ. Cần bổ sung tại nguồn trước khi chạy xét.',CONTRACT_UPGRADE_REQUIRED:'Đợt cần được đối chiếu theo phạm vi hiện hành.'}[s]??'Chưa thể chạy xét. Tải lại đợt xét và kiểm tra quỹ.');
export function RunAssessment({client,round,onForbidden,controller:c,inputBusy=false,onExport,onCouncil}:{client:AuthClient;round:GroupedRound;onForbidden:()=>void;controller:ReturnType<typeof useRunController>;inputBusy?:boolean;onExport:(runId:string)=>void;onCouncil:(runId:string)=>void}){
 const [showHistory,setShowHistory]=useState(false),r=c.run;
 const canReplay=useHocBongAction(c.context,'run.replay','hocbong.kkht.round.manage');
 const canStart=useHocBongAction(c.context,'run.start','hocbong.kkht.round.manage');
 return <section className={styles.assessment} aria-labelledby="run-assessment-title"><header className={styles.pageHeader} data-hb-page-header><h3 id="run-assessment-title">Chạy xét và lịch sử</h3>
  <div className={styles.toolbar}>
   <Button icon="reload" variant="secondary" aria-label="Tải lại trạng thái xét" disabled={c.busy||c.loading} onClick={c.reload}>Tải lại</Button>
   <Button variant="secondary" className={styles.historyAction} aria-label="Xem lịch sử các lần xét" onClick={()=>{c.reload();setShowHistory(true);}}><svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M3 12a9 9 0 1 0 2.7-6.4L3 8M3 3v5h5M12 7v5l3 2"/></svg><span>Lịch sử lần xét</span></Button>
   {canStart&&c.context?.canStart&&!c.intent&&<Button icon="run" variant={r?.resultAvailable?'secondary':'primary'} disabled={c.busy||c.loading||!!c.error||inputBusy} onClick={()=>c.setConfirm(true)}>{c.context.latestRunId?'Chạy xét lại':'Chạy xét học bổng'}</Button>}
  </div>
  </header>
  {!showHistory&&!c.confirm&&c.error&&<Alert>{c.error}</Alert>}
  {c.loading&&<p role="status">Đang tải trạng thái và lịch sử xét…</p>}
  {c.context&&!c.context.canStart&&<ul className={styles.reasons}>{c.context.blockingReasons.map(s=><li key={s}>{reason(s)}</li>)}</ul>}
  {!c.loading&&!c.busy&&!c.error&&!inputBusy&&!c.selected&&!c.intent&&canStart&&c.context?.canStart&&!c.context.latestRunId&&!c.context.activeRunId&&<div className={styles.emptyState} role="status"><p>Chạy xét học bổng để xem kết quả</p></div>}
  {canStart&&c.confirm&&c.context?.canStart&&!c.intent&&<HocBongDialog size="compact" title="Xác nhận chạy xét học bổng" error={c.error} busy={c.busy} onClose={()=>c.setConfirm(false)} footer={<><Button icon="back" variant="secondary" disabled={c.busy} onClick={()=>c.setConfirm(false)}>Quay lại đối chiếu</Button><Button icon="run" busy={c.busy} disabled={c.busy||inputBusy} onClick={()=>{if(!inputBusy)c.start();}}>Xác nhận chạy xét</Button></>}><p data-hb-modal-summary>{semesterLabel(round.semester)} · {round.name} · {round.scope.groups.length} nhóm. Kiểm tra phạm vi, quy tắc và quỹ trước khi chạy xét.</p><p>Kết quả chạy xét cần được Hội đồng xem xét trước khi cấp học bổng.</p></HocBongDialog>}
  {c.intent&&<section className={styles.confirm} aria-label="Phục hồi yêu cầu chạy"><h4>{c.busy?'Đang gửi hoặc kiểm tra yêu cầu…':'Cần kiểm tra yêu cầu đã gửi'}</h4><p>Kiểm tra kết quả yêu cầu trước khi gửi lại.</p><div className={styles.toolbar}><Button disabled={c.busy} onClick={()=>void c.recover()}>Kiểm tra yêu cầu đã gửi</Button>{canReplay&&c.retryAllowed&&<Button icon="send" variant="secondary" disabled={c.busy} onClick={()=>void c.replay()}>Gửi lại đúng yêu cầu này</Button>}</div></section>}
  {c.selected&&<section className={styles.current} aria-label="Trạng thái lần xét">
   <div className={styles.runPanel}>
   {!r&&!c.pollError&&<p role="status">Đang đọc trạng thái lần xét…</p>}{c.pollError&&<Alert>{c.pollError}</Alert>}
   <div className={styles.toolbar}><h4>{r?'Lần xét '+r.runNumber:'Lần xét đang chọn'}</h4>{r&&<span role="status"><HocBongStatus tone={r.status==='succeeded'?'success':r.status==='failed'?'danger':r.status==='stale'||r.status==='retry_wait'?'warning':'info'}>{runStatus(r.status)}</HocBongStatus>{r.phase!=='finished'&&<span className={styles.phase}> · {phase(r.phase)}</span>}</span>}{c.pollError&&<Button icon="reload" variant="secondary" onClick={c.readStatus}>Tải lại trạng thái</Button>}</div>
   {r&&<>{c.pollError&&<p>Đang hiển thị trạng thái đọc thành công gần nhất.</p>}
    <dl className={`${styles.facts} ${styles.runFacts}`}><div><dt>Đã xử lý</dt><dd>{r.progress.processed}/{r.progress.total} sinh viên</dd></div><div><dt>Yêu cầu lúc</dt><dd>{instant(r.requestedAt)}</dd></div><div><dt>Cập nhật lúc</dt><dd>{instant(r.updatedAt)}</dd></div>{r.completedAt&&<div><dt>Hoàn tất lúc</dt><dd>{instant(r.completedAt)}</dd></div>}</dl>
    {activeRun(r)&&<><progress aria-label="Tiến độ xử lý" max={Math.max(1,r.progress.total)} value={r.progress.processed}/><p className={styles.muted}>Bạn có thể rời trang trong khi chờ xét xong.</p>{r.status==='retry_wait'&&<p className={styles.muted}>Hệ thống sẽ tự thử lại.</p>}</>}
    {r.error&&<p className={styles.notice}>{r.error.message}</p>}{['failed','stale'].includes(r.status)&&<p>Kiểm tra dữ liệu, phạm vi và quỹ trước khi chạy xét lại.</p>}
   </>}
   </div>
   {r?.resultAvailable&&<><div className={styles.nextActions}><Button aria-label="Xem danh sách xuất trước Hội đồng" onClick={()=>onExport(r.id)}>Xuất trước Hội đồng</Button><Button icon="create" variant="secondary" onClick={()=>onCouncil(r.id)}>Lập kết quả Hội đồng</Button></div><RunResults key={r.id} client={client} roundId={round.id} runId={r.id} onForbidden={onForbidden}/></>}
  </section>}
  {showHistory&&<HocBongDialog size="wide" title="Lịch sử các lần xét" error={c.error} onClose={()=>setShowHistory(false)}>{c.loading&&<p role="status">Đang đọc lịch sử các lần xét…</p>}{c.error&&<Button icon="reload" variant="secondary" disabled={c.loading||c.busy} onClick={c.reload}>Tải lại lịch sử</Button>}<section className={styles.history} aria-label="Lịch sử chạy xét">{c.history&&<>{c.history.items.length===0?<p>Chưa có lần xét nào được ghi nhận.</p>:<div className={styles.tableScroll} tabIndex={0} role="region" aria-label="Các lần xét"><table><thead><tr><th>Lần xét</th><th>Trạng thái</th><th>Yêu cầu lúc</th><th>Kết quả</th><th>Thao tác</th></tr></thead><tbody>{c.history.items.map(x=><tr key={x.id} aria-selected={c.selected===x.id}><td>{x.runNumber}</td><td>{runStatus(x.status)}</td><td>{instant(x.requestedAt)}</td><td>{x.resultAvailable?'Đã lưu đầy đủ':'Chưa có kết quả hoàn tất'}</td><td><Button variant="secondary" aria-pressed={c.selected===x.id} onClick={()=>{c.choose(x.id);setShowHistory(false);}}>Xem lần xét {x.runNumber}</Button></td></tr>)}</tbody></table></div>}<nav className={styles.toolbar} data-hb-modal-paging aria-label="Phân trang lần xét"><span>Trang {c.historyPage+1} / {Math.max(1,Math.ceil(c.history.totalElements/20))}</span><div><Button icon="previous" variant="secondary" aria-label="Lịch sử trang trước" title="Lịch sử trang trước" disabled={c.loading||c.historyPage===0} onClick={()=>c.setHistoryPage(p=>p-1)}/><Button icon="next" variant="secondary" aria-label="Lịch sử trang sau" title="Lịch sử trang sau" disabled={c.loading||(c.historyPage+1)*20>=c.history.totalElements||c.historyPage>=5000} onClick={()=>c.setHistoryPage(p=>p+1)}/></div></nav></>}</section></HocBongDialog>}
 </section>;
}
