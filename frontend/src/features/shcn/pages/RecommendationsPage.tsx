import {useCallback,useEffect,useMemo,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {PdfViewer} from '../../../shared/ui/pdf';
import {recommendationsApi,type RecommendationsApi} from '../api/recommendations';
import type {FacultyReceipt,ProcessingUnit,Recommendation,RecommendationAccess,RecommendationFilters,RecommendationPage,RecommendationRound,ReceiptProgress} from '../types/recommendations';
import {canAssign,canMerge,recommendationError,recommendationSnapshot,recommendationStatuses,selectionRows,unitGroups} from '../model/recommendations.mjs';
import {FacultyReportInboxTab} from '../components/FacultyReportInboxTab';
import {RecommendationsTable} from '../components/RecommendationsTable';
import {BulkAssignUnitsDialog} from '../components/BulkAssignUnitsDialog';
import {MergeRecommendationsDialog} from '../components/MergeRecommendationsDialog';
import {UnmergeRecommendationDialog} from '../components/UnmergeRecommendationDialog';
import {Banner,Button,Card,Input,Pager,Select,StateView,Tabs} from '../ui';
import styles from './Recommendations.module.css';

export function RecommendationsPage({client}:FeaturePageProps){
 const api=useMemo(()=>recommendationsApi(client),[client]);
 const [access,setAccess]=useState<RecommendationAccess|null>(null),[units,setUnits]=useState<ProcessingUnit[]>([]),[rounds,setRounds]=useState<RecommendationRound[]>([]),[dot,setDot]=useState(''),[loading,setLoading]=useState(true),[error,setError]=useState(''),[status,setStatus]=useState(0),[revision,setRevision]=useState(0),[busy,setBusy]=useState(false);
 useEffect(()=>{const abort=new AbortController();setLoading(true);setError('');setAccess(null);
  void (async()=>{const rights=await api.access(abort.signal);if(abort.signal.aborted)return;const choices=await api.rounds(abort.signal);if(abort.signal.aborted)return;
   setAccess(rights);setUnits(rights.units);setRounds(choices);const requested=new URLSearchParams(location.search).get('dotId');setDot(choices.some(r=>r.id===requested)?requested!:choices.length===1?choices[0].id:'');
  })().catch(e=>{if(!abort.signal.aborted){setError(recommendationError(e));setStatus(e.status??0);}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();
 },[api,revision]);
 useEffect(()=>{const pop=()=>{if(!window.dispatchEvent(new Event('shcn-leave',{cancelable:true})))return;const id=new URLSearchParams(location.search).get('dotId')??'';setDot(rounds.some(r=>r.id===id)?id:'');};window.addEventListener('popstate',pop);return()=>window.removeEventListener('popstate',pop);},[rounds]);
 function choose(id:string){if(busy||!window.dispatchEvent(new Event('shcn-leave',{cancelable:true})))return;setDot(id);const url=new URL(location.href);if(id)url.searchParams.set('dotId',id);else url.searchParams.delete('dotId');history.pushState(null,'',url);}
 return <div className="shcn-dut page-stack"><header className={styles.heading}><div><h1>Tiếp nhận & Phân loại kiến nghị</h1><p>Theo dõi báo cáo Khoa, tổng hợp kiến nghị và xuất Excel theo đơn vị liên quan.</p></div></header>
  {loading?<StateView state="loading"/>:error?<StateView state={status===401||status===403?'forbidden':'error'} detail={error} onRetry={()=>setRevision(v=>v+1)}/>:!access?.read?<StateView state="forbidden"/>:!rounds.length?<StateView state="empty" title="Chưa có đợt SHCN đã phát hành" detail="Báo cáo và kiến nghị sẽ xuất hiện sau khi Khoa ký gửi CTSV."/>:<>
   <div className={styles.roundPicker}><Select label="Đợt SHCN" value={dot} disabled={busy} onChange={e=>choose(e.target.value)}><option value="">Chọn đợt SHCN</option>{rounds.map(r=><option key={r.id} value={r.id}>{r.tenDot}</option>)}</Select></div>
   {dot?<RecommendationWorkspace key={dot} api={api} client={client} dot={dot} units={units} access={access} onBusy={setBusy} onAccessLost={()=>{setAccess(null);setStatus(403);setError('Quyền truy cập đã thay đổi. Tải lại quyền để tiếp tục.');}}/>:<StateView state="empty" title="Chọn đợt để tiếp nhận báo cáo Khoa"/>}
  </>}
 </div>;
}
type Dialog={kind:'assign'|'merge'|'edit'|'unmerge';rows:Recommendation[];snapshot:string};
function RecommendationWorkspace({api,client,dot,units,access,onBusy,onAccessLost}:{api:RecommendationsApi;client:FeaturePageProps['client'];dot:string;units:ProcessingUnit[];access:RecommendationAccess;onBusy:(v:boolean)=>void;onAccessLost:()=>void}){
 const [tab,setTab]=useState('receipts'),[filters,setFilters]=useState<RecommendationFilters>({}),[draft,setDraft]=useState<RecommendationFilters>({}),[unitSearch,setUnitSearch]=useState(''),[page,setPage]=useState(0),[progress,setProgress]=useState<ReceiptProgress|null>(null),[data,setData]=useState<RecommendationPage|null>(null),[loading,setLoading]=useState(true),[loadError,setLoadError]=useState(''),[selected,setSelected]=useState<string[]>([]),[dialog,setDialog]=useState<Dialog|null>(null),[codes,setCodes]=useState<string[]>([]),[text,setText]=useState(''),[busy,setBusy]=useState(false),[operationError,setOperationError]=useState(''),[notice,setNotice]=useState(''),[pdf,setPdf]=useState<FacultyReceipt|null>(null),[revision,setRevision]=useState(0);
 const latch=useRef(false),alive=useRef(true),feedback=useRef<HTMLDivElement>(null),pdfRef=useRef<HTMLDivElement>(null),epoch=useRef(0);
 useEffect(()=>{alive.current=true;return()=>{alive.current=false;onBusy(false);};},[onBusy]);
 const refresh=useCallback(()=>setRevision(v=>v+1),[]);
 useEffect(()=>{const abort=new AbortController();const current=++epoch.current;setLoading(true);setLoadError('');setSelected([]);setPdf(null);
  void Promise.all([api.progress(dot,abort.signal),api.list(dot,filters,page,abort.signal)]).then(([receipt,list])=>{
   if(abort.signal.aborted||epoch.current!==current)return;
   if(page>0&&!list.items.length&&Number(list.totalElements)>0){setPage(Math.max(0,list.totalPages-1));return;}
   setProgress(receipt);setData(list);
  }).catch(e=>{if(abort.signal.aborted||epoch.current!==current)return;setProgress(null);setData(null);setLoadError(recommendationError(e));if(e.status===401||e.status===403)onAccessLost();}).finally(()=>{if(!abort.signal.aborted&&epoch.current===current)setLoading(false);});return()=>abort.abort();
 },[api,dot,filters,page,revision]);
 useEffect(()=>{onBusy(busy);const guard=(e:Event)=>e.preventDefault();if(busy||dialog)window.addEventListener('shcn-leave',guard);return()=>window.removeEventListener('shcn-leave',guard);},[busy,dialog,onBusy]);
 useEffect(()=>{if(notice||operationError)feedback.current?.scrollIntoView({block:'nearest'});},[notice,operationError]);
 useEffect(()=>{if(pdf)pdfRef.current?.scrollIntoView({block:'start',behavior:'instant'});},[pdf]);
 const rows=data?.items??[],chosen=selectionRows(rows,selected),disabled=busy||loading;
 const currentRows=dialog?selectionRows(rows,dialog.rows.map(r=>r.id)):[];
 const valid=!!dialog&&!loading&&access.canManage&&recommendationSnapshot(currentRows)===dialog.snapshot;
 function open(kind:Dialog['kind'],items:Recommendation[]){setOperationError('');setNotice('');setText(kind==='edit'?items[0].noiDung:'');setCodes(kind==='assign'?items[0].dsMaDonVi.filter(code=>units.some(u=>u.ma===code)&&items.every(r=>r.dsMaDonVi.includes(code))):[]);setDialog({kind,rows:items,snapshot:recommendationSnapshot(items)});}
 async function save(){if(latch.current||!dialog||!valid)return;latch.current=true;setBusy(true);setOperationError('');const current=dialog;
  try{const ids=current.rows.map(r=>r.id);if(current.kind==='assign')await api.assign(dot,ids,codes);else if(current.kind==='merge')await api.merge(dot,ids,text,codes);else if(current.kind==='edit')await api.edit(dot,ids[0],text);else await api.unmerge(dot,ids[0]);
   if(!alive.current)return;setDialog(null);setNotice(current.kind==='assign'?(codes.length?'Đã gán đơn vị cho các kiến nghị đã chọn.':'Đã gỡ gán đơn vị.'):current.kind==='merge'?'Đã gộp kiến nghị.':current.kind==='edit'?'Đã lưu nội dung tổng hợp.':'Đã tách gộp; kiến nghị gốc trở về Chưa phân loại.');refresh();
  }catch(e){if(!alive.current)return;const failure=e as {status?:number};setOperationError(recommendationError(e));refresh();if(failure.status===401||failure.status===403)onAccessLost();}
  finally{latch.current=false;if(alive.current)setBusy(false);}
 }
 async function download(){if(latch.current||!access.canExport)return;latch.current=true;setBusy(true);setOperationError('');setNotice('');
  try{const blob=await api.export(dot,filters);if(!alive.current)return;const url=URL.createObjectURL(blob),link=document.createElement('a');link.href=url;link.download=`kien-nghi-dot-${dot}${filters.maDonVi?'-don-vi-'+filters.maDonVi:''}.xlsx`;document.body.append(link);link.click();link.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);setNotice('Đã tải file Excel kiến nghị.');}
  catch(e){if(alive.current){setOperationError(recommendationError(e));if([401,403].includes((e as {status:number}).status))onAccessLost();}}
  finally{latch.current=false;if(alive.current)setBusy(false);}
 }
 const unitName=units.find(u=>u.ma===filters.maDonVi)?.ten??filters.maDonVi;
 const classification=<div className={styles.stack}>
  <form className={styles.filters} aria-label="Bộ lọc kiến nghị" onSubmit={e=>{e.preventDefault();if(disabled)return;setSelected([]);setPage(0);setFilters({...draft,q:draft.q?.trim()});}}>
   <Select label="Trạng thái phân loại" value={draft.trangThaiPhanLoai??''} disabled={disabled} onChange={e=>setDraft({...draft,trangThaiPhanLoai:e.target.value})}><option value="">Tất cả trạng thái</option>{Object.entries(recommendationStatuses).map(([key,label])=><option key={key} value={key}>{String(label)}</option>)}</Select>
   <Select label="Khoa nguồn" value={draft.maKhoa??''} disabled={disabled} onChange={e=>setDraft({...draft,maKhoa:e.target.value})}><option value="">Tất cả Khoa</option>{progress?.items.map(r=><option key={r.maKhoa} value={r.maKhoa}>{r.tenKhoa}</option>)}</Select>
   <div><Input label="Tìm đơn vị để lọc" placeholder="Tên hoặc mã đơn vị" value={unitSearch} disabled={disabled} onChange={e=>setUnitSearch(e.target.value)}/><Select label="Đơn vị liên quan" value={draft.maDonVi??''} disabled={disabled} onChange={e=>setDraft({...draft,maDonVi:e.target.value})}><option value="">Tất cả đơn vị</option>{draft.maDonVi&&unitSearch&&!unitGroups(units,unitSearch).some((g:{items:ProcessingUnit[]})=>g.items.some(u=>u.ma===draft.maDonVi))&&<option value={draft.maDonVi}>{units.find(u=>u.ma===draft.maDonVi)?.ten}</option>}{unitGroups(units,unitSearch).map((g:{id:string;label:string;items:ProcessingUnit[]})=><optgroup key={g.id} label={g.label}>{g.items.map(u=><option value={u.ma} key={u.ma}>{u.ten}</option>)}</optgroup>)}</Select></div>
   <Input label="Từ khóa kiến nghị" maxLength={200} value={draft.q??''} disabled={disabled} onChange={e=>setDraft({...draft,q:e.target.value})}/>
   <div className={styles.actions}><Button type="submit" variant="primary" disabled={disabled}>Lọc kiến nghị</Button><Button disabled={disabled} onClick={()=>{setDraft({});setFilters({});setUnitSearch('');setPage(0);setSelected([]);}}>Xóa bộ lọc</Button></div>
  </form>
  <div className={styles.actions}><Button icon="download" disabled={disabled||!access.canExport} onClick={()=>void download()}>{filters.maDonVi?'Xuất Excel: '+unitName:'Xuất Excel toàn đợt'}</Button>{!access.canExport&&<small>Bạn chưa có quyền xuất Excel.</small>}<small>Xuất theo đơn vị đang áp dụng; các bộ lọc khác chỉ dùng cho danh sách.</small></div>
  {!rows.length?<StateView state="empty" title="Chưa có kiến nghị phù hợp" detail="Kiến nghị được tiếp nhận sau khi Khoa ký gửi báo cáo. Thử thay đổi bộ lọc nếu cần."/>:<RecommendationsTable rows={rows} selected={selected} access={access} busy={disabled} onSelect={setSelected} onEdit={row=>open('edit',[row])} onUnmerge={row=>open('unmerge',[row])}/>}
  {data&&<Pager page={page} total={Number(data.totalElements)} label="kiến nghị" disabled={disabled} onChange={value=>{setSelected([]);setPage(value);}}/>}
  {selected.length>0&&<div className={`${styles.selection} ${styles.actions}`} role="region" aria-label="Thao tác với kiến nghị đã chọn"><strong>Đã chọn {chosen.length} kiến nghị</strong><Button disabled={disabled||!canAssign(chosen,access)} onClick={()=>open('assign',chosen)}>Gán đơn vị hàng loạt</Button><span title={!canMerge(chosen,access)?'Chỉ chọn các kiến nghị gốc chưa gộp để gộp trùng':undefined}><Button disabled={disabled||!canMerge(chosen,access)} onClick={()=>open('merge',chosen)}>Gộp kiến nghị trùng ý</Button></span><Button disabled={disabled} onClick={()=>setSelected([])}>Bỏ chọn</Button></div>}
 </div>;
 return <Card><div className={`${styles.body} ${styles.stack}`}>
  <div ref={feedback} className={styles.feedback}>{operationError&&!dialog&&<Banner tone="danger" title="Chưa hoàn tất thao tác">{operationError}</Banner>}{notice&&<Banner title={notice} tone="success"/>}</div>
  <div className={styles.actions}><Button icon="refresh-cw" disabled={busy} onClick={refresh}>Cập nhật dữ liệu</Button></div>
  {loading?<StateView state="loading"/>:loadError?<StateView state="error" detail={loadError} onRetry={refresh}/>:progress&&<Tabs label="Tiếp nhận và phân loại" value={tab} onChange={setTab} items={[
   {id:'receipts',label:'Báo cáo tổng hợp các Khoa',content:<div className={styles.stack}><FacultyReportInboxTab progress={progress} onView={setPdf}/>{pdf?.tepPdfDaKyId&&<div ref={pdfRef} className={styles.pdf}><h3>PDF báo cáo — {pdf.tenKhoa}</h3><Button onClick={()=>setPdf(null)}>Đóng PDF</Button><PdfViewer client={client} fileId={pdf.tepPdfDaKyId} title={'Báo cáo Khoa '+pdf.tenKhoa} fileName={'bao-cao-khoa-'+pdf.maKhoa+'.pdf'}/></div>}</div>},
   {id:'classification',label:'Tổng hợp & Phân loại kiến nghị',content:classification},
  ]}/>}
  {dialog&&<>{!valid&&!loading&&<Banner tone="warning" title="Dữ liệu đã thay đổi">Đóng hộp thoại và chọn lại kiến nghị từ danh sách mới nhất.</Banner>}
   {dialog.kind==='assign'?<BulkAssignUnitsDialog rows={dialog.rows} units={units} value={codes} onChange={setCodes} busy={busy} error={operationError||(!valid&&!loading?'Dữ liệu đã thay đổi. Đóng hộp thoại và chọn lại.':'')} valid={valid} onClose={()=>setDialog(null)} onSave={()=>void save()}/>:dialog.kind==='unmerge'?<UnmergeRecommendationDialog row={dialog.rows[0]} busy={busy} error={operationError||(!valid&&!loading?'Dữ liệu đã thay đổi. Đóng hộp thoại và chọn lại.':'')} valid={valid} onClose={()=>setDialog(null)} onSave={()=>void save()}/>:<MergeRecommendationsDialog rows={dialog.rows} units={units} value={codes} text={text} onChange={setCodes} onText={setText} busy={busy} error={operationError||(!valid&&!loading?'Dữ liệu đã thay đổi. Đóng hộp thoại và chọn lại.':'')} valid={valid} onClose={()=>setDialog(null)} onSave={()=>void save()} edit={dialog.kind==='edit'}/>}</>}
 </div></Card>;
}
