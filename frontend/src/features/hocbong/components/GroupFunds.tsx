import {HocBongSortHeader} from './HocBongSortHeader';
import {orderRows,nextOrder,compareDecimal,type TableOrder} from './table-order.mjs';
import {FundExclusions} from './FundExclusions';
import {HocBongStatus} from './HocBongStatus';
import {useHocBongAction} from '../access/HocBongPermissions';
import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {HocBongButton as Button} from './HocBongButton';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import type {GroupedRound} from '../types/grouped-round';
import type {FundList,FundPreview,FundVersion,FundHistory,GroupFund} from '../types/fund';
import type {Observation} from '../types/preparation';
import {listFunds,previewFund,confirmFund,listFundVersions,readFundVersion} from '../api/funds';
import {groupKey} from '../api/group-contract.mjs';
import {exactDecimal,fundBasisDescription} from '../api/data-presentation.mjs';
import {groupLabel} from './GroupScopePicker';
import styles from './GroupFunds.module.css';
import {HocBongDialog} from './HocBongDialog';
export type FundMemory={unknownGroupKey:string|null};
type Props={initiallyBlocked?:boolean;memory?:FundMemory;client:AuthClient;round:GroupedRound;etag:string;onReload:()=>void;onForbidden:()=>void;onBusy:(busy:boolean)=>void;onObserve?:(state:Observation<FundList>)=>void;writeLocked?:boolean};
type Phase='idle'|'reading'|'saving'|'unknown'|'blocked';
type GroupField='cohortId'|'facultyId'|'groupId';
const emptyFilters={cohort:'',faculty:'',group:'',status:''};
const fieldValue=(g:GroupFund['group'],field:GroupField)=>g[field]??'__missing__';
function filterOptions(rows:GroupFund[],field:GroupField,label:(g:GroupFund['group'])=>string){
 const choices=new Map<string,string>();for(const row of rows)choices.set(fieldValue(row.group,field),label(row.group));
 return Array.from(choices,([value,label])=>({value,label}));
}
const money=(value:string|null)=>value===null?'Chưa có dữ liệu':exactDecimal(value)+' VND';
const instant=(value:string)=>new Intl.DateTimeFormat('vi-VN',{dateStyle:'short',timeStyle:'short'}).format(new Date(value));
function message(e:unknown){
 if(e instanceof ApiError){const messages:Record<string,string>={FUND_BALANCE_MISSING:'Chưa có số dư đầu kỳ. Vào Cấu hình nhóm CTĐT → Quản lý số dư đầu kỳ để bổ sung cho đúng học kỳ rồi tải lại quỹ.',FUND_SOURCE_INVALID:'Học phí hoặc thông tin sinh viên tại kỳ xét còn thiếu, trùng hoặc chưa hợp lệ. Cần kiểm tra tại nguồn rồi xem trước lại quỹ.',FUND_SOURCE_CHANGED:'Dữ liệu tính quỹ đã thay đổi. Hãy xem trước lại và đối chiếu số tiền trước khi xác nhận.',FUND_AMOUNT_OUT_OF_RANGE:'Số tiền vượt giới hạn xử lý. Cần đối chiếu dữ liệu nguồn; hệ thống không tự làm tròn.',VERSION_CONFLICT:'Đợt hoặc quỹ đã thay đổi. Hãy tải lại chi tiết để đối chiếu rồi xem trước quỹ lại.',PRECONDITION_REQUIRED:'Thiếu dấu phiên hiện hành. Hãy tải lại chi tiết rồi xem trước quỹ lại.',SCOPE_SOURCE_CHANGED:'Danh mục nhóm đã thay đổi so với phạm vi lưu. Hãy tải lại chi tiết và kiểm tra phạm vi.',ROUND_NOT_EDITABLE:'Đợt không còn cho phép cập nhật quỹ. Hãy tải lại chi tiết; các phiên đã lưu vẫn được giữ.',DEPENDENCY_UNAVAILABLE:'Chưa đọc được dữ liệu quỹ. Vui lòng thử lại sau.',FORBIDDEN:'Bạn không có quyền sử dụng quỹ Học bổng.',NOT_FOUND:'Không tìm thấy quỹ hoặc phiên đã chọn. Hãy tải lại quỹ để đối chiếu.'};return messages[e.code]??'Chưa thể hoàn tất thao tác quỹ. Hãy tải lại dữ liệu và thử lại.';}
 return e instanceof Error?e.message:'Chưa thể đọc dữ liệu quỹ. Vui lòng thử lại.';
}
function Values({value}:{value:Pick<FundVersion,'studentCount'|'totalTuition'|'openingBalance'|'generatedFund'|'budget'>}){return <dl className={styles.facts}>
 <div><dt>Sinh viên được tính quỹ</dt><dd>{value.studentCount}</dd></div><div><dt>Tổng học phí đã nộp</dt><dd>{money(value.totalTuition)}</dd></div>
 <div><dt>Số dư đầu kỳ đã dùng</dt><dd>{money(value.openingBalance)}</dd></div><div><dt>Quỹ phát sinh (8%)</dt><dd>{money(value.generatedFund)}</dd></div><div><dt>Ngân sách của nhóm</dt><dd className={styles.budget}>{money(value.budget)}</dd></div>
 </dl>;}
