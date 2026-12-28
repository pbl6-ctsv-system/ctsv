import {useListSearch} from '../../hooks/useListSearch';
import {HocBongSortHeader} from '../../components/HocBongSortHeader';
import {nextOrder,type TableOrder} from '../../components/table-order.mjs';
import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import {ApiError} from '../../../../shared/auth/auth-client.mjs';
import {useDirtyGuard} from '../../../../shared/hooks/useDirtyGuard';
import {HocBongFeedback as Alert} from '../../components/HocBongFeedback';
import {DataTable,PaginationBar} from '../../../../shared/ui/kit/DataTable';
import {HocBongButton as Button} from '../../components/HocBongButton';
import {studentError} from '../student/student-model.mjs';
import {councilIntent,type CouncilSummary,readCouncilSummary,readCouncilPage,mergeDecisions,type CouncilPage,readCouncil,writeCouncil,lookupCouncil,exportBeforeMeeting,type CouncilView,type CouncilIntent,type Decision} from './api';
import styles from './CouncilPanel.module.css';

export function CouncilPanel({client,noticeId,onBusy,mode='results',embedded=false,onViewChange,onContinue,refreshKey,onRecoveryRequired,onUnavailable,onIssue}:{client:AuthClient;noticeId:string;onBusy:(v:boolean)=>void;mode?:'premeeting'|'results';embedded?:boolean;onViewChange?:(v:CouncilSummary)=>void;onContinue?:()=>void;refreshKey?:string;onRecoveryRequired?:(noticeId:string)=>void;onUnavailable?:()=>void;onIssue?:(message:string)=>void}){
 const [input,setInput]=useState('');
 const [query,setQuery]=useState(''),[decisionFilter,setDecisionFilter]=useState(''),[provisionalFilter,setProvisionalFilter]=useState(''),[order,setOrder]=useState<TableOrder<'amount'|'decision'|'provisional'>>(null);
 const [page,setPage]=useState(0),[recoveryReady,setRecoveryReady]=useState(false),[result,setResult]=useState<CouncilPage|null>(null),[drafts,setDrafts]=useState(new Map<string,Decision & {original:string;frozen:string}>()),[error,setError]=useState(''),[message,setMessage]=useState(''),[busy,setBusy]=useState(false),[intent,setIntent]=useState<CouncilIntent|null>(null),[retry,setRetry]=useState(false),[confirm,setConfirm]=useState<'chot-danh-sach'|'xac-nhan'|null>(null),[tick,setTick]=useState(0);
 const alive=useRef(false),flight=useRef(false),owner=client.accountId(),identity=useRef({owner:client.accountId(),generation:client.sessionGeneration()});const key='ctsv:hbtt:council:'+owner;
 const callbacks=useRef({onBusy,onViewChange,onRecoveryRequired,onUnavailable});callbacks.current={onBusy,onViewChange,onRecoveryRequired,onUnavailable};
 const [readIssue,setReadIssue]=useState('');
 const issueCallback=useRef(onIssue);issueCallback.current=onIssue;
 useEffect(()=>{issueCallback.current?.(error||readIssue);},[error,readIssue]);
 const data=result?.view,total=result?.total??0,matched=result?.matched??0;
 const dirty=drafts.size>0;
 const base=useRef(''),focus=useRef('');
 const [conflict,setConflict]=useState(false);
 function discard(){setDrafts(new Map());base.current='';setConflict(false);setError('');}
 function edit(row:CouncilView['rows'][number],patch:Partial<Pick<Decision,'decision'|'reason'>>){
  if(!data||busy||intent||conflict)return;
  const {applicationId,decision,reason}=row;
  const next=new Map(drafts);
  const updated={...(next.get(applicationId)??{applicationId,decision,reason,original:decision,frozen:row.frozenAmount}),...patch};
  if(updated.decision===decision&&updated.reason===reason)next.delete(applicationId);
  else next.set(applicationId,updated);
  base.current=next.size?data.etag:'';
  setDrafts(next);setConfirm(null);setMessage('');
 }
 let granted=result?.granted??0,money=BigInt(result?.totalAmount??'0');
 for(const d of drafts.values()){
  const delta=Number(d.decision==='CAP')-Number(d.original==='CAP');
  granted+=delta;money+=BigInt(delta)*BigInt(d.frozen);
 }
 const searchEvents=useListSearch(input,query,setQuery,setPage);
 useDirtyGuard(dirty||!!intent||busy);
 const premeeting=mode==='premeeting';
 const valid=()=>alive.current&&client.accountId()===identity.current.owner&&client.sessionGeneration()===identity.current.generation;
 useEffect(()=>{
  alive.current=true;discard();setResult(null);setIntent(null);setRetry(false);setConfirm(null);identity.current={owner,generation:client.sessionGeneration()};setRecoveryReady(false);
  try{
   const raw=sessionStorage.getItem(key);
   if(raw){const parsed=JSON.parse(raw),x=councilIntent(parsed,parsed?.noticeId);callbacks.current.onRecoveryRequired?.(x.noticeId);
    if(x.noticeId!==noticeId)setError('Có thao tác Hội đồng của học bổng khác chưa đối chiếu.');
    else{setIntent(x);setRecoveryReady(true);}
   }else setRecoveryReady(true);
  }catch{callbacks.current.onRecoveryRequired?.(noticeId);setError('Có yêu cầu Hội đồng chưa đối chiếu hoặc không đọc được thông tin phục hồi.');setBusy(true);}
  const off=client.onSessionEnded(()=>{alive.current=false;setResult(null);discard();setError('Phiên làm việc đã kết thúc.');setBusy(true);});
  return()=>{alive.current=false;off();};
 },[client,noticeId,key]);
 useEffect(()=>{
  const c=new AbortController();
  setBusy(true);setConfirm(null);
  if(embedded&&refreshKey&&!['trinh-hoi-dong','ket-qua-hoi-dong'].includes(refreshKey)){
   setResult(null);
   void readCouncilSummary(client,noticeId,c.signal).then(summary=>{
    if(valid()&&!c.signal.aborted){setReadIssue('');callbacks.current.onViewChange?.(summary);}
   }).catch(e=>{
    if(!valid()||c.signal.aborted)return;
    setReadIssue(studentError(e));
    if(e instanceof ApiError&&[401,403,404].includes(e.status))callbacks.current.onUnavailable?.();
   }).finally(()=>{if(valid()&&!c.signal.aborted)setBusy(false);});
   return()=>c.abort();
  }
  readCouncilPage(client,noticeId,{page,q:query,decision:decisionFilter,provisional:provisionalFilter,order,beforeMeeting:premeeting},c.signal)
    .then(v=>{
     if(!valid()||c.signal.aborted)return;
     if(base.current&&base.current!==v.view.etag){setConflict(true);setReadIssue('Phiên Hội đồng đã thay đổi. Hãy hoàn tác bản nháp để tải phiên mới.');return;}
     if(page>0&&!v.view.rows.length){setPage(Math.max(0,Math.ceil(v.matched/20)-1));return;}
     setReadIssue('');setResult(v);
     if(focus.current){const id=focus.current;focus.current='';requestAnimationFrame(()=>document.getElementById('hbtt-council-reason-'+id)?.focus());}
    }).catch(e=>{
     if(!valid()||c.signal.aborted)return;
     setReadIssue(studentError(e));
     if(e instanceof ApiError&&[401,403,404].includes(e.status)){setResult(null);discard();callbacks.current.onUnavailable?.();}
    }).finally(()=>{if(!c.signal.aborted&&valid())setBusy(false);});
  return()=>c.abort();
 },[client,owner,noticeId,tick,refreshKey,embedded,premeeting,page,query,decisionFilter,provisionalFilter,order]);
 useEffect(()=>{callbacks.current.onBusy(busy||!!intent||!!confirm||dirty);return()=>callbacks.current.onBusy(false);},[busy,intent,confirm,dirty]);
 useEffect(()=>{if(data)callbacks.current.onViewChange?.(data);},[data]);
 function done(v:CouncilView){if(!valid())return;setReadIssue('');sessionStorage.removeItem(key);setIntent(null);setRetry(false);setConfirm(null);discard();setResult(null);setTick(n=>n+1);setMessage('Đã lưu trạng thái Hội đồng.');}
 async function send(v:CouncilIntent){if(flight.current||!valid())return;flight.current=true;setBusy(true);setError('');try{done(await writeCouncil(client,v));}catch(e){if(valid()){setError(studentError(e));setRetry(false);if(e instanceof ApiError&&e.status<500&&e.code!=='KEY_REUSED'){sessionStorage.removeItem(key);setIntent(null);setConfirm(null);if(e.status===412||e.status===409)setTick(n=>n+1);if(e.status===401||e.status===403){setResult(null);discard();callbacks.current.onUnavailable?.();}}}}finally{flight.current=false;if(valid())setBusy(false);}}
 async function begin(operation:CouncilIntent['operation']){
  if(!data||busy||intent||!recoveryReady||!valid()||conflict||readIssue||flight.current)return;
  if(operation==='xac-nhan'&&dirty){setConfirm(null);setError('Cần lưu phiên kết quả mới trước khi xác nhận.');return;}
  let rows:Decision[]|undefined;
  if(operation==='luu'||operation==='xac-nhan'){
   flight.current=true;setBusy(true);
   try{
    const full=await readCouncil(client,noticeId);
    if(!valid()||full.noticeId!==noticeId)return;
    if(full.etag!==data.etag){setConfirm(null);setTick(n=>n+1);setError('Phiên Hội đồng đã thay đổi. Vui lòng đối chiếu lại.');return;}
    const all=mergeDecisions(full,base.current||data.etag,drafts);
    const missing=full.rows.findIndex((r,i)=>{
     const d=all[i];
     return (r.waitingCouncil||r.provisional==='CHO_HOI_DONG'||d.decision!==(r.provisional==='TRUNG_TUYEN'?'CAP':'KHONG_CAP'))&&!d.reason?.trim();
    });
    if(missing>=0){
     const row=full.rows[missing];
     focus.current=row.applicationId;setConfirm(null);setInput('');setQuery('');setDecisionFilter('');setProvisionalFilter('');setOrder(null);
     setPage(Math.floor(missing/20));setTick(n=>n+1);setError('Cần nhập lý do Hội đồng cho sinh viên '+row.studentCode+'.');return;
    }
    if(operation==='luu')rows=all;
   }catch(e){if(valid())setError(studentError(e));return;}
   finally{flight.current=false;if(valid())setBusy(false);}
  }
  const v:CouncilIntent={key:crypto.randomUUID(),noticeId,operation,etag:data.etag,...(rows?{rows}:{})};
  try{sessionStorage.setItem(key,JSON.stringify(v));if(sessionStorage.getItem(key)!==JSON.stringify(v))throw Error();setIntent(v);void send(v);}
  catch{setError('Không lưu được thông tin phục hồi. Chưa gửi thao tác.');}
 }
 async function lookup(){if(!intent||busy||!valid())return;setBusy(true);setError('');try{const v=await lookupCouncil(client,intent);if(v)done(v);else{setRetry(true);setError('Chưa tìm thấy thao tác đã ghi nhận. Có thể kiểm tra lại hoặc gửi lại đúng yêu cầu còn trong phiên này.');}}catch(e){setError(studentError(e));if(e instanceof ApiError&&[401,403].includes(e.status)){setResult(null);discard();callbacks.current.onUnavailable?.();}}finally{if(valid())setBusy(false);}}
 const amount=(r:CouncilView['rows'][number])=>premeeting?r.frozenAmount:(drafts.get(r.applicationId)?.decision??r.decision)==='CAP'?r.frozenAmount:'0';
 const visible=data?.rows??[],selectedPage=result?.page??page;
 const locked=busy||!!intent||!!readIssue||conflict;
 const sort=(key:'amount'|'decision'|'provisional')=>{if(flight.current||confirm||intent||conflict)return;setOrder(old=>nextOrder(old,key));setPage(0);};
 return <section className={styles.panel} aria-label="Kết quả Hội đồng HB Tài trợ">
  {(error||readIssue)&&<Alert>{error||readIssue}{readIssue&&<Button variant="secondary" icon="reload" disabled={busy||!!intent||conflict} onClick={()=>setTick(v=>v+1)}>Thử tải lại Hội đồng</Button>}</Alert>}{message&&<p role="status">{message}</p>}
  {intent&&<div className={styles.notice}><p>Có thao tác chưa đối chiếu. Chưa thực hiện thao tác mới.</p><Button variant="secondary" disabled={busy} onClick={lookup}>Kiểm tra thao tác đã gửi</Button>{retry&&<Button disabled={busy} onClick={()=>send(intent)}>Gửi lại đúng yêu cầu</Button>}</div>}
  {!data&&!error&&!readIssue&&<p role="status">Đang đọc danh sách trình Hội đồng…</p>}
  {data&&<>{!embedded&&<header><h2>{data.title}</h2><p>{data.academicYear} · {total} hồ sơ{data.current?' · Phiên '+data.current.number:''}</p></header>}
   <div className={styles.notice}><strong>{premeeting?(data.current?'Danh sách trình họp đã được chốt':'Chuẩn bị danh sách trước cuộc họp'):data.current?.confirmedAt?'Đã xác nhận kết quả Hội đồng':data.withdrawalLocked?'Cập nhật kết luận sau cuộc họp':'Chưa chốt danh sách trình Hội đồng'}</strong><p>{premeeting?(data.current?'Xuất Excel danh sách dự kiến đã chốt để Hội đồng họp offline. File gồm tất cả hồ sơ trình họp, kể cả Không trúng tuyển và Chờ Hội đồng.':'Mọi hồ sơ còn hiệu lực cần có kết quả dự kiến. Chốt danh sách sẽ khóa rút và dừng sơ duyệt, bổ sung.'):data.current?.confirmedAt?'Kết quả cuối đã được giữ cố định. Tiếp tục tải và ký PDF biên bản cuộc họp.':data.current?'So sánh với cột Dự kiến để ghi kết luận Hội đồng. Khi đổi kết quả hoặc xử lý hồ sơ Chờ Hội đồng, cần nêu lý do.':'Chuyển về Danh sách trình Hội đồng để rà soát và chốt danh sách trước cuộc họp.'}</p></div>
   {!premeeting&&data.current&&<p aria-label="Phiên kết quả hiện tại">Phiên {data.current.number} · {granted} Cấp / {total-granted} Không cấp · {money.toLocaleString('vi-VN')} VND{dirty?' · Có thay đổi chưa lưu':''}</p>}
   {!!total&&<fieldset disabled={!!intent||flight.current||conflict||!!confirm} className={styles.filters} role="group" aria-label="Lọc danh sách Hội đồng" data-hb-filter-panel>
    <label>Tìm sinh viên<input type="search" maxLength={200} placeholder="MSSV, họ tên hoặc lớp" value={input} {...searchEvents} onChange={e=>setInput(e.target.value)}/></label>
    <label>Kết quả dự kiến<select aria-label="Kết quả dự kiến" value={provisionalFilter} onChange={e=>{setProvisionalFilter(e.target.value);setPage(0);}}><option value="">Tất cả dự kiến</option><option value="NOT_READY">Chưa đủ căn cứ</option><option value="WAITING">Chờ Hội đồng</option><option value="SELECTED">Trúng tuyển</option><option value="REJECTED">Không trúng tuyển</option></select></label>
    {!premeeting&&data.current&&<label>Quyết định Hội đồng<select aria-label="Quyết định Hội đồng" value={decisionFilter} onChange={e=>{setDecisionFilter(e.target.value);setPage(0);}}><option value="">Tất cả quyết định</option><option value="CAP">Cấp</option><option value="KHONG_CAP">Không cấp</option></select></label>}
    <Button icon="filterClear" variant="secondary" tone="danger" disabled={!input&&!query&&!provisionalFilter&&!decisionFilter} onClick={()=>{setInput('');setQuery('');setProvisionalFilter('');setDecisionFilter('');setPage(0);}}>Xóa bộ lọc</Button>
   </fieldset>}
   {!!total&&<p role="status">{matched} / {total} hồ sơ phù hợp. Lọc và sắp xếp theo dữ liệu đã lưu. Thay đổi trên các trang được lưu cùng lúc.</p>}
   {!!total&&<DataTable responsiveCards={false} ariaLabel="Danh sách trình Hội đồng Tài trợ"><thead><tr><th>MSSV</th><th>Họ tên</th><th>Lớp</th><HocBongSortHeader label="Dự kiến" column="provisional" order={order} onSort={sort}/>{!premeeting&&<HocBongSortHeader label="Quyết định Hội đồng" column="decision" order={order} onSort={sort}/>}<HocBongSortHeader label={premeeting?'Giá trị HB theo thông báo (VND)':'Giá trị cuối (VND)'} column="amount" order={order} onSort={sort}/>{!premeeting&&<th>Lý do điều chỉnh / kết luận</th>}</tr></thead><tbody>{visible.map(r=>{const draft=drafts.get(r.applicationId);return <tr key={r.applicationId}><td data-label="MSSV">{r.studentCode}</td><td data-label="Họ tên">{r.fullName??'—'}</td><td data-label="Lớp">{r.className??'—'}</td><td data-label="Dự kiến">{!r.ready?'Chưa đủ căn cứ':r.waitingCouncil?'Chờ Hội đồng':r.provisional==='TRUNG_TUYEN'?'Trúng tuyển':r.provisional==='KHONG_TRUNG_TUYEN'?'Không trúng tuyển':'Chờ Hội đồng'}</td>{!premeeting&&<td data-label="Quyết định Hội đồng">{!data.current?<span>Chưa nhập</span>:<select aria-label={'Quyết định '+r.studentCode} value={draft?.decision??r.decision} disabled={!data.canSave||locked||!recoveryReady} onChange={e=>{setConfirm(null);edit(r,{decision:e.target.value as Decision['decision']});}}><option value="CAP">Cấp</option><option value="KHONG_CAP">Không cấp</option></select>}</td>}<td data-hb-numeric data-label="Giá trị (VND)">{new Intl.NumberFormat('vi-VN').format(BigInt(amount(r)))}</td>{!premeeting&&<td data-label="Lý do"><textarea id={'hbtt-council-reason-'+r.applicationId} aria-label={'Lý do '+r.studentCode} rows={2} maxLength={2000} value={(draft?draft.reason:r.reason)??''} disabled={!data.canSave||locked||!recoveryReady} onChange={e=>{setConfirm(null);edit(r,{reason:e.target.value||null});}}/></td>}</tr>})}</tbody></DataTable>}
   {!!total&&<PaginationBar page={{number:selectedPage,size:20,totalElements:matched,totalPages:Math.ceil(matched/20)}} disabled={busy||!!intent||!!confirm||conflict} onPageChange={setPage}/>}
   {!!total&&!matched&&<p>Không có hồ sơ phù hợp với bộ lọc.</p>}
   {!total&&<p>Chưa có hồ sơ còn hiệu lực để trình Hội đồng.</p>}
   <div className={styles.actions}>{premeeting&&data.canFreeze&&<Button disabled={locked||!recoveryReady} onClick={()=>setConfirm('chot-danh-sach')}>Chốt danh sách trình Hội đồng</Button>}{!data.current&&!data.canFreeze&&!!total&&<p>Cần hoàn tất sơ duyệt, đối chiếu và kết quả dự kiến cho tất cả hồ sơ trước khi chốt.</p>}{!premeeting&&data.canSave&&<Button icon="save" busy={busy} disabled={locked||!recoveryReady} onClick={()=>begin('luu')}>Lưu kết quả sau Hội đồng</Button>}{!premeeting&&data.canConfirm&&<Button variant="secondary" disabled={locked||!recoveryReady||dirty} onClick={()=>setConfirm('xac-nhan')}>Xác nhận kết quả cuối</Button>}{premeeting&&<Button icon="download" variant="secondary" disabled={!data.current||locked||!recoveryReady} onClick={()=>{setBusy(true);setError('');void exportBeforeMeeting(client,noticeId,data.etag).catch(e=>{setError(studentError(e));if(e instanceof ApiError&&e.status===412)setTick(n=>n+1);}).finally(()=>setBusy(false));}}>Xuất Excel trước họp</Button>}{!premeeting&&dirty&&<Button variant="secondary" disabled={busy||!!intent} onClick={()=>{setConfirm(null);discard();setTick(n=>n+1);}}>Hoàn tác thay đổi chưa lưu</Button>}{!premeeting&&data.current?.confirmedAt&&onContinue&&<Button variant="secondary" onClick={onContinue}>Tiếp tục ký biên bản</Button>}</div>
   {confirm&&<div className={styles.notice} role="region" aria-label="Xác nhận thao tác Hội đồng"><p>{confirm==='chot-danh-sach'?'Xác nhận khóa rút hồ sơ và chốt toàn bộ danh sách trình Hội đồng?':'Xác nhận phiên kết quả đã lưu? Sau đó không thể thay đổi kết quả của thông báo này.'}</p><div className={styles.actions}><Button variant="secondary" disabled={locked||!recoveryReady} onClick={()=>setConfirm(null)}>Hủy</Button><Button icon="check" busy={busy} disabled={locked||!recoveryReady} onClick={()=>begin(confirm)}>Xác nhận</Button></div></div>}
   {!premeeting&&<details><summary>Lịch sử phiên Hội đồng ({data.history.length})</summary><ul>{data.history.map(h=><li key={h.id}>Phiên {h.number} · {new Date(h.createdAt).toLocaleString('vi-VN')} · {h.count} hồ sơ{h.confirmedAt?' · Đã xác nhận':''}</li>)}</ul></details>}
  </>}
 </section>;
}