export function GroupFunds({client,round,etag,onReload,onForbidden,onBusy,onObserve,writeLocked=false,memory,initiallyBlocked=false}:Props){
 const [started,setStarted]=useState(!!memory?.unknownGroupKey),[meta,setMeta]=useState<FundList|null>(null),[phase,setPhase]=useState<Phase>(memory?.unknownGroupKey?'unknown':'idle'),[error,setError]=useState(memory?.unknownGroupKey?'Chưa xác định được kết quả lưu quỹ. Hãy kiểm tra quỹ hiện hành và lịch sử trước khi thao tác tiếp.':''),[notice,setNotice]=useState('');
 const [dialogView,setDialogView]=useState<'preview'|'history'|null>(null);
 const [filters,setFilters]=useState(emptyFilters);
 const [order,setOrder]=useState<TableOrder<'budget'|'balance'|'version'>>(null);
 const [contextBlocked,setContextBlocked]=useState(initiallyBlocked);
 const [selected,setSelected]=useState<string|null>(memory?.unknownGroupKey??null),[quote,setQuote]=useState<FundPreview|null>(null),[history,setHistory]=useState<FundHistory|null>(null),[version,setVersion]=useState<FundVersion|null>(null);
 const opener=useRef<HTMLElement|null>(null),heading=useRef<HTMLHeadingElement>(null),alive=useRef(true),pending=useRef(false),abort=useRef<AbortController|null>(null),result=useRef<HTMLHeadingElement>(null),versionHeading=useRef<HTMLHeadingElement>(null),callbacks=useRef({onBusy,onForbidden,onObserve});callbacks.current={onBusy,onForbidden,onObserve};
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;abort.current?.abort();abort.current=null;pending.current=false;callbacks.current.onBusy(!!memory?.unknownGroupKey);};},[memory]);
 // Only load metadata on entry. Uncertain writes still require explicit reconciliation.
 useEffect(()=>{if(initiallyBlocked||memory?.unknownGroupKey)return;const timer=window.setTimeout(()=>void reload(),0);return()=>window.clearTimeout(timer);},[client,round.id,etag,memory,initiallyBlocked]);
 useEffect(()=>{callbacks.current.onBusy(phase==='reading'||phase==='saving'||phase==='unknown');},[phase]);
 useEffect(()=>{if(version)versionHeading.current?.focus();},[version]);
 useEffect(()=>{const status=contextBlocked?'blocked':phase==='reading'||phase==='saving'?'loading':phase==='unknown'?'unknown':phase==='blocked'?'blocked':error?'error':meta?'current':'not-read';callbacks.current.onObserve?.({status,value:status==='current'?meta:null});},[meta,phase,error,contextBlocked]);
 const canPreview=useHocBongAction(meta,'fund.preview','hocbong.kkht.round.manage'),canConfirm=useHocBongAction(quote,'fund.confirm','hocbong.kkht.round.manage');
 const busy=phase==='reading'||phase==='saving',active=meta?.groups.find(g=>groupKey(g.group)===selected),editable=canPreview&&round.status==='draft'&&round.semester.selectable;
 const groups=meta?.groups??[],cohortRows=groups.filter(e=>!filters.cohort||fieldValue(e.group,'cohortId')===filters.cohort),facultyRows=cohortRows.filter(e=>!filters.faculty||fieldValue(e.group,'facultyId')===filters.faculty);
 const filtered=facultyRows.filter(e=>(!filters.group||fieldValue(e.group,'groupId')===filters.group)&&(!filters.status||filters.status==='has-version'&&e.fund.current!==null||filters.status==='no-version'&&e.fund.current===null||filters.status==='missing-balance'&&e.fund.sourceOpeningBalance===null));
 const visible=orderRows(filtered,order,(e,key)=>key==='budget'?e.fund.current?.budget:key==='balance'?e.fund.sourceOpeningBalance:e.fund.current?.version,compareDecimal);
 const cohorts=filterOptions(groups,'cohortId',g=>g.cohortCode??'Khóa chưa có mã'),faculties=filterOptions(cohortRows,'facultyId',g=>g.facultyName??g.facultyCode??'Chưa xác định Khoa'),groupOptions=filterOptions(facultyRows,'groupId',g=>g.groupName);
 function begin(write=false){if(pending.current)return null;pending.current=true;abort.current?.abort();const controller=new AbortController();abort.current=controller;setError('');setNotice('');setPhase(write?'saving':'reading');callbacks.current.onBusy(true);return controller;}
 function finish(controller:AbortController){if(abort.current!==controller)return;pending.current=false;if(alive.current)callbacks.current.onBusy(false);}
 function failure(e:unknown,write=false){if(!alive.current)return;if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();
  const blocked=e instanceof ApiError&&([412,428].includes(e.status)||['SCOPE_SOURCE_CHANGED','ROUND_NOT_EDITABLE'].includes(e.code));
  if(blocked)setContextBlocked(true);
  const unknown=write&&(!(e instanceof ApiError)||e.status>=500);if(write&&!unknown&&memory)memory.unknownGroupKey=null;setPhase(unknown?'unknown':blocked?'blocked':'idle');setQuote(null);setVersion(null);setHistory(null);
  setError(unknown?'Chưa xác định được kết quả lưu quỹ. Hãy kiểm tra quỹ hiện hành và lịch sử để đối chiếu trước khi xem trước lại; không gửi lại lệnh lưu lúc này.':message(e));
 }
 async function readMeta(signal:AbortSignal){const fresh=await listFunds(client,round,signal);if(fresh.roundEtag!==etag)throw new ApiError(412,'VERSION_CONFLICT');return fresh;}
 async function reload(recover=false){const c=begin();if(!c)return;setStarted(true);setQuote(null);setVersion(null);
  try{const fresh=await readMeta(c.signal),g=fresh.groups.find(g=>groupKey(g.group)===selected);const rows=recover&&g?await listFundVersions(client,round,g.group,g.fund.rootId,0,c.signal):null;
   if(alive.current&&!c.signal.aborted){if(memory)memory.unknownGroupKey=null;if(recover)setDialogView('history');setMeta(fresh);setHistory(rows);setPhase('idle');setNotice(recover?'Đã tải lại quỹ hiện hành và lịch sử để đối chiếu. Nếu cần cập nhật, hãy xem trước lại quỹ.':'');}}
  catch(e){if(!c.signal.aborted){if(recover){failure(e,true);}else{setDialogView(null);setMeta(null);failure(e);}}}finally{finish(c);}
 }
 async function preview(entry:GroupFund){if(!canPreview||writeLocked)return;const c=begin();if(!c)return;setDialogView('preview');setSelected(groupKey(entry.group));setQuote(null);setVersion(null);setHistory(null);
  try{const p=await previewFund(client,round,entry.group,etag,c.signal);if(alive.current&&!c.signal.aborted){if(p.fundEtag!==entry.fundEtag){setError('Quỹ đã thay đổi từ lần đọc trước. Hãy tải lại quỹ rồi xem trước lại.');}else{setQuote(p);result.current?.focus();}setPhase('idle');}}
  catch(e){if(!c.signal.aborted)failure(e);}finally{finish(c);}
 }
 async function confirm(){if(!canConfirm||writeLocked||contextBlocked||!quote||quote.confirmationRequired===false||!active)return;const c=begin(true);if(!c)return;const entry=active,p=quote;if(memory)memory.unknownGroupKey=groupKey(entry.group);
  try{const saved=await confirmFund(client,round,entry.group,p);const [fresh,rows]=await Promise.all([readMeta(c.signal),listFundVersions(client,round,entry.group,saved.fund.rootId,0,c.signal)]);
   if(alive.current&&!c.signal.aborted){if(memory)memory.unknownGroupKey=null;setMeta(fresh);setHistory(rows);setDialogView('history');setQuote(null);setVersion(null);setPhase('idle');const current=fresh.groups.find(g=>groupKey(g.group)===groupKey(entry.group));
    setNotice((saved.changed?'Đã xác nhận quỹ, lưu phiên ':'Quỹ không thay đổi; vẫn dùng phiên ')+saved.fund.current!.version+'.'+(current?.fundEtag!==saved.fundEtag?' Quỹ hiện hành có thay đổi tiếp; hãy đối chiếu trước thao tác mới.':''));result.current?.focus();}}
  catch(e){failure(e,true);}finally{finish(c);}
 }
 async function loadHistory(entry:GroupFund,page=0){const c=begin();if(!c)return;setDialogView('history');setSelected(groupKey(entry.group));setQuote(null);setVersion(null);setHistory(null);
  try{const rows=await listFundVersions(client,round,entry.group,entry.fund.rootId,page,c.signal);if(alive.current&&!c.signal.aborted){setHistory(rows);setPhase('idle');result.current?.focus();}}
  catch(e){if(!c.signal.aborted)failure(e);}finally{finish(c);}
 }
 async function loadVersion(entry:GroupFund,id:string){const c=begin();if(!c)return;setVersion(null);
  try{const v=await readFundVersion(client,round,entry.group,entry.fund.rootId,id,c.signal);if(alive.current&&!c.signal.aborted){setVersion(v);setPhase('idle');}}
  catch(e){if(!c.signal.aborted)failure(e);}finally{finish(c);}
 }
 function closeDialog(){if(phase==='saving')return;abort.current?.abort();abort.current=null;pending.current=false;setDialogView(null);setQuote(null);setHistory(null);setVersion(null);setPhase(memory?.unknownGroupKey?'unknown':contextBlocked?'blocked':'idle');queueMicrotask(()=>{if(!opener.current?.isConnected)heading.current?.focus();});}
 return <section className={styles.funds} aria-labelledby="group-funds-title" aria-busy={busy}>
  <h3 id="group-funds-title" ref={heading} tabIndex={-1}>Quỹ của các nhóm</h3><p className={styles.intro}>Quỹ của mỗi nhóm được dùng chung cho các đợt trong cùng học kỳ.</p>
  <div className={styles.toolbar}><Button icon="reload" variant="secondary" disabled={busy||contextBlocked} onClick={event=>{opener.current=event.currentTarget;void reload(phase==='unknown');}}>{phase==='unknown'?'Kiểm tra kết quả lưu quỹ':'Tải lại quỹ'}</Button>{contextBlocked&&<Button icon="reload" variant="secondary" disabled={busy} onClick={onReload}>Tải lại để đối chiếu quỹ</Button>}</div>
  {contextBlocked&&<p>Tải lại đợt xét trước khi xem trước hoặc xác nhận quỹ.</p>}
  {!dialogView&&busy&&<p role="status">{phase==='saving'?'Đang xác nhận và tải lại quỹ…':'Đang đọc dữ liệu quỹ…'}</p>}{!dialogView&&error&&<Alert>{error}</Alert>}{!dialogView&&notice&&<p className={styles.notice} role="status">{notice}</p>}
  {meta&&<>
   <form role="search" aria-label="Lọc quỹ nhóm" className={styles.filters} data-hb-filter-panel onSubmit={e=>e.preventDefault()}>
    <label>Khóa<select disabled={busy} value={filters.cohort} onChange={e=>setFilters({...filters,cohort:e.target.value,faculty:'',group:''})}><option value="">Tất cả khóa</option>{cohorts.map(o=><option key={o.value} value={o.value}>{o.label}</option>)}</select></label>
    <label>Khoa<select disabled={busy} value={filters.faculty} onChange={e=>setFilters({...filters,faculty:e.target.value,group:''})}><option value="">Tất cả khoa</option>{faculties.map(o=><option key={o.value} value={o.value}>{o.label}</option>)}</select></label>
    <label>Nhóm CTĐT<select disabled={busy} value={filters.group} onChange={e=>setFilters({...filters,group:e.target.value})}><option value="">Tất cả nhóm</option>{groupOptions.map(o=><option key={o.value} value={o.value}>{o.label}</option>)}</select></label>
    <label>Tình trạng quỹ<select disabled={busy} value={filters.status} onChange={e=>setFilters({...filters,status:e.target.value})}><option value="">Tất cả tình trạng</option><option value="has-version">Đã có phiên quỹ</option><option value="no-version">Chưa có phiên quỹ</option><option value="missing-balance">Thiếu số dư nguồn</option></select></label>
    <Button icon="filterClear" variant="secondary" disabled={busy||!Object.values(filters).some(Boolean)} onClick={()=>setFilters(emptyFilters)}>Xóa bộ lọc</Button>
   </form>
   <p role="status" className={styles.muted}>{visible.length} / {groups.length} nhóm</p>
   <div className={`${styles.tableScroll} ${styles.fundTableScroll}`} role="region" aria-label="Danh sách quỹ nhóm" tabIndex={0}><table className={`${styles.table} ${styles.fundTable}`} aria-label="Danh sách quỹ nhóm"><thead><tr><th scope="col">Nhóm</th><HocBongSortHeader label="Ngân sách đã xác nhận" column="budget" order={order} onSort={key=>setOrder(old=>nextOrder(old,key))}/><HocBongSortHeader label="Số dư đầu kỳ" column="balance" order={order} onSort={key=>setOrder(old=>nextOrder(old,key))}/><HocBongSortHeader label="Phiên quỹ hiện hành" column="version" order={order} onSort={key=>setOrder(old=>nextOrder(old,key))}/><th scope="col">Thao tác</th></tr></thead><tbody>
    {visible.length===0?<tr><td colSpan={5} className={styles.empty}>Không có quỹ nhóm phù hợp với bộ lọc.</td></tr>:visible.map(entry=><tr key={groupKey(entry.group)} className={selected===groupKey(entry.group)?styles.selected:undefined}>
     <th scope="row">{groupLabel(entry.group)}<small className={styles.muted}>Toàn bộ {entry.group.programmes.length} CTĐT</small></th>
     <td className={`${styles.amount} ${styles.budget}`}>{entry.fund.current?money(entry.fund.current.budget):'Chưa xác nhận quỹ'}</td>
     <td className={styles.amount}><span>{money(entry.fund.sourceOpeningBalance)}</span>{entry.fund.sourceOpeningBalance===null&&<small className={styles.missing}>Cần bổ sung số dư tại Cấu hình nhóm CTĐT cho đúng kỳ trước khi xem trước hoặc xác nhận.</small>}</td>
     <td>{entry.fund.current?<><HocBongStatus tone={entry.fund.needsConfirmation?"warning":"success"}>Phiên {entry.fund.current.version}{entry.fund.needsConfirmation?" · Cần xác nhận lại quỹ":""}</HocBongStatus><small className={styles.muted}>{instant(entry.fund.current.createdAt)}</small></>:'Chưa có phiên'}</td>
     <td><div className={styles.rowActions}>{editable&&<Button variant="secondary" disabled={writeLocked||busy||phase==='unknown'||contextBlocked||entry.fund.sourceOpeningBalance===null} aria-label={`Xem trước quỹ ${groupLabel(entry.group)}`} onClick={event=>{opener.current=event.currentTarget;void preview(entry);}}>Xem trước quỹ</Button>}<Button icon="history" variant="secondary" disabled={busy||phase==='unknown'} aria-label={`Lịch sử quỹ ${groupLabel(entry.group)}`} onClick={event=>{opener.current=event.currentTarget;void loadHistory(entry);}}>Lịch sử quỹ</Button></div></td>
    </tr>)}
   </tbody></table></div>
  </>}
  {writeLocked&&<p>Đang theo dõi hoặc xác minh yêu cầu chạy xét; chỉ xem quỹ và lịch sử, chưa thay đổi quỹ.</p>}
  {!editable&&started&&<p>Đợt hoặc học kỳ hiện chỉ cho xem quỹ và lịch sử đã lưu.</p>}
  {active&&dialogView&&<HocBongDialog returnFocus={opener.current} title={dialogView==='preview'?'Xem trước quỹ nhóm':version?'Chi tiết phiên quỹ '+version.version:'Lịch sử quỹ nhóm'} error={error} busy={phase==='saving'} onClose={closeDialog} footer={<>
    {version&&<Button data-hb-modal-back icon="back" aria-label="Quay lại lịch sử quỹ" variant="secondary" disabled={busy} onClick={()=>{setVersion(null);queueMicrotask(()=>result.current?.focus());}}>Lịch sử</Button>}
    <Button variant="secondary" disabled={phase==='saving'} onClick={closeDialog}>Đóng</Button>
    {phase==='unknown'?<Button disabled={busy} onClick={()=>void reload(true)}>Kiểm tra kết quả lưu quỹ</Button>:contextBlocked?<Button icon="reload" variant="secondary" disabled={busy} onClick={onReload}>Tải lại để đối chiếu quỹ</Button>:quote&&canConfirm?<Button icon="check" busy={busy} disabled={writeLocked||busy||phase==='blocked'||quote.confirmationRequired===false} onClick={()=>void confirm()}>{quote.confirmationRequired===false?'Đã xác nhận quỹ':'Xác nhận quỹ'}</Button>:null}
    {dialogView==='preview'&&!quote&&!contextBlocked&&phase==='idle'&&editable&&<><Button icon="view" variant="secondary" aria-label="Xem trước lại quỹ" hint="Tính lại từ dữ liệu hiện tại để đối chiếu với phiên quỹ đã lưu." disabled={writeLocked||busy} onClick={()=>void preview(active)}/><Button icon="reload" variant="secondary" aria-label="Tải lại quỹ" hint="Đọc phiên quỹ đã được lưu trên hệ thống." disabled={busy} onClick={()=>void reload()}/></>}
   </>}><div className={styles.result}><h4 ref={result} tabIndex={-1}>{groupLabel(version?.basis.group??active.group)}</h4>
   {busy&&<p role="status">{phase==='saving'?'Đang xác nhận và tải lại quỹ…':'Đang đọc dữ liệu quỹ…'}</p>}{notice&&<p className={styles.notice} role="status">{notice}</p>}
   {quote&&<><Values value={quote}/>{quote.confirmationRequired===false&&<p role="status" className={styles.notice}>Quỹ và căn cứ tính không thay đổi so với phiên đã xác nhận. Không cần xác nhận lại.</p>}<FundExclusions key={quote.previewRevision} items={quote.excludedStudents}/></>}
   {history&&!version&&<div className={styles.history}>{history.items.length===0?<p>Chưa có phiên quỹ đã xác nhận.</p>:<div className={styles.tableScroll} role="region" aria-label="Các phiên quỹ" tabIndex={0}><table className={styles.table}><thead><tr><th scope="col">Phiên</th><th scope="col">Xác nhận lúc</th><th scope="col">Ngân sách (VND)</th><th scope="col">Thao tác</th></tr></thead><tbody>{history.items.map(v=><tr key={v.id}><td>Phiên {v.version}</td><td>{instant(v.createdAt)}</td><td data-hb-numeric>{exactDecimal(v.budget)}</td><td><Button variant="secondary" disabled={busy} onClick={()=>void loadVersion(active,v.id)}>Xem phiên {v.version}</Button></td></tr>)}</tbody></table></div>}
    <nav className={styles.toolbar} data-hb-modal-paging aria-label="Phân trang phiên quỹ"><span>Trang {history.page+1} / {Math.max(1,Math.ceil(history.totalElements/history.size))}</span><div><Button icon="previous" variant="secondary" aria-label="Trang phiên trước" hint="Xem trang phiên quỹ trước." disabled={busy||history.page===0} onClick={()=>void loadHistory(active,history.page-1)}/><Button icon="next" variant="secondary" aria-label="Trang phiên sau" hint="Xem trang phiên quỹ tiếp theo." disabled={busy||(history.page+1)*history.size>=history.totalElements||history.page>=5000} onClick={()=>void loadHistory(active,history.page+1)}/></div></nav></div>}
   {version&&<section aria-label={`Chi tiết phiên quỹ ${version.version}`} className={styles.history}><h4 ref={versionHeading} tabIndex={-1}>Phiên quỹ {version.version} · {instant(version.createdAt)}</h4><Values value={version}/><FundExclusions key={version.id} items={version.basis.excludedStudents}/><p>Căn cứ số dư: {fundBasisDescription(version.basis.openingBalanceBasis)}</p><p>CTĐT trong căn cứ phiên này: {version.basis.programmeIds.map(id=>version.basis.group.programmes.find(p=>p.id===id)?.name??`Mã CTĐT ${id}`).join(', ')}.</p></section>}
  </div></HocBongDialog>}
 </section>;
}
